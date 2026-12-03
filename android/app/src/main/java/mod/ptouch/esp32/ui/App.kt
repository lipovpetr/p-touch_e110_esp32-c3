package mod.ptouch.esp32.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mod.ptouch.esp32.Ctl

enum class Page(val title: String) {
    HOME(""), TEXT("Text"), IMAGE("Image"), CABLE("Cable wrap"),
    STRIP("Panel strip"), SETTINGS("Settings"), ABOUT("About")
}

@Composable
fun App(ctl: Ctl) {
    val view = LocalView.current
    DisposableEffect(ctl.prefs.keepScreenOn) {
        view.keepScreenOn = ctl.prefs.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    AnimatedContent(ctl.phase, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "phase") { ph ->
        when (ph) {
            Ctl.Phase.SPLASH -> Splash()
            Ctl.Phase.CONNECTING -> Connecting(ctl)
            Ctl.Phase.READY -> Main(ctl)
        }
    }
}

@Composable
private fun Main(ctl: Ctl) {
    var page by rememberSaveable { mutableStateOf(Page.HOME) }
    val snack = remember { SnackbarHostState() }
    var lastErr by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        ctl.msgs.collect { (m, err) -> lastErr = err; snack.currentSnackbarData?.dismiss(); snack.showSnackbar(m) }
    }
    BackHandler(enabled = page != Page.HOME) { page = Page.HOME }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars).imePadding()) {
            TopBar(ctl, page) { page = Page.HOME }
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier.widthIn(max = 900.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (page) {
                        Page.HOME -> Home { page = it }
                        Page.TEXT -> TextPage(ctl, cable = false)
                        Page.CABLE -> TextPage(ctl, cable = true)
                        Page.IMAGE -> ImagePage(ctl)
                        Page.STRIP -> StripPage(ctl)
                        Page.SETTINGS -> SettingsPage(ctl)
                        Page.ABOUT -> AboutPage(ctl)
                    }
                    Spacer(Modifier.height(60.dp))
                }
            }
        }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.systemBars).padding(12.dp)) {
            Snackbar(it, containerColor = if (lastErr) MaterialTheme.colorScheme.error else Color(0xFF263238), contentColor = Color.White)
        }
    }
}

@Composable
private fun TopBar(ctl: Ctl, page: Page, onBack: () -> Unit) {
    val st = ctl.status
    val esp = st?.optString("mode") == "esp"
    val printing = st?.optBoolean("printing") == true
    val running = st?.optBoolean("running") == true
    val pill = when {
        !ctl.online -> "offline"
        ctl.busy != null -> ctl.busy!!
        printing -> "Printing ${st?.optInt("progress")}/${st?.optInt("total")}"
        running -> "Motor running"
        esp -> "ESP mode"
        else -> "Label maker"
    }
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 2.dp) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Brand()
                Spacer(Modifier.weight(1f))
                /* ESP32 chip temperature (firmware 5.8+), only while online */
                val temp = st?.takeIf { ctl.online && !it.isNull("temp") }?.optDouble("temp")
                if (temp != null && !temp.isNaN()) {
                    val tc = when { temp >= 70 -> Bad; temp >= 55 -> Color(0xFFE65100); else -> MaterialTheme.colorScheme.onSurface }
                    Text(
                        "${Math.round(temp)} °C", fontSize = 13.sp, maxLines = 1, color = tc,
                        modifier = Modifier.background(
                            if (temp >= 55) tc.copy(alpha = 0.18f) else Color(0x22888888), RoundedCornerShape(20.dp)
                        ).padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                    Spacer(Modifier.padding(4.dp))
                }
                Text(
                    pill, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (!ctl.online) MaterialTheme.colorScheme.error else if (esp) Ok else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.background(
                        if (esp) Ok.copy(alpha = 0.18f) else Color(0x22888888), RoundedCornerShape(20.dp)
                    ).padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
            val total = st?.optInt("total") ?: 0
            LinearProgressIndicator(
                progress = { if (printing && total > 0) (st?.optInt("progress") ?: 0) / total.toFloat() else 0f },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp),
            )
            if (printing || running || esp) {
                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (printing || running) BigButton("STOP", Bad, modifier = Modifier.weight(1f)) { ctl.stop() }
                    else BigButton("RELEASE TO LABEL MAKER", Slate, modifier = Modifier.weight(1f)) { ctl.release() }
                }
            }
            if (!ctl.online) {
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Connection lost - reconnecting", fontSize = 13.sp, color = MaterialTheme.colorScheme.error, modifier = Modifier.weight(1f))
                    TextButton(onClick = { ctl.reconnect() }) { Text("RECONNECT") }
                }
            }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (page != Page.HOME) {
                    Row(
                        Modifier.background(Slate, RoundedCornerShape(10.dp)).clickable { onBack() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) { BackChevron(Color.White); Text("Menu", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                    Spacer(Modifier.padding(5.dp))
                }
                Text(page.title, fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
                if (ctl.dirty) {
                    Spacer(Modifier.weight(1f))
                    Text("● not saved as default", fontSize = 12.sp, color = Color(0xFFE65100))
                }
            }
        }
    }
}
