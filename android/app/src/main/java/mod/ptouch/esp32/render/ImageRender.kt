package mod.ptouch.esp32.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Photo / logo to label: rotate -> crop/zoom -> stepwise downscale -> grey -> auto levels ->
 * brightness/contrast -> gamma -> sharpen -> dither. Same steps and modes as the web UI.
 */
object ImageRender {

    class Opts(
        val rot: Int, val height: Int, val zoom: Float, val panX: Float, val panY: Float,
        val auto: Boolean, val contrast: Float, val brightness: Float, val gamma: Float,
        val sharpen: Float, val invert: Boolean, val mode: String, val threshold: Int,
    )

    val MODES = listOf(
        "fs" to "Photo (Floyd-Steinberg)",
        "st" to "Photo smooth (Stucki)",
        "at" to "Photo crisp (Atkinson)",
        "ht" to "Halftone dots",
        "bay" to "Pattern (Bayer)",
        "th" to "Logo / text (threshold)",
        "ot" to "Logo / text (auto threshold)",
    )

    private val BAYER8 = intArrayOf(0,32,8,40,2,34,10,42,48,16,56,24,50,18,58,26,12,44,4,36,14,46,6,38,60,28,52,20,62,30,54,22,
        3,35,11,43,1,33,9,41,51,19,59,27,49,17,57,25,15,47,7,39,13,45,5,37,63,31,55,23,61,29,53,21)
    private val CLUSTER = intArrayOf(24,10,12,26,35,47,49,37, 8,0,2,14,45,59,61,51, 22,6,4,16,43,57,63,53, 30,20,18,28,33,41,55,39,
        34,46,48,36,25,11,13,27, 44,58,60,50,9,1,3,15, 42,56,62,52,23,7,5,17, 32,40,54,38,31,21,19,29)

