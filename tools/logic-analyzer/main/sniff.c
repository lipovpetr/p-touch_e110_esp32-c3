/*
 * P-touch E110 logic analyzer ("sniffer") for the ESP32-C3 Super Mini.
 *
 * Used once, while reverse-engineering, to find out how the original Brother
 * controller drives the printhead and the motor. Every pin is a plain input
 * (no pull-ups, no pull-downs), so the ESP32 only listens - the label maker
 * works normally while it is being captured.
 *
 * Wire the ESP32 the same way as the main firmware (see the main README),
 * flash this project, join Wi-Fi "PTouch-Sniff" (password ptouch123),
 * open http://192.168.4.1, press a capture button, then print on the
 * label maker. The capture starts on the first edge of STROBE or LATCH.
 *
 *   Channel  GPIO  Brother board
 *   0        3     CN1 pin 8  STROBE
 *   1        4     CN1 pin 2  DATA
 *   2        5     CN1 pin 3  CLK
 *   3        6     controller RESET
 *   4        7     Q2 base (motor brake)
 *   5        10    Q4 base (motor run)
 *   6        0     CN1 pin 4  LATCH
 *
 *   GET /                        web page
 *   GET /api/capture?mode=fast   ~3.6 MS/s for ~13.5 ms (bit-level: clocks, data, latch)
 *   GET /api/capture?mode=slow   100 kS/s for ~490 ms   (line timing, strobe, motor)
 *   Reply: {"rate":Hz,"n":samples,"pins":[...],"data":"<base64, 1 byte per sample>"}
 *
 * This is a rewrite of the capture code that lived in the main firmware up to
 * version 4.x ("sniff original firmware"); it was removed from the mainline in 5.0.
 */
#include <string.h>
#include <stdio.h>
#include <stdlib.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "esp_wifi.h"
#include "esp_netif.h"
#include "esp_event.h"
#include "esp_http_server.h"
#include "esp_log.h"
#include "esp_timer.h"
#include "esp_cpu.h"
#include "nvs_flash.h"
#include "driver/gpio.h"
#include "soc/gpio_reg.h"
#include "soc/soc.h"
#include "mbedtls/base64.h"

static const char *TAG = "sniff";

#define NSAMP      49152
#define AP_SSID    "PTouch-Sniff"
#define AP_PASS    "ptouch123"
#define TRIG_MS    15000               /* wait this long for activity */

static const int PINS[7] = { 3, 4, 5, 6, 7, 10, 0 };
static const char *NAMES[7] = { "STB p8 G3", "DATA p2 G4", "CLK p3 G5", "RESET G6", "brake G7", "run G10", "LATCH p4 G0" };
#define TRIG_MASK ((1u << 3) | (1u << 0))   /* STROBE or LATCH */

static uint8_t s_buf[NSAMP];

extern const char index_html_start[] asm("_binary_index_html_start");
extern const char index_html_end[]   asm("_binary_index_html_end");

/* 7 GPIO bits -> one byte (bit n = channel n) */
static inline uint8_t pack(uint32_t in)
{
    return ((in >> 3) & 1) | (((in >> 4) & 1) << 1) | (((in >> 5) & 1) << 2) | (((in >> 6) & 1) << 3) |
           (((in >> 7) & 1) << 4) | (((in >> 10) & 1) << 5) | ((in & 1) << 6);
}

/* returns the sample rate in Hz, 0 on timeout */
static uint32_t capture(bool fast)
{
    /* wait (with interrupts on) for the first STROBE/LATCH edge */
    uint32_t idle = REG_READ(GPIO_IN_REG) & TRIG_MASK;
    int64_t t_end = esp_timer_get_time() + (int64_t)TRIG_MS * 1000;
    while ((REG_READ(GPIO_IN_REG) & TRIG_MASK) == idle) {
        if (esp_timer_get_time() > t_end) return 0;
    }
    uint32_t c0, c1;
    portDISABLE_INTERRUPTS();
    if (fast) {
        /* as fast as the CPU can read the GPIO input register */
        c0 = esp_cpu_get_cycle_count();
        for (int i = 0; i < NSAMP; i++) s_buf[i] = pack(REG_READ(GPIO_IN_REG));
        c1 = esp_cpu_get_cycle_count();
    } else {
        /* paced: one sample every 10 us (1600 CPU cycles at 160 MHz) */
        const uint32_t step = 1600;
        c0 = esp_cpu_get_cycle_count();
        uint32_t next = c0;
        for (int i = 0; i < NSAMP; i++) {
            while ((int32_t)(esp_cpu_get_cycle_count() - next) < 0) { }
            s_buf[i] = pack(REG_READ(GPIO_IN_REG));
            next += step;
        }
        c1 = esp_cpu_get_cycle_count();
    }
    portENABLE_INTERRUPTS();
    uint64_t cycles = (uint32_t)(c1 - c0);
    return (uint32_t)((uint64_t)NSAMP * 160000000ULL / (cycles ? cycles : 1));
}

