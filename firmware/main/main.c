/*
 * P-touch E110 + ESP32-C3 Super Mini  -  v5
 * Wireless label printing with a small HTTP/JSON API (web UI now, Android app later).
 * ESP-IDF 5.5
 *
 * ---------------------------------------------------------------------------------
 * WIRING
 *   GPIO0  -> CN1 pin 4  LATCH  (active low; processor-side pad of its 330R)
 *             also the deep-sleep WAKE source: high whenever the label maker is on
 *   GPIO3  -> CN1 pin 8  STROBE (active HIGH = heaters on)   + 10k pull-down to GND
 *   GPIO4  -> CN1 pin 2  DATA   (1 = black)
 *   GPIO5  -> CN1 pin 3  CLK    (idles low, data taken on rising edge)
 *   GPIO6  -> RESET pad of the original processor (low = held in reset)
 *   GPIO7  -> Q2 base resistor, processor side (motor BRAKE)  + 10k pull-down
 *   GPIO10 -> Q4 base resistor, processor side (motor RUN)    + 10k pull-down
 *   GPIO20 -> Q5 base resistor, pin-77 side (board 3.3 V power hold, ACTIVE LOW)
 *   GND    -> board GND;  3V3 <- own low-Iq regulator from VBT
 *   CN1 pins 1/10 = VBAT, 5 = board 3.3 V, 6/7/9 = GND: not connected to the ESP32.
 *   No pull-ups to 3V3 on any line to the Brother board (they back-feed it).
 *
 * MODES
 *   ORIGINAL: all ESP32 pins are inputs, the original processor runs, the label maker
 *             works exactly as designed. Default after power-up / wake.
 *   ESP:      original processor held in reset, ESP32 drives head + motor.
 *             Entered automatically by any print / test / motor action and kept until
 *             the user releases it (POST /api/mode?m=orig) or the idle timeout.
 *
 * POWER
 *   - Wi-Fi AP at minimum TX power (2 dBm), 300 ms beacon interval.
 *   - CPU at 80 MHz while nobody is connected; 160 MHz while a phone is connected,
 *     in ESP mode or while printing.
 *   - 15 min without user interaction -> ORIGINAL mode, then deep sleep as soon as the
 *     label maker is off (LATCH low). Wakes when the label maker is switched on.
 *
 * API (all responses carry Access-Control-Allow-Origin: *)
 *   GET  /                      web UI
 *   GET  /brand.png             header logo (main/www/brand.png)
 *   GET  /api/status            {"ver","mode","printing","running","progress","total",
 *                                "stored","clients","idle_s","sleep_in_s","msg","temp"}
 *                               "temp" = chip temperature in °C (null if the sensor is not available)
 *   GET  /api/info              {"chip","rev","cores","mhz","flash_mb","radio","mac","ap_mac",
 *                                "idf","built","slot","slot_kb","heap","heap_min","heap_total",
 *                                "uptime_s","reset"}  - the ESP32 reports its own details
 *   GET  /api/settings          saved user defaults {"burn",...,"ui":{...}}
 *   POST /api/settings?k=v&...  set the ACTIVE device settings for this session (RAM only)
 *        ...&save=1             also store them + body (UI JSON, max 3900 B) as the user
 *                                defaults in flash.   ?reset=1 = factory defaults
 *   DNS: the AP hands out its own address as DNS server and answers "ptouch.mod"
 *        (and "ptouch", "ptouch.local") with 192.168.4.1
 *   POST /api/upload?hash=H     body: bitmap, N columns x 8 bytes (byte k bit b = row
 *                                8k+b, row 0 = top), max 6000 columns. H = FNV-1a 32.
 *   POST /api/print?hash=H      print the stored bitmap (409 if H is not stored)
 *   POST /api/motor?ms=N        run the tape motor N ms (max 15000)
 *   POST /api/feed[?mm=X]       feed X mm of tape (default 23.5 = head to blade), timed
 *                                from the calibrated line period
 *   POST /api/stop              abort print / stop motor
 *   POST /api/mode?m=orig|esp   switch mode
 *   POST /api/ota               body: firmware .bin
 * ---------------------------------------------------------------------------------
 */

#include <stdio.h>
#include <string.h>
#include <stdlib.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "freertos/queue.h"
#include "driver/gpio.h"
#include "driver/gptimer.h"
#include "esp_timer.h"
#include "esp_rom_sys.h"
#include "esp_attr.h"
#include "esp_log.h"
#include "esp_wifi.h"
#include "esp_event.h"
#include "esp_netif.h"
#include "nvs_flash.h"
#include "nvs.h"
#include "esp_http_server.h"
#include "esp_ota_ops.h"
#include "esp_app_desc.h"
#include "esp_system.h"
#include "esp_sleep.h"
#include "esp_pm.h"
#include "esp_idf_version.h"
#include "esp_chip_info.h"
#include "esp_mac.h"
#include "esp_flash.h"
#include "esp_heap_caps.h"
#include "driver/temperature_sensor.h"
#include "lwip/sockets.h"

static const char *TAG = "ptouch";

/* ---------------- pins ---------------- */
#define PIN_LATCH          GPIO_NUM_0
#define PIN_STROBE         GPIO_NUM_3
#define PIN_DATA           GPIO_NUM_4
#define PIN_CLK            GPIO_NUM_5
#define PIN_RESET_CTL      GPIO_NUM_6
#define PIN_BRAKE          GPIO_NUM_7
#define PIN_RUN            GPIO_NUM_10
#define PIN_PWR_HOLD       GPIO_NUM_20

#define STROBE_ON          1
#define STROBE_OFF         0
#define PWR_HOLD_ON        0
#define PIN_WAKE           PIN_LATCH       /* high while the label maker is powered */

/* ---------------- limits / timing ---------------- */
#define HEAD_DOTS          64
#define MAX_BURN_US        4400
#define MIN_PERIOD_US      3000
#define MAX_PERIOD_US      20000
#define PERIOD_MARGIN_US   500
#define PREHEAT_MAX_US     1000
#define PREHEAT_MAX_MS     3000
#define MAX_COLS           6000            /* ~85 cm, 48 KB */
#define DEAD_TIME_US       5000            /* motor run <-> brake */
#define MAX_RUN_MS         15000
#define IDLE_SLEEP_S       (15 * 60)       /* no interaction -> original mode + sleep */
#define UI_BLOB_MAX        3900   /* NVS string limit is ~4000 bytes */
#define HEAD_TO_BLADE_MM   23.5f           /* measured: printhead to cutter blade */

