package mod.ptouch.esp32.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import mod.ptouch.esp32.Ctl
import mod.ptouch.esp32.render.FontSet
import mod.ptouch.esp32.render.ImageRender
import mod.ptouch.esp32.render.Label
import java.util.Calendar
import kotlin.math.roundToInt

/** Save tape switch + feed button, on top of every print page */
@Composable
fun TapeCard(ctl: Ctl) {
    Section {
        Toggle("SAVE TAPE MODE", ctl.saveTape) { ctl.setSaveTape(it) }
        Note(if (ctl.saveTape) "Lead and tail are 0. Use FEED TO BLADE before cutting."
             else "Off: lead ${ctl.dev["lead"] ?: "-"} ms, tail ${ctl.dev["tail"] ?: "-"} ms.")
        BigButton("FEED TO BLADE (23.5 mm)", Ok) { ctl.feed() }
    }
}

private fun f1(v: Float) = if (v == v.roundToInt().toFloat()) v.roundToInt().toString() else v.toString()

@Composable
fun TextPage(ctl: Ctl, cable: Boolean) {
    TapeCard(ctl)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val ticking = ctl.flag("tdate") || ctl.flag("ttime")
    LaunchedEffect(ticking) { while (ticking) { delay(1000); now = System.currentTimeMillis() } }

    Section(if (cable) "Cable wrap" else "Text") {
        Field("Text (new line = second line on the label)", ctl.str("txt"), lines = 2) { ctl.set("txt", it) }
        Pair2 {
            Choice("Font", ctl.str("tfont"), FontSet.CHOICES, Modifier.weight(1f)) { ctl.set("tfont", it) }
            Field("Max size px", ctl.str("tsize"), Modifier.weight(1f), number = true) { ctl.set("tsize", it) }
        }
        Pair2 {
            Choice("Align", ctl.str("talign"), listOf("center" to "center", "left" to "left"), Modifier.weight(1f)) { ctl.set("talign", it) }
            Choice("Rotate", ctl.str("trot"), listOf("0" to "0", "90" to "90 (across tape)", "180" to "180", "270" to "270 (across tape)"),
                Modifier.weight(1f)) { ctl.set("trot", it) }
        }
        Tick("separator line 2 mm before and after", ctl.flag("tsep")) { ctl.set("tsep", if (it) "1" else "0") }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Tick("add date", ctl.flag("tdate")) { ctl.set("tdate", if (it) "1" else "0") }
            Tick("add time", ctl.flag("ttime")) { ctl.set("ttime", if (it) "1" else "0") }
        }
        if (cable) {
            Pair2 {
                Choice("Cable", ctl.str("cable"),
                    Ctl.CABLES.map { (k, n, d) -> k to "$n (Ø${f1(d)} = ${f1(Ctl.circOf(d))} mm)" } + ("custom" to "Custom"),
                    Modifier.weight(1f)) { ctl.set("cable", it) }
                Field("Circumference mm", ctl.str("ccirc"), Modifier.weight(1f), number = true) { ctl.set("ccirc", it) }
            }
            Note("The blank part = cable circumference + 4 mm, so the label is not too tight.")
        }
        val out = remember(ctl.u.toMap(), now, cable) {
            runCatching { ctl.labels.text(ctl, cable, Calendar.getInstance().apply { timeInMillis = now }) }.getOrNull()
        }
        Preview(out?.bmp)
        Note(out?.info ?: "")
        BigButton(if (cable) "PRINT CABLE LABEL" else "PRINT TEXT", enabled = ctl.busy == null) {
            ctl.print(ctl.labels.text(ctl, cable).bmp, if (cable) "cable label" else "text")
        }
    }
}

