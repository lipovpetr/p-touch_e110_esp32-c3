package mod.ptouch.esp32.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Brother logo blue (#0D2EA0) */
val BrotherBlue = Color(0xFF0D2EA0)
val Ok = Color(0xFF2E7D32)
val Bad = Color(0xFFC62828)
val Slate = Color(0xFF455A64)

private val Dark = darkColorScheme(
    primary = Color(0xFF64A0F0), onPrimary = Color(0xFF0B1C33),
    secondary = Color(0xFF90A4AE), onSecondary = Color.Black,
    background = Color(0xFF111417), onBackground = Color(0xFFE8EAED),
    surface = Color(0xFF1C2024), onSurface = Color(0xFFE8EAED),
    surfaceVariant = Color(0xFF2A2F34), onSurfaceVariant = Color(0xFF9AA4AD),
    error = Color(0xFFEF5350),
)

/** The app always uses the dark colours. */
@Composable
fun PtouchTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = Dark, content = content)
}