#define AP_SSID            "PTouch-ESP"
#define AP_PASS            "ptouch123"     /* min 8 chars - change it */
#define AP_TX_POWER_QDBM   8               /* 2 dBm, the minimum */
#define AP_BEACON_MS       300

/* =====================================================================
 *  Settings (NVS)
 * ===================================================================== */

typedef struct {
    uint32_t burn, period, lead, tail, hist, pre, preus, brake, flip, inv;
} cfg_t;

static const cfg_t CFG_DEFAULT = {
    .burn = 2760, .period = 7113, .lead = 150, .tail = 1000, .hist = 440,
    .pre = 0, .preus = 600, .brake = 100, .flip = 0, .inv = 0,
};

static cfg_t s_cfg;                 /* active (this session) */
static cfg_t s_def;                 /* saved user defaults (flash) */
static char s_ui[UI_BLOB_MAX + 1] = "{}";

typedef struct { const char *key; uint32_t *val; uint32_t lo, hi; } cfg_field_t;

static cfg_field_t s_fields[] = {
    { "burn",   &s_cfg.burn,   0,   MAX_BURN_US },
    { "period", &s_cfg.period, MIN_PERIOD_US, MAX_PERIOD_US },
    { "lead",   &s_cfg.lead,   0,   2000 },
    { "tail",   &s_cfg.tail,   0,   5000 },
    { "hist",   &s_cfg.hist,   0,   2000 },
    { "pre",    &s_cfg.pre,    0,   PREHEAT_MAX_MS },
    { "preus",  &s_cfg.preus,  0,   PREHEAT_MAX_US },
    { "brake",  &s_cfg.brake,  0,   1000 },
    { "flip",   &s_cfg.flip,   0,   1 },
    { "inv",    &s_cfg.inv,    0,   1 },
};
#define NFIELDS (sizeof s_fields / sizeof s_fields[0])

static uint32_t clamp_u32(uint32_t v, uint32_t lo, uint32_t hi)
{
    return v < lo ? lo : (v > hi ? hi : v);
}

static void cfg_load(void)
{
    s_cfg = CFG_DEFAULT;
    strcpy(s_ui, "{}");
    nvs_handle_t h;
    if (nvs_open("pt", NVS_READONLY, &h) != ESP_OK) return;
    for (size_t i = 0; i < NFIELDS; i++) {
        uint32_t v;
        if (nvs_get_u32(h, s_fields[i].key, &v) == ESP_OK) {
            *s_fields[i].val = clamp_u32(v, s_fields[i].lo, s_fields[i].hi);
        }
    }
    size_t len = sizeof s_ui;
    if (nvs_get_str(h, "ui", s_ui, &len) != ESP_OK) strcpy(s_ui, "{}");
    nvs_close(h);
}

/* value of field i inside any cfg_t (s_fields point into s_cfg) */
static uint32_t *cfg_fld(cfg_t *c, size_t i)
{
    return (uint32_t *)((char *)c + ((char *)s_fields[i].val - (char *)&s_cfg));
}

static void cfg_save(bool save_ui)          /* active settings become the user defaults */
{
    s_def = s_cfg;
    nvs_handle_t h;
    if (nvs_open("pt", NVS_READWRITE, &h) != ESP_OK) return;
    for (size_t i = 0; i < NFIELDS; i++) nvs_set_u32(h, s_fields[i].key, *s_fields[i].val);
    if (save_ui) nvs_set_str(h, "ui", s_ui);
    nvs_commit(h);
    nvs_close(h);
}

static void cfg_reset(void)
{
    nvs_handle_t h;
    if (nvs_open("pt", NVS_READWRITE, &h) == ESP_OK) {
        nvs_erase_all(h);
        nvs_commit(h);
        nvs_close(h);
    }
    s_cfg = CFG_DEFAULT;
    s_def = CFG_DEFAULT;
    strcpy(s_ui, "{}");
}

/* =====================================================================
 *  State
 * ===================================================================== */

static volatile bool s_orig_mode = true;        /* true = original processor in control */
static volatile bool s_running = false;         /* motor */
static volatile bool s_printing = false;
static volatile bool s_abort = false;
static volatile bool s_ota = false;
static volatile uint32_t s_progress = 0, s_total = 0;
static volatile int64_t s_last_act_us = 0;      /* last user interaction */
static char s_msg[96] = "";

static void touch_activity(void) { s_last_act_us = esp_timer_get_time(); }

/* =====================================================================
 *  Printhead
 * ===================================================================== */

static gptimer_handle_t s_strobe_timer;
static volatile bool s_strobe_on = false;

/* Hardware timer ends the strobe, so WiFi/task preemption can never make it longer */
static bool IRAM_ATTR strobe_alarm_cb(gptimer_handle_t timer,
                                      const gptimer_alarm_event_data_t *edata, void *ctx)
{
    gpio_set_level(PIN_STROBE, STROBE_OFF);
    s_strobe_on = false;
    gptimer_stop(timer);
    return false;
}

static void head_strobe(uint32_t us)
{
    if (us == 0) return;
    if (us > MAX_BURN_US) us = MAX_BURN_US;
    gptimer_set_raw_count(s_strobe_timer, 0);
    gptimer_alarm_config_t a = { .alarm_count = us, .flags.auto_reload_on_alarm = false };
    gptimer_set_alarm_action(s_strobe_timer, &a);
    s_strobe_on = true;
    gptimer_start(s_strobe_timer);          /* timer first: preemption can only shorten */
    gpio_set_level(PIN_STROBE, STROBE_ON);
    if (!s_strobe_on) gpio_set_level(PIN_STROBE, STROBE_OFF);
}

static void head_wait_strobe_off(void)
{
    int64_t t0 = esp_timer_get_time();
    while (s_strobe_on) {
        if (esp_timer_get_time() - t0 > MAX_BURN_US + 1000) {
            gpio_set_level(PIN_STROBE, STROBE_OFF);
            gptimer_stop(s_strobe_timer);
            s_strobe_on = false;
            ESP_LOGE(TAG, "strobe watchdog forced OFF");
            break;
        }
        esp_rom_delay_us(20);
    }
}

