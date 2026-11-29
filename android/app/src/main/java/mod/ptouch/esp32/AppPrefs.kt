package mod.ptouch.esp32

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Settings of the app itself (stored on the phone, not on the label maker). */
class AppPrefs(context: Context) {
    private val sp = context.getSharedPreferences("app", Context.MODE_PRIVATE)

    var keepScreenOn by mutableStateOf(sp.getBoolean("keep", true))
        private set
    var theme by mutableStateOf(sp.getString("theme", "system") ?: "system")
        private set
    var autoReconnect by mutableStateOf(sp.getBoolean("auto", true))
        private set

    fun keep(v: Boolean) { keepScreenOn = v; sp.edit().putBoolean("keep", v).apply() }
    fun theme(v: String) { theme = v; sp.edit().putString("theme", v).apply() }
    fun auto(v: Boolean) { autoReconnect = v; sp.edit().putBoolean("auto", v).apply() }
}
