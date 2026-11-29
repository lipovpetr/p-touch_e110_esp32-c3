package mod.ptouch.esp32.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import mod.ptouch.esp32.BuildConfig
import mod.ptouch.esp32.Ctl
import mod.ptouch.esp32.net.Esp

private fun dur(s: Long): String {
    val d = s / 86400; val h = s / 3600 % 24; val m = s / 60 % 60
    return (if (d > 0) "$d d " else "") + (if (d > 0 || h > 0) "$h h " else "") + "$m min"
}

@Composable
fun AboutPage(ctl: Ctl) {
    LaunchedEffect(Unit) { while (true) { ctl.loadInfo(); delay(5000) } }
    val i = ctl.info
    val dev = ctl.dev
    val kb = { n: Long -> "${n / 1024} KB" }

    Expandable("ESP32 board", startOpen = true) {
        if (i == null) Note("Needs firmware 5.6 or newer to show the board details.")
        else Dl(listOf(
            "Board" to "ESP32-C3 Super Mini",
            "Chip" to "${i.optString("chip")}, revision ${i.optString("rev")}",
            "CPU" to "RISC-V, ${i.optInt("cores")} core, running at ${i.optInt("mhz")} MHz",
            "Memory" to "${kb(i.optLong("heap"))} free of ${kb(i.optLong("heap_total"))} (lowest ${kb(i.optLong("heap_min"))})",
            "Flash" to "${i.optInt("flash_mb")} MB" + if (i.optBoolean("emb_flash")) " embedded" else "",
            "Radio" to i.optString("radio"),
            "MAC" to i.optString("mac"),
            "Wi-Fi AP MAC" to i.optString("ap_mac"),
            "Running for" to dur(i.optLong("uptime_s")),
            "Last start" to i.optString("reset"),
        ))
    }
    Expandable("Firmware") {
        Dl(listOfNotNull(
            "Version" to (ctl.status?.optString("ver") ?: "-"),
            i?.let { "Built" to it.optString("built") },
            i?.let { "Framework" to "ESP-IDF " + it.optString("idf") },
            i?.let { "Running slot" to "${it.optString("slot")} (${String.format("%.2f", it.optLong("slot_kb") / 1024f)} MB)" },
            "Updates" to "over Wi-Fi, two slots with automatic rollback",
            "Wi-Fi" to "Access point ${Esp.SSID}, channel 6, 2 dBm",
            "Address" to "http://${Esp.HOST} or http://ptouch.mod",
            "Clients" to (ctl.status?.optInt("clients")?.toString() ?: "-"),
            "Power saving" to "deep sleep after 15 min idle, wakes when the label maker is switched on",
        ))
    }
    Expandable("Label maker") {
        Dl(listOf(
            "Model" to "Brother P-touch E110",
            "Main controller" to "Renesas R5F100MHA (RL78/G13)",
            "Motor speed" to "BA6220L governor",
            "Motor switch" to "Q3 PNP high side",
            "Motor run" to "Q4",
            "Motor brake" to "Q2",
            "Power hold" to "Q5, controller pin 77, active low",
            "Head to blade" to "23.5 mm",
        ))
    }
    Expandable("Printhead") {
        Dl(listOf(
            "Type" to "Thermal line head",
            "Resolution" to "64 dots, 180 dpi (0.141 mm per dot)",
            "Printable rows" to "0-59 on 12 mm tape",
            "Line period" to (dev["period"]?.let { "$it µs (calibrated)" } ?: "-"),
            "Strobe (burn)" to (dev["burn"]?.let { "$it µs" } ?: "-"),
            "Heat history" to (dev["hist"]?.let { "$it µs" } ?: "-"),
            "CN1 pin 1, 10" to "Battery voltage",
            "CN1 pin 2" to "DATA (1 = black)",
            "CN1 pin 3" to "CLK, rising edge",
            "CN1 pin 4" to "LATCH, active low, 330 Ω to controller pin 50",
            "CN1 pin 5" to "Head logic 3.3 V",
            "CN1 pin 6, 7, 9" to "GND",
            "CN1 pin 8" to "STROBE, active high",
        ))
    }
    Expandable("ESP32 wiring") {
        Dl(listOf(
            "GPIO0" to "LATCH (CN1-4), wakes from deep sleep",
            "GPIO3" to "STROBE (CN1-8), 10 kΩ pull-down",
            "GPIO4" to "DATA (CN1-2)",
            "GPIO5" to "CLK (CN1-3)",
            "GPIO6" to "Controller RESET (low = held)",
            "GPIO7" to "Motor brake, Q2, 10 kΩ pull-down",
            "GPIO10" to "Motor run, Q4, 10 kΩ pull-down",
            "GPIO20" to "Power hold, Q5, active low",
            "GND" to "Board GND",
        ))
    }
    Expandable("About this app") {
        Dl(listOf(
            "App" to "P-touch mod",
            "Version" to "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            "Package" to BuildConfig.APPLICATION_ID,
            "Connection" to "joins ${Esp.SSID} by itself, keeps mobile data for other apps",
            "Printing" to "each label is sent to the label maker first, then printed from its memory",
            "Font" to "Helsinki-style = GNU FreeSans Bold (GPL with font exception)",
        ))
    }
    Text(
        "Made with ❤️\n@lipovpetr", textAlign = TextAlign.Center, fontSize = 15.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
    )
}