/* shift 64 bits; clock idles LOW, head takes DATA on the rising edge */
static void head_shift(const uint8_t *col, bool flip, bool invert)
{
    for (int i = 0; i < HEAD_DOTS; i++) {
        int row = flip ? (HEAD_DOTS - 1 - i) : i;
        int bit = col ? ((col[row >> 3] >> (row & 7)) & 1) : 0;
        if (invert && col) bit ^= 1;
        gpio_set_level(PIN_DATA, bit);
        esp_rom_delay_us(1);
        gpio_set_level(PIN_CLK, 1);
        esp_rom_delay_us(1);
        gpio_set_level(PIN_CLK, 0);
    }
    gpio_set_level(PIN_DATA, 0);
}

static void head_latch(void)
{
    gpio_set_level(PIN_LATCH, 0);
    esp_rom_delay_us(1);
    gpio_set_level(PIN_LATCH, 1);
}

static void head_clear(void)
{
    head_wait_strobe_off();
    head_shift(NULL, false, false);
    head_latch();
}

static void out_pin(gpio_num_t pin, int level)
{
    gpio_set_level(pin, level);
    gpio_config_t io = {
        .pin_bit_mask = 1ULL << pin, .mode = GPIO_MODE_OUTPUT,
        .pull_up_en = GPIO_PULLUP_DISABLE, .pull_down_en = GPIO_PULLDOWN_DISABLE,
        .intr_type = GPIO_INTR_DISABLE,
    };
    gpio_config(&io);
    gpio_set_level(pin, level);
}

static void in_pin(gpio_num_t pin)
{
    gpio_set_direction(pin, GPIO_MODE_INPUT);
    gpio_set_pull_mode(pin, GPIO_FLOATING);
}

static void head_init(void)
{
    out_pin(PIN_STROBE, STROBE_OFF);         /* heaters off first */
    out_pin(PIN_LATCH, 1);
    out_pin(PIN_CLK, 0);
    out_pin(PIN_DATA, 0);
    if (!s_strobe_timer) {
        gptimer_config_t tc = {
            .clk_src = GPTIMER_CLK_SRC_XTAL,     /* not affected by CPU frequency scaling */
            .direction = GPTIMER_COUNT_UP,
            .resolution_hz = 1000000,
        };
        ESP_ERROR_CHECK(gptimer_new_timer(&tc, &s_strobe_timer));
        gptimer_event_callbacks_t cbs = { .on_alarm = strobe_alarm_cb };
        ESP_ERROR_CHECK(gptimer_register_event_callbacks(s_strobe_timer, &cbs, NULL));
        ESP_ERROR_CHECK(gptimer_enable(s_strobe_timer));
    }
}

/* =====================================================================
 *  Motor - the only code that touches RUN/BRAKE
 * ===================================================================== */

static void hw_start(void)
{
    gpio_set_level(PIN_BRAKE, 0);
    esp_rom_delay_us(DEAD_TIME_US);
    gpio_set_level(PIN_RUN, 1);
    s_running = true;
}

static void hw_stop(uint32_t brake_ms)
{
    gpio_set_level(PIN_RUN, 0);
    esp_rom_delay_us(DEAD_TIME_US);
    if (brake_ms > 0) {
        gpio_set_level(PIN_BRAKE, 1);
        vTaskDelay(pdMS_TO_TICKS(brake_ms));
        gpio_set_level(PIN_BRAKE, 0);
    }
    s_running = false;
}

/* =====================================================================
 *  Mode switching
 * ===================================================================== */

static void mode_original(void)
{
    if (s_running) hw_stop(s_cfg.brake);
    const gpio_num_t pins[] = { PIN_LATCH, PIN_STROBE, PIN_DATA, PIN_CLK,
                                PIN_BRAKE, PIN_RUN, PIN_PWR_HOLD };
    for (size_t i = 0; i < sizeof pins / sizeof pins[0]; i++) in_pin(pins[i]);
    in_pin(PIN_RESET_CTL);                    /* release last: board pull-up starts it */
    s_orig_mode = true;
    ESP_LOGW(TAG, "ORIGINAL mode");
}

static void mode_esp(void)
{
    out_pin(PIN_RESET_CTL, 0);                /* stop the original processor first */
    vTaskDelay(pdMS_TO_TICKS(10));
    out_pin(PIN_RUN, 0);
    out_pin(PIN_BRAKE, 0);
    head_init();
    out_pin(PIN_PWR_HOLD, PWR_HOLD_ON);       /* keep the board 3.3 V (head logic) on */
    vTaskDelay(pdMS_TO_TICKS(50));
    head_clear();
    s_orig_mode = false;
    ESP_LOGW(TAG, "ESP mode");
}

/* =====================================================================
 *  Stored bitmap + print job
 * ===================================================================== */

static uint8_t *s_cache_buf = NULL;
static uint32_t s_cache_cols = 0, s_cache_hash = 0;

static uint32_t fnv1a(const uint8_t *d, size_t n)
{
    uint32_t h = 0x811C9DC5u;
    for (size_t i = 0; i < n; i++) { h ^= d[i]; h *= 16777619u; }
    return h;
}

static void wait_until(int64_t t)
{
    for (;;) {
        int64_t d = t - esp_timer_get_time();
        if (d <= 0) return;
        if (d > 2500) vTaskDelay(pdMS_TO_TICKS((d - 1500) / 1000));
        else { while (esp_timer_get_time() < t) { } return; }
    }
}

