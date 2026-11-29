package mod.ptouch.esp32

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import mod.ptouch.esp32.ui.App
import mod.ptouch.esp32.ui.PtouchTheme

class MainActivity : ComponentActivity() {
    private val ctl: Ctl by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PtouchTheme(ctl.prefs.theme) { App(ctl) } }
    }
}
