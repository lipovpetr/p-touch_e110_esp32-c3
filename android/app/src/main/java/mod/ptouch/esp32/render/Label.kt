package mod.ptouch.esp32.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Label geometry - identical to the web UI and the firmware. */
object Label {
    const val H = 64
    const val PXMM = 180f / 25.4f
    const val MAXC = 6000
    const val WRAP_EXTRA_MM = 4f

    fun mm(cols: Int) = String.format("%.1f mm", cols / PXMM)

    /** white 64-row canvas */
    fun blank(w: Int): Bitmap = Bitmap.createBitmap(max(1, w), H, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.WHITE)
    }

    val black = Paint().apply { color = Color.BLACK; isAntiAlias = false; style = Paint.Style.FILL }

    data class Band(val a: Int, val b: Int) { val h get() = b - a + 1 }

    fun band(top: Int, bottom: Int): Band {
        val a = top.coerceIn(0, 63)
        var b = bottom.coerceIn(0, 63)
        if (b < a + 7) b = min(63, a + 7)
        return Band(a, b)
    }

    /** 1-px separator lines 2 mm before and after */
    fun withSep(c: Bitmap): Bitmap {
        val gap = (2 * PXMM).roundToInt()
        val w = c.width + 2 * gap + 2
        val o = blank(w)
        val k = Canvas(o)
        k.drawBitmap(c, (gap + 1).toFloat(), 0f, null)
        k.drawRect(0f, 0f, 1f, H.toFloat(), black)
        k.drawRect((w - 1).toFloat(), 0f, w.toFloat(), H.toFloat(), black)
        return o
    }

    fun concat(a: Bitmap, gap: Int, b: Bitmap): Bitmap {
        val o = blank(a.width + gap + b.width)
        val k = Canvas(o)
        k.drawBitmap(a, 0f, 0f, null)
        k.drawBitmap(b, (a.width + gap).toFloat(), 0f, null)
        return o
    }

    /**
     * Column bytes for the firmware: per column 8 bytes, byte k bit b = row 8k+b (row 0 = top),
     * with blank margins before/after and optional mirror.
     */
    fun pack(c: Bitmap, pre: Int, post: Int, mirror: Boolean): ByteArray {
        val w = c.width
        val px = IntArray(w * H)
        c.getPixels(px, 0, w, 0, 0, w, H)
        val n = pre + w + post
        val out = ByteArray(n * 8)
        for (col in 0 until w) {
            val oc = pre + if (mirror) w - 1 - col else col
            for (r in 0 until H) {
                if (Color.red(px[r * w + col]) < 128) {
                    val i = oc * 8 + (r shr 3)
                    out[i] = (out[i].toInt() or (1 shl (r and 7))).toByte()
                }
            }
        }
        return out
    }

    /** FNV-1a 32 bit, as an unsigned decimal string (same as the web UI) */
    fun fnv(b: ByteArray): String {
        var h = 0x811c9dc5.toInt()
        for (x in b) {
            h = h xor (x.toInt() and 0xff)
            h *= 16777619
        }
        return (h.toLong() and 0xffffffffL).toString()
    }

    /** test patterns: 1 black bar, 2 row test, 3 staircase */
    fun pattern(k: Int): Bitmap {
        val w = when (k) { 1 -> 120; 2 -> 80; else -> 192 }
        val c = blank(w)
        val x = Canvas(c)
        val white = Paint().apply { color = Color.WHITE }
        when (k) {
            1 -> x.drawRect(0f, 0f, w.toFloat(), H.toFloat(), black)
            2 -> {
                x.drawRect(0f, 0f, w.toFloat(), H.toFloat(), black)
                for (r in 8 until H step 8) x.drawRect(0f, r.toFloat(), w.toFloat(), r + 1f, white)
                for (r in 4 until H step 8) x.drawRect(w / 2f, r.toFloat(), w.toFloat(), r + 1f, white)
            }
            else -> {
                for (i in 0 until w) x.drawRect(i.toFloat(), (i % H).toFloat(), i + 1f, (i % H) + 1f, black)
                x.drawRect(0f, 0f, 24f, 4f, black)
            }
        }
        return c
    }

    /** two 1-px lines D mm apart, for length calibration */
    fun calibration(dMm: Float): Pair<Bitmap, Int> {
        val cols = (max(5f, dMm) * PXMM).roundToInt()
        val c = blank(cols + 1)
        val x = Canvas(c)
        x.drawRect(0f, 0f, 1f, H.toFloat(), black)
        x.drawRect(cols.toFloat(), 0f, cols + 1f, H.toFloat(), black)
        return c to cols
    }
}