static void do_print(void)
{
    cfg_t c = s_cfg;                           /* snapshot */
    uint32_t burn = c.burn;
    if (burn + PERIOD_MARGIN_US > c.period) burn = c.period - PERIOD_MARGIN_US;
    uint32_t preus = (c.preus + PERIOD_MARGIN_US > c.period) ? 0 : c.preus;
    const uint8_t *cols = s_cache_buf;
    uint32_t n = s_cache_cols;

    s_abort = false;
    s_total = n;
    s_progress = 0;
    snprintf(s_msg, sizeof s_msg, "printing %lu columns", (unsigned long)n);
    ESP_LOGI(TAG, "print %lu cols, burn %lu, period %lu", (unsigned long)n,
             (unsigned long)burn, (unsigned long)c.period);

    head_clear();
    hw_start();
    int64_t t_lead_end = esp_timer_get_time() + (int64_t)c.lead * 1000;

    if (c.pre && preus) {                      /* preheat: short pulses, tape moving */
        static const uint8_t all[8] = {0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF,0xFF};
        head_shift(all, false, c.inv);
        head_latch();
        int64_t t_end = esp_timer_get_time() + (int64_t)c.pre * 1000, tn = esp_timer_get_time();
        while (esp_timer_get_time() < t_end && !s_abort && s_running) {
            wait_until(tn);
            tn += c.period;
            head_strobe(preus);
        }
        head_clear();
    }
    wait_until(t_lead_end);

    int64_t t_next = esp_timer_get_time();
    uint8_t prev[8] = {0}, fresh[8];
    uint32_t hist = (c.hist + 100 < burn) ? c.hist : 0;

    for (uint32_t i = 0; i < n && !s_abort; i++) {
        wait_until(t_next);
        int64_t now = esp_timer_get_time();
        if (now - t_next > (int64_t)c.period / 4) t_next = now;   /* resync after a hiccup */
        t_next += c.period;
        if (!s_running) break;                 /* never heat without tape moving */
        const uint8_t *cur = &cols[i * 8];
        head_shift(cur, c.flip, c.inv);
        head_wait_strobe_off();
        head_latch();                          /* phase 1: all black dots */
        int64_t t_latch = esp_timer_get_time();
        head_strobe(burn);
        if (hist) {                            /* phase 2: only dots new on this line */
            for (int k = 0; k < 8; k++) fresh[k] = cur[k] & (uint8_t)~prev[k];
            head_shift(fresh, c.flip, c.inv);
            wait_until(t_latch + (burn - hist));
            head_latch();
        }
        memcpy(prev, cur, 8);
        s_progress = i + 1;
    }

    head_clear();
    if (!s_abort) vTaskDelay(pdMS_TO_TICKS(c.tail));
    hw_stop(c.brake);
    snprintf(s_msg, sizeof s_msg, s_abort ? "print aborted" : "print done");
}

/* =====================================================================
 *  Job task
 * ===================================================================== */

typedef enum { CMD_PRINT, CMD_MOTOR, CMD_STOP, CMD_MODE_ORIG, CMD_MODE_ESP, CMD_SLEEP } job_cmd_t;
typedef struct { job_cmd_t cmd; uint32_t ms; } job_msg_t;

static QueueHandle_t s_job_q;

static void deep_sleep_now(void)
{
    ESP_LOGW(TAG, "idle: going to sleep");
    if (!s_orig_mode) mode_original();
    esp_wifi_stop();

    /* wait until the label maker is off, so it can wake us when switched on again */
    gpio_set_direction(PIN_WAKE, GPIO_MODE_INPUT);
    gpio_pullup_dis(PIN_WAKE);
    gpio_pulldown_en(PIN_WAKE);
    int low = 0;
    while (low < 3) {
        low = gpio_get_level(PIN_WAKE) ? 0 : low + 1;
        esp_sleep_enable_timer_wakeup(500 * 1000);
        esp_light_sleep_start();
    }
    esp_sleep_disable_wakeup_source(ESP_SLEEP_WAKEUP_TIMER);
    gpio_hold_en(PIN_WAKE);                    /* keep input + pull-down during deep sleep */
#if ESP_IDF_VERSION >= ESP_IDF_VERSION_VAL(6, 0, 0)
    esp_sleep_enable_gpio_wakeup_on_hp_periph_powerdown(1ULL << PIN_WAKE, ESP_GPIO_WAKEUP_GPIO_HIGH);
#else
    esp_deep_sleep_enable_gpio_wakeup(1ULL << PIN_WAKE, ESP_GPIO_WAKEUP_GPIO_HIGH);
#endif
    ESP_LOGW(TAG, "deep sleep - wakes when the label maker is switched on");
    esp_deep_sleep_start();
}

static void job_task(void *arg)
{
    TickType_t stop_at = 0;
    job_msg_t m;
    for (;;) {
        TickType_t wait = portMAX_DELAY;
        if (s_running && !s_printing) {
            int32_t left = (int32_t)(stop_at - xTaskGetTickCount());
            wait = left > 0 ? (TickType_t)left : 0;
        }
        if (xQueueReceive(s_job_q, &m, wait) != pdTRUE) {
            if (s_running) { hw_stop(s_cfg.brake); snprintf(s_msg, sizeof s_msg, "motor stopped"); }
            continue;
        }
        switch (m.cmd) {
        case CMD_PRINT:
            if (s_orig_mode) mode_esp();
            if (s_running) hw_stop(s_cfg.brake);
            do_print();
            s_printing = false;
            touch_activity();
            break;
        case CMD_MOTOR:
            if (s_orig_mode) mode_esp();
            if (!s_running) hw_start();
            stop_at = xTaskGetTickCount() + pdMS_TO_TICKS(m.ms);
            snprintf(s_msg, sizeof s_msg, "motor running");
            break;
        case CMD_STOP:
            if (s_running) hw_stop(s_cfg.brake);
            snprintf(s_msg, sizeof s_msg, "stopped");
            break;
        case CMD_MODE_ORIG:
            if (!s_orig_mode) mode_original();
            snprintf(s_msg, sizeof s_msg, "label maker released");
            break;
        case CMD_MODE_ESP:
            if (s_orig_mode) mode_esp();
            break;
        case CMD_SLEEP:
            deep_sleep_now();                  /* does not return */
            break;
        }
    }
}

static bool job_send(job_cmd_t cmd, uint32_t ms)
{
    job_msg_t m = { .cmd = cmd, .ms = ms };
    return xQueueSend(s_job_q, &m, pdMS_TO_TICKS(100)) == pdTRUE;
}

/* =====================================================================
 *  Power management task
 * ===================================================================== */

static esp_pm_lock_handle_t s_fast_lock;
static volatile int s_clients = 0;

static void power_task(void *arg)
{
    bool fast = false;
    for (;;) {
        vTaskDelay(pdMS_TO_TICKS(1000));
        wifi_sta_list_t sl;
        s_clients = (esp_wifi_ap_get_sta_list(&sl) == ESP_OK) ? sl.num : 0;
        bool busy = s_printing || s_running || s_ota;
        if (busy) touch_activity();

        bool want_fast = s_clients > 0 || !s_orig_mode || busy;
        if (s_fast_lock && want_fast != fast) {
            if (want_fast) esp_pm_lock_acquire(s_fast_lock);
            else esp_pm_lock_release(s_fast_lock);
            fast = want_fast;
        }

        if (!busy && esp_timer_get_time() - s_last_act_us > (int64_t)IDLE_SLEEP_S * 1000000) {
            job_send(CMD_SLEEP, 0);
            vTaskDelay(pdMS_TO_TICKS(10000));
        }
    }
}

