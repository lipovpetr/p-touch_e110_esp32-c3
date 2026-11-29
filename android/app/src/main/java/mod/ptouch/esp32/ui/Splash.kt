package mod.ptouch.esp32.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import mod.ptouch.esp32.R
import mod.ptouch.esp32.Ctl

/** share of the screen width the pulsing logo image takes (1.0 = full width; transparent edges in brand.png count too) */
const val SPLASH_LOGO_WIDTH = 1.0f

/** Minimal loading screen: the app name breathing in Brother blue over a thin running line. */
@Composable
fun Splash() {
    val t = rememberInfiniteTransition(label = "splash")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a")
    val s by t.animateFloat(0.97f, 1.0f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "s")
    val x by t.animateFloat(-0.4f, 1f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "x")
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.brand), contentDescription = "P-touch E110 mod",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth(SPLASH_LOGO_WIDTH).alpha(a).graphicsLayer { scaleX = s; scaleY = s },
            )
            Spacer(Modifier.height(14.dp))
            Canvas(Modifier.width(160.dp).height(2.dp).clip(RoundedCornerShape(1.dp))) {
                drawRect(BrotherBlue.copy(alpha = 0.15f))
                drawRect(BrotherBlue, topLeft = Offset(size.width * x, 0f), size = Size(size.width * 0.4f, size.height))
            }
        }
    }
}

@Composable
fun Connecting(ctl: Ctl) {
    val t = rememberInfiniteTransition(label = "dots")
    val n by t.animateFloat(0f, 3.99f, infiniteRepeatable(tween(1200, easing = LinearEasing)), label = "n")
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LabelMakerAnim()
                Text(
                    if (ctl.connFailed) "Not connected" else "Connecting" + ".".repeat(n.toInt()).padEnd(3, ' '),
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold,
                    color = if (ctl.connFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.width(170.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(ctl.connMsg, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(0.85f))
            if (ctl.connFailed) {
                Spacer(Modifier.height(18.dp))
                BigButton("TRY AGAIN", modifier = Modifier.fillMaxWidth(0.7f)) { ctl.connect() }
                Spacer(Modifier.height(10.dp))
                Note("Switch the label maker on, then try again. Wi-Fi: PTouch-ESP")
            }
        }
    }
}
