package mod.ptouch.esp32

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import mod.ptouch.esp32.ui.App
import mod.ptouch.esp32.ui.PtouchTheme

class MainActivity : ComponentActivity() {
    private val ctl: Ctl by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        /* the app is dark only: light status/navigation bar icons on every phone */
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { PtouchTheme { App(ctl) } }
    }
}
