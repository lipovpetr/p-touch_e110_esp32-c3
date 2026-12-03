idf_component_register(SRCS "main.c"
                       INCLUDE_DIRS "."
                       EMBED_FILES "www/index.html" "www/brand.png"
                       PRIV_REQUIRES esp_driver_gpio esp_driver_gptimer esp_timer
                                     esp_wifi esp_netif esp_event nvs_flash
                                     esp_http_server esp_rom log esp_pm esp_hw_support esp_driver_tsens
                                     app_update esp_app_format esp_system lwip spi_flash)
