package mod.ptouch.esp32.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import mod.ptouch.esp32.R

/**
 * Header logo "P-touch E110 mod V5" - one image: res/drawable-nodpi/brand.png.
 * Replace that file to change it (same file as main/www/brand.png in the firmware).
 */
@Composable
fun Brand(scale: Float = 1f, modifier: Modifier = Modifier) {
    Image(
        painter = painterResource(R.drawable.brand), contentDescription = "P-touch E110 mod",
        modifier = modifier.height((44 * scale).dp),
    )
}

private const val BODY = "M30,4 H232 Q258,4 258,30 V95 Q258,120 234,134 V232 Q234,256 222,268 V408 Q222,476 152,478 H86 Q20,476 20,408 V268 Q6,256 4,232 V32 Q4,4 30,4 Z"
private const val CUTTER = "M204,6 Q236,-2 254,10 Q262,40 258,66 Q250,84 236,82 Q226,40 204,6 Z"
private val ORANGE = Color(0xFFFF7A1A)
private val ORANGE_EDGE = Color(0xFFE4600C)
private val PANEL = Color(0xFF1B1B1D)
private val KEY = Color(0xFF3B3B3E)
private val LCD = Color(0xFFB7BCB2)
private val WHITE = Color(0xFFF3F3F1)
private val CUT = Color(0xFFEEEEEC)
private val CUT_EDGE = Color(0xFFCFCFCA)

/** Drawing of the orange label maker; tape slides out of the cutter while it bobs. */
@Composable
fun LabelMakerAnim(modifier: Modifier = Modifier) {
    val t = rememberInfiniteTransition(label = "device")
    val tape by t.animateFloat(0f, 0f, infiniteRepeatable(keyframes {
        durationMillis = 2400
        0f at 0; 0f at 360 using FastOutSlowInEasing; 26f at 1440; 26f at 1680 using FastOutSlowInEasing; 0f at 2400
    }), label = "tape")
    val bob by t.animateFloat(0f, -5f, infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "bob")
    val body = remember { PathParser().parsePathString(BODY).toPath() }
    val cutter = remember { PathParser().parsePathString(CUTTER).toPath() }
    Canvas(modifier.size(92.dp, 158.dp)) {
        val k = size.width / 290f
        scale(k, pivot = Offset.Zero) {
            translate(6f, 14f + bob) {
                rr(236f + tape, 22f, 30f, 16f, 2f, WHITE)
                drawRoundRect(CUT_EDGE, Offset(236f + tape, 22f), Size(30f, 16f), CornerRadius(2f), style = Stroke(2f))
                drawPath(body, ORANGE)
                drawPath(body, ORANGE_EDGE, style = Stroke(3f))
                drawPath(cutter, CUT)
                drawPath(cutter, CUT_EDGE, style = Stroke(2f))
                rr(24f, 26f, 192f, 120f, 18f, PANEL)
                rr(44f, 46f, 152f, 62f, 4f, LCD)
                rr(24f, 150f, 192f, 64f, 14f, PANEL)
                for (r in 0 until 2) for (c in 0 until 4) rr(34f + c * 45f, 156f + r * 28f, 39f, 21f, 5f, KEY)
                rr(26f, 222f, 188f, 26f, 8f, WHITE)
                rr(34f, 262f, 172f, 170f, 22f, PANEL)
                for (r in 0 until 5) for (c in 0 until 10) rr(44f + c * 15.4f, 272f + r * 31f, 12f, 23f, 3f, KEY)
            }
        }
    }
}

private fun DrawScope.rr(x: Float, y: Float, w: Float, h: Float, r: Float, c: Color) =
    drawRoundRect(c, Offset(x, y), Size(w, h), CornerRadius(r))
