package mod.ptouch.esp32.net

/** Fixed values of the label maker's access point (see the firmware). */
object Esp {
    const val SSID = "PTouch-ESP"
    const val PASS = "ptouch123"
    const val HOST = "192.168.4.1"
    const val BASE = "http://$HOST"
}
