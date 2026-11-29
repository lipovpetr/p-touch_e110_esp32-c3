package mod.ptouch.esp32.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import mod.ptouch.esp32.Ctl
import mod.ptouch.esp32.render.Label
import mod.ptouch.esp32.render.Stamp
import java.util.Calendar
import kotlin.math.roundToInt

@Composable
private fun DevField(ctl: Ctl, label: String, key: String, modifier: Modifier) {
    var text by remember(ctl.dev[key]) { mutableStateOf(ctl.dev[key]?.toString() ?: "") }
    Field(label, text, modifier, number = true) { v ->
        text = v
        v.toIntOrNull()?.let { ctl.setDev(key, it) }
    }
}

@Composable
private fun UField(ctl: Ctl, label: String, key: String, modifier: Modifier, number: Boolean = true) {
    Field(label, ctl.str(key), modifier, number = number) { ctl.set(key, it) }
}

@Composable
fun SettingsPage(ctl: Ctl) {
    var confirmReset by remember { mutableStateOf(false) }

    Expandable("My default settings", startOpen = true) {
        Note("Changes apply to this app session only. The web page and other phones start from your saved defaults. Saving also stores texts, fonts, cable size, image and strip options.")
        Pair2 {
            BigButton("SAVE AS MY DEFAULTS", Ok, modifier = Modifier.weight(1f)) { ctl.saveDefaults() }
            BigButton("DISCARD CHANGES", Slate, modifier = Modifier.weight(1f)) { ctl.discardSession() }
        }
        BigButton("FACTORY DEFAULTS", Bad) { confirmReset = true }
    }

    Expandable("Test prints") {
        Pair2 {
            BigButton("STAIRCASE", Slate, modifier = Modifier.weight(1f)) { ctl.print(Label.pattern(3), "staircase") }
            BigButton("ROW TEST", Slate, modifier = Modifier.weight(1f)) { ctl.print(Label.pattern(2), "row test") }
        }
        BigButton("BLACK BAR", Slate) { ctl.print(Label.pattern(1), "black bar") }
        Note("Row test: white lines every 8 rows (left) and 4 rows (right).")
    }

    Expandable("Motor") {
        UField(ctl, "Run time ms", "motms", Modifier)
        Pair2 {
            BigButton("RUN", modifier = Modifier.weight(1f)) { ctl.motor() }
            BigButton("STOP", Bad, modifier = Modifier.weight(1f)) { ctl.stop() }
        }
    }

    Expandable("Date and time") {
        Note("Added to text and cable labels when \"add date\" / \"add time\" is ticked. Uses this phone's clock at the moment of printing.")
        Pair2 {
            UField(ctl, "Date format", "dfmt", Modifier.weight(1f), number = false)
            UField(ctl, "Time format", "tfmt", Modifier.weight(1f), number = false)
        }
        Choice("Position", ctl.str("dtpos"), listOf("line" to "new line under the text", "same" to "same line, after the text")) { ctl.set("dtpos", it) }
        Note("Date: DD day, MM month, MMM Jan, YYYY or YY year. Time: HH 24-hour, hh 12-hour, MM minutes, SS seconds, A AM/PM.")
        val c = Calendar.getInstance()
        Note("Example: " + Stamp.date(c, ctl.str("dfmt")) + " " + Stamp.time(c, ctl.str("tfmt")))
    }

    Expandable("Print settings") {
        Note("For this session - use SAVE AS MY DEFAULTS to keep them.")
        Pair2 { DevField(ctl, "Burn µs (max 4400)", "burn", Modifier.weight(1f)); DevField(ctl, "Line period µs", "period", Modifier.weight(1f)) }
        Pair2 { DevField(ctl, "History boost µs", "hist", Modifier.weight(1f)); DevField(ctl, "Brake ms", "brake", Modifier.weight(1f)) }
        Pair2 { DevField(ctl, "Lead ms", "lead", Modifier.weight(1f)); DevField(ctl, "Tail ms", "tail", Modifier.weight(1f)) }
        Pair2 { DevField(ctl, "Preheat ms", "pre", Modifier.weight(1f)); DevField(ctl, "Preheat pulse µs", "preus", Modifier.weight(1f)) }
        Pair2 { UField(ctl, "Margin before (cols)", "mpre", Modifier.weight(1f)); UField(ctl, "Margin after (cols)", "mpost", Modifier.weight(1f)) }
        Pair2 { UField(ctl, "Top row", "ptop", Modifier.weight(1f)); UField(ctl, "Last row (text)", "pbot", Modifier.weight(1f)) }
        UField(ctl, "Last row (images)", "pboti", Modifier)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Tick("flip head order", (ctl.dev["flip"] ?: 0) != 0) { ctl.setDev("flip", if (it) 1 else 0) }
            Tick("invert data", (ctl.dev["inv"] ?: 0) != 0) { ctl.setDev("inv", if (it) 1 else 0) }
        }
        Tick("mirror the label", ctl.flag("mir")) { ctl.set("mir", if (it) "1" else "0") }
        val bt = ctl.labels.bandText(ctl); val bi = ctl.labels.bandImage(ctl)
        Note("Text/strip rows ${bt.a}-${bt.b} (${Label.mm(bt.h)}), image rows ${bi.a}-${bi.b} (${Label.mm(bi.h)})")
    }

    Expandable("Length calibration") {
        var measured by remember { mutableStateOf("") }
        var result by remember { mutableStateOf("") }
        val (_, cols) = Label.calibration(ctl.num("calD"))
        Note("Prints two 1-px lines. Measure left edge to left edge with a caliper, enter it, APPLY, then save as your defaults.")
        Pair2 {
            UField(ctl, "Distance mm", "calD", Modifier.weight(1f))
            Field("Measured mm", measured, Modifier.weight(1f), number = true) { measured = it }
        }
        Pair2 {
            BigButton("PRINT", modifier = Modifier.weight(1f)) { ctl.print(Label.calibration(ctl.num("calD")).first, "calibration") }
            BigButton("APPLY", Ok, modifier = Modifier.weight(1f)) {
                result = ctl.applyCalibration(measured.replace(',', '.').toFloatOrNull() ?: 0f)
            }
        }
        Note(if (result.isNotEmpty()) result else "Lines $cols columns apart = ${String.format("%.2f", cols / Label.PXMM)} mm nominal")
    }

    Expandable("Firmware update") {
        val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) ctl.ota(uri) }
        Note("Choose build/ptouch_esp.bin. The label maker restarts after the update and the app reconnects.")
        BigButton("CHOOSE .BIN AND UPDATE", enabled = ctl.busy == null) { pick.launch(arrayOf("application/octet-stream", "*/*")) }
        ctl.status?.optString("ver")?.let { Note("Running version $it") }
    }

    Expandable("App settings") {
        Toggle("Keep the screen on", ctl.prefs.keepScreenOn) { ctl.prefs.keep(it) }
        Toggle("Reconnect automatically", ctl.prefs.autoReconnect) { ctl.prefs.auto(it) }
        Choice("Theme", ctl.prefs.theme, listOf("system" to "Same as the phone", "light" to "Light", "dark" to "Dark")) { ctl.prefs.theme(it) }
        Note("These are stored on this phone only.")
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Factory defaults") },
            text = { Text("Erase your saved defaults on the label maker, including the length calibration?") },
            confirmButton = { TextButton(onClick = { confirmReset = false; ctl.factoryReset() }) { Text("ERASE") } },
            dismissButton = { TextButton(onClick = { confirmReset = false }) { Text("CANCEL") } },
        )
    }
}