@Composable
fun StripPage(ctl: Ctl) {
    TapeCard(ctl)
    Section("Panel strip") {
        Field("One breaker per line. Name*N = N modules wide, | = second line", ctl.str("brk"), lines = 6) { ctl.set("brk", it) }
        Pair2 {
            Field("Module width mm", ctl.str("bmod"), Modifier.weight(1f), number = true) { ctl.set("bmod", it) }
            Field("Max size px", ctl.str("bfs"), Modifier.weight(1f), number = true) { ctl.set("bfs", it) }
        }
        Choice("Font", ctl.str("bfont"), FontSet.CHOICES) { ctl.set("bfont", it) }
        Tick("separator lines between breakers", ctl.flag("bsep")) { ctl.set("bsep", if (it) "1" else "0") }
        val out = remember(ctl.u.toMap()) { runCatching { ctl.labels.strip(ctl) }.getOrNull() }
        Preview(out?.bmp)
        Note(out?.info ?: "")
        BigButton("PRINT STRIP", enabled = ctl.busy == null) { ctl.print(ctl.labels.strip(ctl)?.bmp, "panel strip") }
    }
}

@Composable
fun ImagePage(ctl: Ctl) {
    TapeCard(ctl)
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) ctl.loadImage(uri)
    }
    Section("Image") {
        BigButton(if (ctl.image == null) "CHOOSE IMAGE" else "CHOOSE ANOTHER IMAGE", MaterialTheme.colorScheme.secondary) {
            pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        Choice("Mode", ctl.str("imode"), ImageRender.MODES) { ctl.set("imode", it) }
        Pair2 {
            Choice("Rotate", ctl.str("irot"), listOf("0" to "0", "90" to "90", "180" to "180", "270" to "270"), Modifier.weight(1f)) { ctl.set("irot", it) }
            Field("Height px", ctl.str("ih"), Modifier.weight(1f), number = true) { ctl.set("ih", it) }
        }
        if (ctl.str("imode") == "th")
            SliderRow("Threshold", ctl.num("ithr"), 0f..255f, ctl.num("ithr").roundToInt().toString()) { ctl.set("ithr", it.roundToInt().toString()) }
        SliderRow("Brightness", ctl.num("ibr"), -100f..100f, ctl.num("ibr").roundToInt().toString()) { ctl.set("ibr", it.roundToInt().toString()) }
        SliderRow("Contrast %", ctl.num("icon"), 20f..300f, ctl.num("icon").roundToInt().toString()) { ctl.set("icon", it.roundToInt().toString()) }
        SliderRow("Gamma", ctl.num("igam"), 0.4f..3f, String.format("%.2f", ctl.num("igam"))) { ctl.set("igam", String.format(java.util.Locale.US, "%.2f", it)) }
        SliderRow("Sharpen %", ctl.num("isharp"), 0f..200f, ctl.num("isharp").roundToInt().toString()) { ctl.set("isharp", it.roundToInt().toString()) }
        SliderRow("Zoom %", ctl.num("izoom"), 100f..400f, ctl.num("izoom").roundToInt().toString()) { ctl.set("izoom", it.roundToInt().toString()) }
        if (ctl.num("izoom") > 100f) {
            SliderRow("Pan left/right", ctl.num("ipx"), 0f..100f, ctl.num("ipx").roundToInt().toString()) { ctl.set("ipx", it.roundToInt().toString()) }
            SliderRow("Pan up/down", ctl.num("ipy"), 0f..100f, ctl.num("ipy").roundToInt().toString()) { ctl.set("ipy", it.roundToInt().toString()) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tick("auto levels", ctl.flag("iauto")) { ctl.set("iauto", if (it) "1" else "0") }
            Tick("invert", ctl.flag("iinv")) { ctl.set("iinv", if (it) "1" else "0") }
        }
        Tick("separator line 2 mm before and after", ctl.flag("isep")) { ctl.set("isep", if (it) "1" else "0") }
        val img = ctl.image
        val out = remember(ctl.u.toMap(), img) { runCatching { ctl.imageLabel() }.getOrNull() }
        Preview(out)
        Note(if (out == null) "Choose a photo or logo." else Label.mm(out.width + ctl.num("mpre").roundToInt() + ctl.num("mpost").roundToInt()) + " incl. margins")
        BigButton("PRINT IMAGE", enabled = img != null && ctl.busy == null) { ctl.print(out, "image") }
    }
}
