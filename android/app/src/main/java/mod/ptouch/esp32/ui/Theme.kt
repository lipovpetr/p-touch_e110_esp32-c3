package mod.ptouch.esp32.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Brother logo blue (#0D2EA0) */
val BrotherBlue = Color(0xFF0D2EA0)
val Ok = Color(0xFF2E7D32)
val Bad = Color(0xFFC62828)
val Slate = Color(0xFF455A64)

private val Light = lightColorScheme(
    primary = Color(0xFF1565C0), onPrimary = Color.White,
    secondary = Slate, onSecondary = Color.White,
    background = Color(0xFFF2F4F7), onBackground = Color(0xFF1B1F23),
    surface = Color.White, onSurface = Color(0xFF1B1F23),
    surfaceVariant = Color(0xFFE7EAEE), onSurfaceVariant = Color(0xFF5F6B76),
    error = Bad,
)

private val Dark = darkColorScheme(
    primary = Color(0xFF64A0F0), onPrimary = Color(0xFF0B1C33),
    secondary = Color(0xFF90A4AE), onSecondary = Color.Black,
    background = Color(0xFF111417), onBackground = Color(0xFFE8EAED),
    surface = Color(0xFF1C2024), onSurface = Color(0xFFE8EAED),
    surfaceVariant = Color(0xFF2A2F34), onSurfaceVariant = Color(0xFF9AA4AD),
    error = Color(0xFFEF5350),
)

@Composable
fun PtouchTheme(mode: String = "system", content: @Composable () -> Unit) {
    val dark = when (mode) { "dark" -> true; "light" -> false; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)
}