/* =====================================================================
 *  HTTP API
 * ===================================================================== */

extern const char index_html_start[] asm("_binary_index_html_start");
extern const char index_html_end[]   asm("_binary_index_html_end");
/* header logo - replace main/www/brand.png to change it */
extern const uint8_t brand_start[] asm("_binary_brand_png_start");
extern const uint8_t brand_end[]   asm("_binary_brand_png_end");

static void api_headers(httpd_req_t *req, const char *type)
{
    httpd_resp_set_hdr(req, "Access-Control-Allow-Origin", "*");
    httpd_resp_set_hdr(req, "Cache-Control", "no-store");
    httpd_resp_set_type(req, type);
}

static esp_err_t send_json(httpd_req_t *req, const char *json)
{
    api_headers(req, "application/json");
    return httpd_resp_sendstr(req, json);
}

static esp_err_t send_err(httpd_req_t *req, const char *status, const char *text)
{
    api_headers(req, "text/plain");
    httpd_resp_set_status(req, status);
    return httpd_resp_sendstr(req, text);
}

static bool query_u32(httpd_req_t *req, const char *key, uint32_t *out)
{
    char q[512], val[16];
    if (httpd_req_get_url_query_str(req, q, sizeof q) == ESP_OK &&
        httpd_query_key_value(q, key, val, sizeof val) == ESP_OK) {
        *out = (uint32_t)strtoul(val, NULL, 10);
        return true;
    }
    return false;
}

static int recv_all(httpd_req_t *req, char *buf, int len)
{
    int got = 0;
    while (got < len) {
        int r = httpd_req_recv(req, buf + got, len - got);
        if (r == HTTPD_SOCK_ERR_TIMEOUT) continue;
        if (r <= 0) return -1;
        got += r;
    }
    return got;
}

static esp_err_t h_badge(httpd_req_t *req)
{
    httpd_resp_set_type(req, "image/png");
    httpd_resp_set_hdr(req, "Cache-Control", "max-age=86400");
    return httpd_resp_send(req, (const char *)brand_start, brand_end - brand_start);
}

static esp_err_t h_index(httpd_req_t *req)
{
    touch_activity();
    httpd_resp_set_type(req, "text/html");
    httpd_resp_set_hdr(req, "Cache-Control", "no-cache");
    return httpd_resp_send(req, index_html_start, index_html_end - index_html_start);
}

/* Internal temperature sensor of the ESP32-C3. It measures the chip itself (not the air in
   the case), accuracy is a few °C. Readings are smoothed a little because single samples jump. */
static temperature_sensor_handle_t s_tsens;
static float s_temp = -1000.0f;

static void temp_init(void)
{
    temperature_sensor_config_t c = TEMPERATURE_SENSOR_CONFIG_DEFAULT(-10, 80);
    if (temperature_sensor_install(&c, &s_tsens) != ESP_OK || temperature_sensor_enable(s_tsens) != ESP_OK) {
        ESP_LOGW(TAG, "temperature sensor not available");
        s_tsens = NULL;
    }
}

static void temp_json(char *buf, size_t n)
{
    float t;
    if (!s_tsens || temperature_sensor_get_celsius(s_tsens, &t) != ESP_OK) { snprintf(buf, n, "null"); return; }
    s_temp = s_temp < -999.0f ? t : s_temp + 0.3f * (t - s_temp);
    snprintf(buf, n, "%.1f", (double)s_temp);
}

static esp_err_t h_status(httpd_req_t *req)
{
    int64_t idle = (esp_timer_get_time() - s_last_act_us) / 1000000;
    int64_t sleep_in = IDLE_SLEEP_S - idle;
    if (sleep_in < 0) sleep_in = 0;
    char out[420], temp[16];
    temp_json(temp, sizeof temp);
    snprintf(out, sizeof out,
             "{\"ver\":\"%s\",\"mode\":\"%s\",\"printing\":%s,\"running\":%s,"
             "\"progress\":%lu,\"total\":%lu,\"stored\":%lu,\"clients\":%d,"
             "\"idle_s\":%lld,\"sleep_in_s\":%lld,\"msg\":\"%s\",\"temp\":%s}",
             esp_app_get_description()->version, s_orig_mode ? "original" : "esp",
             s_printing ? "true" : "false", s_running ? "true" : "false",
             (unsigned long)s_progress, (unsigned long)s_total, (unsigned long)s_cache_cols,
             s_clients, (long long)idle, (long long)sleep_in, s_msg, temp);
    return send_json(req, out);
}

static const char *reset_name(esp_reset_reason_t r)
{
    switch (r) {
    case ESP_RST_POWERON:   return "power on";
    case ESP_RST_SW:        return "restart (update or command)";
    case ESP_RST_PANIC:     return "crash";
    case ESP_RST_INT_WDT:
    case ESP_RST_TASK_WDT:
    case ESP_RST_WDT:       return "watchdog";
    case ESP_RST_DEEPSLEEP: return "wake from deep sleep";
    case ESP_RST_BROWNOUT:  return "brown-out (supply too low)";
    case ESP_RST_EXT:       return "reset pin";
    default:                return "other";
    }
}