    /** source rotated onto white, long side capped at 1600 px */
    fun rotated(src: Bitmap, deg: Int): Bitmap {
        val s0 = min(1f, 1600f / max(src.width, src.height))
        val w = max(1, (src.width * s0).roundToInt())
        val h = max(1, (src.height * s0).roundToInt())
        val turn = deg % 180 != 0
        val o = Bitmap.createBitmap(if (turn) h else w, if (turn) w else h, Bitmap.Config.ARGB_8888)
        o.eraseColor(Color.WHITE)
        val m = Matrix()
        m.postScale(w.toFloat() / src.width, h.toFloat() / src.height)
        m.postTranslate(-w / 2f, -h / 2f)
        m.postRotate(deg.toFloat())
        m.postTranslate(o.width / 2f, o.height / 2f)
        Canvas(o).drawBitmap(src, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return o
    }

    private fun stepDown(src: Bitmap, crop: Rect, tw: Int, th: Int): Bitmap {
        var cur = Bitmap.createBitmap(src, crop.left, crop.top, max(1, crop.width()), max(1, crop.height()))
        while (cur.width / 2 >= tw * 1.5 && cur.height / 2 >= th * 1.5) {
            cur = Bitmap.createScaledBitmap(cur, max(1, cur.width / 2), max(1, cur.height / 2), true)
        }
        return Bitmap.createScaledBitmap(cur, tw, th, true)
    }

    private fun otsu(g: FloatArray): Int {
        val hist = IntArray(256)
        for (v in g) hist[v.toInt().coerceIn(0, 255)]++
        var sum = 0.0
        for (i in 0 until 256) sum += i * hist[i]
        var sB = 0.0; var wB = 0; var best = 0.0; var thr = 128
        val n = g.size
        for (t in 0 until 256) {
            wB += hist[t]; if (wB == 0) continue
            val wF = n - wB; if (wF == 0) break
            sB += t * hist[t]
            val mB = sB / wB; val mF = (sum - sB) / wF
            val v = wB.toDouble() * wF * (mB - mF) * (mB - mF)
            if (v > best) { best = v; thr = t }
        }
        return thr
    }

    /** returns the image placed in a 64-row label (white background) */
    fun render(rot: Bitmap, o: Opts, band: Label.Band): Bitmap {
        val th = o.height.coerceIn(8, band.h)
        val z = max(1f, o.zoom)
        val cw = rot.width / z
        val ch = rot.height / z
        val cx = (rot.width - cw) * o.panX.coerceIn(0f, 1f)
        val cy = (rot.height - ch) * o.panY.coerceIn(0f, 1f)
        val crop = Rect(cx.toInt(), cy.toInt(), min(rot.width, (cx + cw).toInt()), min(rot.height, (cy + ch).toInt()))
        val tw = max(1, (cw / ch * th).roundToInt())
        val s = stepDown(rot, crop, tw, th)
        val n = tw * th
        val px = IntArray(n)
        s.getPixels(px, 0, tw, 0, 0, tw, th)

        val g = FloatArray(n) { 0.2126f * Color.red(px[it]) + 0.7152f * Color.green(px[it]) + 0.0722f * Color.blue(px[it]) }
        if (o.auto) {
            val srt = g.copyOf().also { it.sort() }
            val lo = srt[(n * 0.01).toInt()]
            val hi = srt[min(n - 1, (n * 0.99).toInt())]
            if (hi - lo > 8) for (i in 0 until n) g[i] = (g[i] - lo) * 255f / (hi - lo)
        }
        val gm = max(0.2f, o.gamma)
        for (i in 0 until n) {
            val v = ((g[i] - 128) * o.contrast + 128 + o.brightness * 2.55f).coerceIn(0f, 255f)
            g[i] = 255f * (v / 255f).pow(1f / gm)
        }
        if (o.sharpen > 0) {
            val bl = FloatArray(n)
            for (y in 0 until th) for (x in 0 until tw) {
                var sm = 0f; var c = 0
                for (dy in -1..1) for (dx in -1..1) {
                    val xx = x + dx; val yy = y + dy
                    if (xx < 0 || yy < 0 || xx >= tw || yy >= th) continue
                    val w = if (dx != 0 || dy != 0) (if (dx != 0 && dy != 0) 1 else 2) else 4
                    sm += g[yy * tw + xx] * w; c += w
                }
                bl[y * tw + x] = sm / c
            }
            for (i in 0 until n) g[i] = g[i] + o.sharpen * (g[i] - bl[i])
        }
        if (o.invert) for (i in 0 until n) g[i] = 255 - g[i]

        val out = BooleanArray(n)
        when (o.mode) {
            "th", "ot" -> {
                val t = if (o.mode == "ot") otsu(g) else o.threshold
                for (i in 0 until n) out[i] = g[i] < t
            }
            "bay", "ht" -> {
                val m = if (o.mode == "bay") BAYER8 else CLUSTER
                for (y in 0 until th) for (x in 0 until tw) {
                    val i = y * tw + x
                    out[i] = g[i] < (m[(y and 7) * 8 + (x and 7)] + 0.5f) * 4
                }
            }
            else -> {
                val k = when (o.mode) {
                    "st" -> arrayOf(intArrayOf(1,0,8), intArrayOf(2,0,4), intArrayOf(-2,1,2), intArrayOf(-1,1,4), intArrayOf(0,1,8),
                        intArrayOf(1,1,4), intArrayOf(2,1,2), intArrayOf(-2,2,1), intArrayOf(-1,2,2), intArrayOf(0,2,4), intArrayOf(1,2,2), intArrayOf(2,2,1))
                    "at" -> arrayOf(intArrayOf(1,0,1), intArrayOf(2,0,1), intArrayOf(-1,1,1), intArrayOf(0,1,1), intArrayOf(1,1,1), intArrayOf(0,2,1))
                    else -> arrayOf(intArrayOf(1,0,7), intArrayOf(-1,1,3), intArrayOf(0,1,5), intArrayOf(1,1,1))
                }
                val div = when (o.mode) { "st" -> 42f; "at" -> 8f; else -> 16f }
                for (y in 0 until th) {
                    val ltr = (y and 1) == 0
                    for (q in 0 until tw) {
                        val x = if (ltr) q else tw - 1 - q
                        val i = y * tw + x
                        val old = g[i]
                        val b = old < 128
                        out[i] = b
                        val e = old - if (b) 0f else 255f
                        for (d in k) {
                            val xx = x + if (ltr) d[0] else -d[0]
                            val yy = y + d[1]
                            if (xx in 0 until tw && yy < th) g[yy * tw + xx] += e * d[2] / div
                        }
                    }
                }
            }
        }

        val c = Label.blank(tw)
        val y0 = (band.a + (band.h - th) / 2f).roundToInt()
        for (y in 0 until th) for (x in 0 until tw) if (out[y * tw + x]) c.setPixel(x, y0 + y, Color.BLACK)
        return c
    }
}