static esp_err_t h_index(httpd_req_t *req)
{
    httpd_resp_set_type(req, "text/html");
    return httpd_resp_send(req, index_html_start, index_html_end - index_html_start);
}

static esp_err_t h_capture(httpd_req_t *req)
{
    char q[32] = "", mode[8] = "fast";
    if (httpd_req_get_url_query_str(req, q, sizeof q) == ESP_OK)
        httpd_query_key_value(q, "mode", mode, sizeof mode);
    bool fast = strcmp(mode, "slow") != 0;
    uint32_t rate = capture(fast);
    if (!rate) {
        httpd_resp_set_status(req, "408 Request Timeout");
        return httpd_resp_sendstr(req, "no activity on STROBE/LATCH - print something on the label maker");
    }
    size_t b64 = 0;
    mbedtls_base64_encode(NULL, 0, &b64, s_buf, NSAMP);
    char *out = malloc(b64 + 256);
    if (!out) return httpd_resp_send_500(req);
    int o = snprintf(out, 256, "{\"rate\":%lu,\"n\":%d,\"pins\":[", (unsigned long)rate, NSAMP);
    for (int i = 0; i < 7; i++) o += snprintf(out + o, 256 - o, "%s\"%s\"", i ? "," : "", NAMES[i]);
    o += snprintf(out + o, 256 - o, "],\"data\":\"");
    size_t w = 0;
    mbedtls_base64_encode((unsigned char *)out + o, b64, &w, s_buf, NSAMP);
    o += w;
    out[o++] = '"'; out[o++] = '}';
    httpd_resp_set_type(req, "application/json");
    esp_err_t r = httpd_resp_send(req, out, o);
    free(out);
    ESP_LOGI(TAG, "%s capture, %lu S/s", fast ? "fast" : "slow", (unsigned long)rate);
    return r;
}

void app_main(void)
{
    /* every channel: input, no pulls - listen only */
    for (int i = 0; i < 7; i++) {
        gpio_reset_pin(PINS[i]);
        gpio_set_direction(PINS[i], GPIO_MODE_INPUT);
        gpio_set_pull_mode(PINS[i], GPIO_FLOATING);
    }

    ESP_ERROR_CHECK(nvs_flash_init());
    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    esp_netif_create_default_wifi_ap();
    wifi_init_config_t wc = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&wc));
    wifi_config_t ap = { 0 };
    strcpy((char *)ap.ap.ssid, AP_SSID);
    strcpy((char *)ap.ap.password, AP_PASS);
    ap.ap.ssid_len = strlen(AP_SSID);
    ap.ap.channel = 6;
    ap.ap.max_connection = 2;
    ap.ap.authmode = WIFI_AUTH_WPA2_PSK;
    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_AP));
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_AP, &ap));
    ESP_ERROR_CHECK(esp_wifi_start());

    httpd_config_t cfg = HTTPD_DEFAULT_CONFIG();
    cfg.stack_size = 8192;
    cfg.recv_wait_timeout = 30;
    cfg.send_wait_timeout = 30;
    httpd_handle_t srv;
    ESP_ERROR_CHECK(httpd_start(&srv, &cfg));
    httpd_uri_t u1 = { .uri = "/", .method = HTTP_GET, .handler = h_index };
    httpd_uri_t u2 = { .uri = "/api/capture", .method = HTTP_GET, .handler = h_capture };
    httpd_register_uri_handler(srv, &u1);
    httpd_register_uri_handler(srv, &u2);
    ESP_LOGI(TAG, "ready: Wi-Fi %s, http://192.168.4.1", AP_SSID);
}