static esp_err_t h_info(httpd_req_t *req)
{
    esp_chip_info_t ci;
    esp_chip_info(&ci);
    uint32_t flash = 0;
    esp_flash_get_size(NULL, &flash);
    uint8_t m[6], a[6];
    esp_read_mac(m, ESP_MAC_WIFI_STA);
    esp_read_mac(a, ESP_MAC_WIFI_SOFTAP);
    const esp_app_desc_t *app = esp_app_get_description();
    const esp_partition_t *run = esp_ota_get_running_partition();
    const char *model = ci.model == CHIP_ESP32C3 ? "ESP32-C3" : "ESP32 (other)";
    char radio[48] = "";
    if (ci.features & CHIP_FEATURE_WIFI_BGN) strcat(radio, "Wi-Fi 2.4 GHz b/g/n");
    if (ci.features & CHIP_FEATURE_BLE) strcat(radio, radio[0] ? ", Bluetooth LE" : "Bluetooth LE");
    char out[700];
    snprintf(out, sizeof out,
             "{\"chip\":\"%s\",\"rev\":\"v%d.%d\",\"cores\":%d,\"mhz\":%lu,\"flash_mb\":%lu,"
             "\"emb_flash\":%s,\"radio\":\"%s\","
             "\"mac\":\"%02X:%02X:%02X:%02X:%02X:%02X\",\"ap_mac\":\"%02X:%02X:%02X:%02X:%02X:%02X\","
             "\"idf\":\"%s\",\"built\":\"%s %s\",\"slot\":\"%s\",\"slot_kb\":%lu,"
             "\"heap\":%lu,\"heap_min\":%lu,\"heap_total\":%u,\"uptime_s\":%lld,\"reset\":\"%s\"}",
             model, ci.revision / 100, ci.revision % 100, ci.cores,
             (unsigned long)esp_rom_get_cpu_ticks_per_us(), (unsigned long)(flash >> 20),
             (ci.features & CHIP_FEATURE_EMB_FLASH) ? "true" : "false", radio,
             m[0], m[1], m[2], m[3], m[4], m[5], a[0], a[1], a[2], a[3], a[4], a[5],
             esp_get_idf_version(), app->date, app->time,
             run ? run->label : "?", run ? (unsigned long)(run->size >> 10) : 0UL,
             (unsigned long)esp_get_free_heap_size(), (unsigned long)esp_get_minimum_free_heap_size(),
             (unsigned)heap_caps_get_total_size(MALLOC_CAP_DEFAULT),
             (long long)(esp_timer_get_time() / 1000000), reset_name(esp_reset_reason()));
    return send_json(req, out);
}

static esp_err_t send_settings(httpd_req_t *req, cfg_t *c)
{
    size_t cap = 512 + strlen(s_ui);
    char *out = malloc(cap);
    if (!out) return send_err(req, "500 Internal Server Error", "no memory");
    size_t o = snprintf(out, cap, "{");
    for (size_t i = 0; i < NFIELDS; i++) {
        o += snprintf(out + o, cap - o, "\"%s\":%lu,", s_fields[i].key, (unsigned long)*cfg_fld(c, i));
    }
    snprintf(out + o, cap - o, "\"ui\":%s}", s_ui);
    esp_err_t r = send_json(req, out);
    free(out);
    return r;
}

static esp_err_t h_settings_get(httpd_req_t *req)     /* saved user defaults */
{
    return send_settings(req, &s_def);
}

static esp_err_t h_settings_post(httpd_req_t *req)
{
    touch_activity();
    uint32_t v;
    if (query_u32(req, "reset", &v) && v) {
        cfg_reset();
        return send_settings(req, &s_def);
    }
    for (size_t i = 0; i < NFIELDS; i++) {
        if (query_u32(req, s_fields[i].key, &v)) {
            *s_fields[i].val = clamp_u32(v, s_fields[i].lo, s_fields[i].hi);
        }
    }
    uint32_t save = 0;
    query_u32(req, "save", &save);
    if (!save) {                                   /* session only: RAM, nothing stored */
        char sink[64];
        for (int left = req->content_len; left > 0; ) {
            int n = httpd_req_recv(req, sink, left < (int)sizeof sink ? left : (int)sizeof sink);
            if (n <= 0) break;
            left -= n;
        }
        return send_settings(req, &s_cfg);
    }
    bool ui = false;
    int len = req->content_len;
    if (len > 0) {
        if (len > UI_BLOB_MAX) return send_err(req, "400 Bad Request", "ui blob too large");
        char *b = malloc(len + 1);
        if (!b) return send_err(req, "500 Internal Server Error", "no memory");
        if (recv_all(req, b, len) < 0) { free(b); return ESP_FAIL; }
        b[len] = 0;
        char *s = b, *e = b + len - 1;
        while (*s == ' ' || *s == '\n' || *s == '\r' || *s == '\t') s++;
        while (e > s && (*e == ' ' || *e == '\n' || *e == '\r' || *e == '\t')) e--;
        if (*s == '{' && *e == '}') {
            e[1] = 0;
            strncpy(s_ui, s, UI_BLOB_MAX);
            s_ui[UI_BLOB_MAX] = 0;
            ui = true;
        }
        free(b);
    }
    cfg_save(ui);
    return send_settings(req, &s_cfg);
}

static esp_err_t h_upload(httpd_req_t *req)
{
    touch_activity();
    if (s_printing) return send_err(req, "409 Conflict", "busy printing");
    int len = req->content_len;
    if (len <= 0 || (len % 8) != 0 || len > MAX_COLS * 8) {
        return send_err(req, "400 Bad Request", "bitmap must be N*8 bytes, max 6000 columns");
    }
    uint32_t want = 0;
    query_u32(req, "hash", &want);

    free(s_cache_buf);                         /* delete the previous bitmap first */
    s_cache_buf = NULL; s_cache_cols = 0; s_cache_hash = 0;
    uint8_t *buf = malloc(len);
    if (!buf) return send_err(req, "500 Internal Server Error", "no memory");
    if (recv_all(req, (char *)buf, len) < 0) { free(buf); return ESP_FAIL; }
    uint32_t h = fnv1a(buf, len);
    if (want && h != want) { free(buf); return send_err(req, "400 Bad Request", "hash mismatch"); }
    s_cache_buf = buf; s_cache_cols = len / 8; s_cache_hash = h;
    char out[64];
    snprintf(out, sizeof out, "{\"stored\":%lu,\"hash\":%lu}", (unsigned long)s_cache_cols, (unsigned long)h);
    return send_json(req, out);
}

static esp_err_t h_print(httpd_req_t *req)
{
    touch_activity();
    if (s_printing) return send_err(req, "409 Conflict", "busy printing");
    if (s_ota) return send_err(req, "409 Conflict", "firmware update in progress");
    uint32_t h = 0;
    query_u32(req, "hash", &h);
    if (!s_cache_buf || h != s_cache_hash) return send_err(req, "409 Conflict", "not stored");
    s_printing = true;
    s_progress = 0; s_total = s_cache_cols;
    if (!job_send(CMD_PRINT, 0)) { s_printing = false; return send_err(req, "503 Service Unavailable", "queue full"); }
    char out[48];
    snprintf(out, sizeof out, "{\"printing\":%lu}", (unsigned long)s_cache_cols);
    return send_json(req, out);
}

