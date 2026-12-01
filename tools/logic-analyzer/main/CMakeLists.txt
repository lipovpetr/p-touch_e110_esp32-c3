idf_component_register(SRCS "sniff.c"
                       EMBED_FILES "www/index.html"
                       PRIV_REQUIRES esp_driver_gpio esp_wifi esp_netif esp_event nvs_flash
                                     esp_http_server esp_hw_support esp_timer log mbedtls)
