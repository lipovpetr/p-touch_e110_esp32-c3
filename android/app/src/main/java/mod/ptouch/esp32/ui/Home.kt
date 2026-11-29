package mod.ptouch.esp32.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private object Ico {
    const val TEXT = "M4 6V4h16v2M12 4v16M9 20h6"
    const val IMAGE = "M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zM11 10a2 2 0 1 1-4 0a2 2 0 1 1 4 0M21 17l-5-5-9 8"
    const val CABLE = "M2 12h6M16 12h6M16 12a4 4 0 1 1-8 0a4 4 0 1 1 8 0M8 9V5h-5M16 9V5h5"
    const val STRIP = "M3 7h18a1 1 0 0 1 1 1v8a1 1 0 0 1-1 1H3a1 1 0 0 1-1-1V8a1 1 0 0 1 1-1zM7 7v10M12 7v10M17 7v10"
    const val SETTINGS = "M15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z"
    const val ABOUT = "M22 12a10 10 0 1 1-20 0a10 10 0 1 1 20 0M12 16v-5M12 8h.01"
}

@Composable
private fun Tile(label: String, icon: String, iconColor: Color, modifier: Modifier, wide: Boolean = false, onClick: () -> Unit) {
    Card(
        modifier = modifier.height(if (wide) 76.dp else 120.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        if (wide) {
            Row(Modifier.fillMaxWidth().weight(1f).padding(14.dp), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                LineIcon(icon, iconColor, 40.dp)
                Text("  $label", fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
            }
        } else {
            Column(Modifier.fillMaxWidth().weight(1f).padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                LineIcon(icon, iconColor, 44.dp)
                Text(label, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
fun Home(go: (Page) -> Unit) {
    val blue = MaterialTheme.colorScheme.primary
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile("Text", Ico.TEXT, blue, Modifier.weight(1f)) { go(Page.TEXT) }
        Tile("Image", Ico.IMAGE, blue, Modifier.weight(1f)) { go(Page.IMAGE) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Tile("Cable wrap", Ico.CABLE, blue, Modifier.weight(1f)) { go(Page.CABLE) }
        Tile("Panel strip", Ico.STRIP, blue, Modifier.weight(1f)) { go(Page.STRIP) }
    }
    Tile("Settings", Ico.SETTINGS, Slate, Modifier.fillMaxWidth(), wide = true) { go(Page.SETTINGS) }
    Tile("About", Ico.ABOUT, Slate, Modifier.fillMaxWidth(), wide = true) { go(Page.ABOUT) }
}