static esp_err_t h_motor(httpd_req_t *req)
{
    touch_activity();
    if (s_printing) return send_err(req, "409 Conflict", "busy printing");
    uint32_t ms = 1000;
    query_u32(req, "ms", &ms);
    job_send(CMD_MOTOR, clamp_u32(ms, 10, MAX_RUN_MS));
    return send_json(req, "{\"ok\":true}");
}

static esp_err_t h_feed(httpd_req_t *req)
{
    touch_activity();
    if (s_printing) return send_err(req, "409 Conflict", "busy printing");
    float mm = HEAD_TO_BLADE_MM;
    char q[64], val[16];
    if (httpd_req_get_url_query_str(req, q, sizeof q) == ESP_OK &&
        httpd_query_key_value(q, "mm", val, sizeof val) == ESP_OK) {
        float v = strtof(val, NULL);
        if (v > 0 && v <= 200) mm = v;
    }
    /* one line period moves the tape one dot = 25.4/180 mm */
    uint32_t ms = (uint32_t)(mm / (25.4f / 180.0f) * (float)s_cfg.period / 1000.0f + 0.5f);
    job_send(CMD_MOTOR, clamp_u32(ms, 10, MAX_RUN_MS));
    char out[64];
    snprintf(out, sizeof out, "{\"ok\":true,\"mm\":%.1f,\"ms\":%lu}", mm, (unsigned long)ms);
    return send_json(req, out);
}

static esp_err_t h_stop(httpd_req_t *req)
{
    touch_activity();
    s_abort = true;
    job_send(CMD_STOP, 0);
    return send_json(req, "{\"ok\":true}");
}

static esp_err_t h_mode(httpd_req_t *req)
{
    touch_activity();
    char q[32], m[8] = "";
    if (httpd_req_get_url_query_str(req, q, sizeof q) == ESP_OK) httpd_query_key_value(q, "m", m, sizeof m);
    if (!strcmp(m, "orig")) {
        s_abort = true;
        job_send(CMD_MODE_ORIG, 0);
    } else if (!strcmp(m, "esp")) {
        job_send(CMD_MODE_ESP, 0);
    } else {
        return send_err(req, "400 Bad Request", "m=orig or m=esp");
    }
    return send_json(req, "{\"ok\":true}");
}

static esp_err_t h_ota(httpd_req_t *req)
{
    touch_activity();
    if (s_printing) return send_err(req, "409 Conflict", "busy printing");
    const esp_partition_t *part = esp_ota_get_next_update_partition(NULL);
    if (!part) return send_err(req, "500 Internal Server Error", "no OTA partition");
    if (req->content_len <= 0 || req->content_len > part->size) return send_err(req, "400 Bad Request", "bad image size");

    esp_ota_handle_t ota;
    if (esp_ota_begin(part, OTA_WITH_SEQUENTIAL_WRITES, &ota) != ESP_OK) {
        return send_err(req, "500 Internal Server Error", "ota_begin failed");
    }
    s_ota = true;
    char *buf = malloc(4096);
    if (!buf) { esp_ota_abort(ota); s_ota = false; return send_err(req, "500 Internal Server Error", "no memory"); }
    int remaining = req->content_len;
    bool first = true;
    esp_err_t res = ESP_OK;
    while (remaining > 0) {
        int r = httpd_req_recv(req, buf, remaining < 4096 ? remaining : 4096);
        if (r == HTTPD_SOCK_ERR_TIMEOUT) continue;
        if (r <= 0) { res = ESP_FAIL; break; }
        if (first && (uint8_t)buf[0] != 0xE9) { res = ESP_ERR_INVALID_ARG; break; }
        first = false;
        if (esp_ota_write(ota, buf, r) != ESP_OK) { res = ESP_FAIL; break; }
        remaining -= r;
    }
    free(buf);
    if (res != ESP_OK) {
        esp_ota_abort(ota);
        s_ota = false;
        return res == ESP_ERR_INVALID_ARG ? send_err(req, "400 Bad Request", "not an ESP32 app .bin") : ESP_FAIL;
    }
    esp_err_t err = esp_ota_end(ota);
    if (err != ESP_OK || esp_ota_set_boot_partition(part) != ESP_OK) {
        s_ota = false;
        return send_err(req, "400 Bad Request", err == ESP_ERR_OTA_VALIDATE_FAILED ? "image invalid" : "update failed");
    }
    send_json(req, "{\"ok\":true,\"msg\":\"update OK - rebooting\"}");
    vTaskDelay(pdMS_TO_TICKS(1000));
    if (!s_orig_mode) mode_original();
    esp_restart();
    return ESP_OK;
}

static void start_webserver(void)
{
    httpd_config_t cfg = HTTPD_DEFAULT_CONFIG();
    cfg.stack_size = 8192;
    cfg.recv_wait_timeout = 10;
    cfg.max_uri_handlers = 16;
    cfg.lru_purge_enable = true;
    httpd_handle_t srv = NULL;
    ESP_ERROR_CHECK(httpd_start(&srv, &cfg));
    const httpd_uri_t uris[] = {
        { .uri = "/",             .method = HTTP_GET,  .handler = h_index },
        { .uri = "/brand.png",     .method = HTTP_GET,  .handler = h_badge },
        { .uri = "/api/status",   .method = HTTP_GET,  .handler = h_status },
        { .uri = "/api/info",     .method = HTTP_GET,  .handler = h_info },
        { .uri = "/api/settings", .method = HTTP_GET,  .handler = h_settings_get },
        { .uri = "/api/settings", .method = HTTP_POST, .handler = h_settings_post },
        { .uri = "/api/upload",   .method = HTTP_POST, .handler = h_upload },
        { .uri = "/api/print",    .method = HTTP_POST, .handler = h_print },
        { .uri = "/api/motor",    .method = HTTP_POST, .handler = h_motor },
        { .uri = "/api/stop",     .method = HTTP_POST, .handler = h_stop },
        { .uri = "/api/feed",     .method = HTTP_POST, .handler = h_feed },
        { .uri = "/api/mode",     .method = HTTP_POST, .handler = h_mode },
        { .uri = "/api/ota",      .method = HTTP_POST, .handler = h_ota },
    };
    for (size_t i = 0; i < sizeof uris / sizeof uris[0]; i++) httpd_register_uri_handler(srv, &uris[i]);
}

/* =====================================================================
 *  Wi-Fi + startup
 * ===================================================================== */

/* tiny DNS server: "ptouch.mod" -> our address, everything else NXDOMAIN */
static uint32_t s_ap_ip;                           /* network byte order */

static void dns_task(void *arg)
{
    int sock = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    struct sockaddr_in a = { .sin_family = AF_INET, .sin_port = htons(53), .sin_addr.s_addr = htonl(INADDR_ANY) };
    if (sock < 0 || bind(sock, (struct sockaddr *)&a, sizeof a) < 0) {
        ESP_LOGW(TAG, "dns: no socket");
        vTaskDelete(NULL);
    }
    static uint8_t b[512];
    char name[128];
    for (;;) {
        struct sockaddr_in from; socklen_t fl = sizeof from;
        int n = recvfrom(sock, b, sizeof b, 0, (struct sockaddr *)&from, &fl);
        if (n < 12 || (b[2] & 0x80) || b[4] != 0 || b[5] != 1) continue;   /* one question */
        int p = 12, o = 0; bool bad = false;
        while (p < n && b[p]) {
            int l = b[p++];
            if (l > 63 || p + l > n || o + l + 2 > (int)sizeof name) { bad = true; break; }
            if (o) name[o++] = '.';
            for (int i = 0; i < l; i++) { char c = b[p++]; name[o++] = (c >= 'A' && c <= 'Z') ? c + 32 : c; }
        }
        if (bad || p + 5 > n) continue;
        name[o] = 0; p++;                                         /* zero label */
        uint16_t qtype = (b[p] << 8) | b[p + 1];
        p += 4;                                                   /* type + class */
        bool ours = !strcmp(name, "ptouch.mod") || !strcmp(name, "ptouch") || !strcmp(name, "ptouch.local");
        bool ans = ours && (qtype == 1 || qtype == 255);
        b[2] = 0x84 | (b[2] & 0x01);                              /* response, authoritative, keep RD */
        b[3] = 0x80 | (ours ? 0 : 3);                             /* RA, NOERROR / NXDOMAIN */
        b[6] = 0; b[7] = ans ? 1 : 0;
        b[8] = b[9] = b[10] = b[11] = 0;
        if (ans && p + 16 <= (int)sizeof b) {
            const uint8_t rr[12] = { 0xc0, 0x0c, 0, 1, 0, 1, 0, 0, 0, 60, 0, 4 };
            memcpy(b + p, rr, 12); memcpy(b + p + 12, &s_ap_ip, 4); p += 16;
        }
        sendto(sock, b, p, 0, (struct sockaddr *)&from, fl);
    }
}

static void wifi_ap_init(void)
{
    ESP_ERROR_CHECK(esp_netif_init());
    ESP_ERROR_CHECK(esp_event_loop_create_default());
    esp_netif_t *apif = esp_netif_create_default_wifi_ap();
    /* DHCP hands out our own address as DNS server, so "ptouch.mod" resolves */
    esp_netif_ip_info_t ip;
    esp_netif_get_ip_info(apif, &ip);
    s_ap_ip = ip.ip.addr;
    esp_netif_dhcps_stop(apif);
    uint8_t offer_dns = 0x02;                       /* OFFER_DNS */
    esp_netif_dhcps_option(apif, ESP_NETIF_OP_SET, ESP_NETIF_DOMAIN_NAME_SERVER, &offer_dns, sizeof offer_dns);
    esp_netif_dns_info_t dns = { 0 };
    dns.ip.type = ESP_IPADDR_TYPE_V4;
    dns.ip.u_addr.ip4.addr = ip.ip.addr;
    esp_netif_set_dns_info(apif, ESP_NETIF_DNS_MAIN, &dns);
    esp_netif_dhcps_start(apif);
    wifi_init_config_t init = WIFI_INIT_CONFIG_DEFAULT();
    ESP_ERROR_CHECK(esp_wifi_init(&init));
    wifi_config_t ap = {
        .ap = {
            .ssid = AP_SSID, .ssid_len = strlen(AP_SSID), .password = AP_PASS,
            .channel = 6, .max_connection = 2, .authmode = WIFI_AUTH_WPA2_PSK,
            .beacon_interval = AP_BEACON_MS, .pmf_cfg = { .required = false },
        },
    };
    ESP_ERROR_CHECK(esp_wifi_set_mode(WIFI_MODE_AP));
    ESP_ERROR_CHECK(esp_wifi_set_config(WIFI_IF_AP, &ap));
    ESP_ERROR_CHECK(esp_wifi_start());
    esp_wifi_set_max_tx_power(AP_TX_POWER_QDBM);
    ESP_LOGI(TAG, "AP \"%s\" up, http://192.168.4.1  or  http://ptouch.mod", AP_SSID);
    xTaskCreate(dns_task, "dns", 3072, NULL, 4, NULL);
}

void app_main(void)
{
    /* Power-up or wake: ORIGINAL mode, touch nothing */
    gpio_hold_dis(PIN_WAKE);
    mode_original();

    esp_err_t err = nvs_flash_init();
    if (err == ESP_ERR_NVS_NO_FREE_PAGES || err == ESP_ERR_NVS_NEW_VERSION_FOUND) {
        ESP_ERROR_CHECK(nvs_flash_erase());
        err = nvs_flash_init();
    }
    ESP_ERROR_CHECK(err);
    cfg_load();
    s_def = s_cfg;
    touch_activity();
#if ESP_IDF_VERSION >= ESP_IDF_VERSION_VAL(6, 0, 0)
    ESP_LOGI(TAG, "start, wake causes 0x%lx", (unsigned long)esp_sleep_get_wakeup_causes());
#else
    ESP_LOGI(TAG, "start, wake cause %d", (int)esp_sleep_get_wakeup_cause());
#endif

    esp_pm_config_t pm = { .max_freq_mhz = 160, .min_freq_mhz = 40, .light_sleep_enable = false };
    if (esp_pm_configure(&pm) != ESP_OK) ESP_LOGW(TAG, "power management not available");
    esp_pm_lock_create(ESP_PM_CPU_FREQ_MAX, 0, "fast", &s_fast_lock);

    s_job_q = xQueueCreate(8, sizeof(job_msg_t));
    xTaskCreate(job_task, "job", 4096, NULL, 20, NULL);

    temp_init();
    wifi_ap_init();
    start_webserver();
    xTaskCreate(power_task, "power", 3072, NULL, 5, NULL);

    esp_ota_mark_app_valid_cancel_rollback();
}
