package mod.ptouch.esp32.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.icu.text.BreakIterator
import java.text.Normalizer
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Font choices - same keys as the web UI ("tfont" / "bfont"). */
class FontSet(val helsinki: Typeface?) {

    enum class Kind { CANVAS, GRID, SEG }

    class Info(
        val kind: Kind,
        val face: Typeface = Typeface.DEFAULT_BOLD,
        val upper: Boolean = false,
        val track: Float = 0f,
        val dot: Boolean = false,
    )

    fun info(key: String?): Info = when (key) {
        "pixel" -> Info(Kind.GRID)
        "dots" -> Info(Kind.GRID, dot = true)
        "seg" -> Info(Kind.SEG)
        "tech" -> Info(Kind.CANVAS, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD), upper = true, track = 0.2f)
        "helsinki" -> Info(Kind.CANVAS, helsinki ?: Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
        "serif" -> Info(Kind.CANVAS, Typeface.create(Typeface.SERIF, Typeface.BOLD))
        "monospace" -> Info(Kind.CANVAS, Typeface.create(Typeface.MONOSPACE, Typeface.BOLD))
        else -> Info(Kind.CANVAS, Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD))
    }

    companion object {
        val CHOICES = listOf(
            "helsinki" to "Helsinki-style",
            "sans-serif" to "Sans",
            "serif" to "Serif",
            "monospace" to "Mono",
            "tech" to "Wide tech",
            "pixel" to "Pixel (crisp 5x7)",
            "dots" to "Dot matrix (LED)",
            "seg" to "Segment (LCD)",
        )
    }
}

/** Text drawing for every label type. Output is pure black/white. */
class TextRender(private val fonts: FontSet) {

    private val emojiPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK }

    class Fit(val f: Int, val asc: Int, val lh: Int, val th: Int, val fi: FontSet.Info)

    fun graphemes(s: String): List<String> {
        val it = BreakIterator.getCharacterInstance()
        it.setText(s)
        val out = ArrayList<String>()
        var a = it.first()
        var b = it.next()
        while (b != BreakIterator.DONE) { out.add(s.substring(a, b)); a = b; b = it.next() }
        return out
    }

    fun isEmoji(g: String): Boolean {
        val cp = g.codePointAt(0)
        return cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
            cp in 0x2300..0x23FF || cp == 0x3030 || cp == 0x303D || cp == 0x3297 || cp == 0x3299
    }

    private fun prep(fi: FontSet.Info, s: String) =
        if (fi.upper || fi.kind != FontSet.Kind.CANVAS) s.uppercase() else s

    private fun paint(fi: FontSet.Info, f: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        typeface = fi.face
        textSize = f.toFloat()
        letterSpacing = fi.track
    }

    private fun gridScale(f: Int) = max(1, f / 7)

    private fun normCh(ch: String): String {
        val c = Normalizer.normalize(ch.uppercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}"), "")
        return Glyphs.GREEK[c] ?: c
    }

    private fun metrics(fi: FontSet.Info, f: Int, lines: List<String>): Pair<Int, Int> {
        if (fi.kind == FontSet.Kind.GRID) return 7 * gridScale(f) to 0
        if (fi.kind == FontSet.Kind.SEG) return f to 0
        val p = paint(fi, f)
        val r = Rect()
        var asc = 0
        var desc = 0
        (listOf("Hgjpqy") + lines.map { prep(fi, it) }).forEach { s ->
            if (s.isEmpty()) return@forEach
            p.getTextBounds(s, 0, s.length, r)
            asc = max(asc, -r.top)
            desc = max(desc, r.bottom)
        }
        return asc to desc
    }

    private fun emojiH(fi: FontSet.Info, f: Int) =
        if (fi.kind == FontSet.Kind.GRID) 7 * gridScale(f) else f

    /** width of one line in pixels */
    fun width(fi: FontSet.Info, f: Int, line: String): Float {
        val s = prep(fi, line)
        if (s.isEmpty()) return 0f
        if (fi.kind == FontSet.Kind.CANVAS) return paint(fi, f).measureText(s)
        val sc = if (fi.kind == FontSet.Kind.GRID) gridScale(f).toFloat() else f / 8f
        val adv = if (fi.kind == FontSet.Kind.GRID) 6 * sc else 6.5f * sc
        val tail = if (fi.kind == FontSet.Kind.GRID) sc else 2.5f * sc
        var w = 0f
        for (g in graphemes(s)) {
            w += if (isEmoji(g)) {
                emojiPaint.textSize = emojiH(fi, f) * 0.9f
                emojiPaint.measureText(g) + tail
            } else adv
        }
        return w - tail
    }

    private fun drawLine(k: Canvas, fi: FontSet.Info, f: Int, line: String, left: Float, base: Float) {
        val s = prep(fi, line)
        if (fi.kind == FontSet.Kind.CANVAS) { k.drawText(s, left, base, paint(fi, f)); return }
        val grid = fi.kind == FontSet.Kind.GRID
        val sc = if (grid) gridScale(f).toFloat() else f / 8f
        val adv = if (grid) 6 * sc else 6.5f * sc
        val tail = if (grid) sc else 2.5f * sc
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.FILL }
        val lw = max(1, (sc * 0.9f).roundToInt()).toFloat()
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = lw; strokeCap = Paint.Cap.ROUND
        }
        var cx = if (grid) left.roundToInt().toFloat() else left + lw / 2
        for (ch in graphemes(s)) {
            if (isEmoji(ch)) {
                emojiPaint.textSize = emojiH(fi, f) * 0.9f
                k.drawText(ch, cx, base, emojiPaint)
                cx += emojiPaint.measureText(ch) + tail
                continue
            }
            if (grid) {
                val top = base - 7 * sc
                Glyphs.G5[normCh(ch)]?.split(" ")?.let { rows ->
                    for (r in 0 until 7) for (q in 0 until 5) if (rows[r][q] == '1') {
                        val x0 = cx + q * sc
                        val y0 = top + r * sc
                        when {
                            fi.dot && sc >= 3 -> k.drawCircle(x0 + sc / 2, y0 + sc / 2, sc * 0.45f, fill)
                            fi.dot && sc == 2f -> k.drawRect(x0, y0, x0 + 1, y0 + 1, Label.black)
                            else -> k.drawRect(x0, y0, x0 + sc, y0 + sc, Label.black)
                        }
                    }
                }
            } else {
                val top = base - 8 * sc
                val c = normCh(ch)
                Glyphs.S14[c]?.forEach { seg ->
                    val l = Glyphs.SEGL[seg] ?: return@forEach
                    k.drawLine(
                        cx + l[0] * sc, top + lw / 2 + l[1] * (8 * sc - lw) / 8,
                        cx + l[2] * sc, top + lw / 2 + l[3] * (8 * sc - lw) / 8, stroke)
                }
                if (c == "." || c == ",") k.drawRect(cx + 1.5f * sc, base - lw, cx + 1.5f * sc + lw, base, Label.black)
                if (c == ":") {
                    k.drawRect(cx + 1.5f * sc, top + 2 * sc, cx + 1.5f * sc + lw, top + 2 * sc + lw, Label.black)
                    k.drawRect(cx + 1.5f * sc, top + 6 * sc - lw, cx + 1.5f * sc + lw, top + 6 * sc, Label.black)
                }
            }
            cx += adv
        }
    }

    /** biggest size (<= f0) whose lines fit maxH (and maxW if > 0) */
    fun fit(lines: List<String>, maxH: Int, maxW: Int, f0: Int, fontKey: String?): Fit {
        val fi = fonts.info(fontKey)
        var r: Fit? = null
        var f = max(6, f0)
        while (f >= 6) {
            val (asc, desc) = metrics(fi, f, lines)
            val gap = max(1, (f * 0.12f).roundToInt())
            val lh = asc + desc + gap
            val th = lines.size * lh - gap
            r = Fit(f, asc, lh, th, fi)
            if (th <= maxH && (maxW <= 0 || lines.all { width(fi, f, it) <= maxW })) return r
            f--
        }
        return r!!
    }

    /** lines centred (or left aligned) on cx, vertically centred in [top, top+h) */
    fun drawLines(k: Canvas, lines: List<String>, r: Fit, cx: Float, top: Int, h: Int, left: Boolean) {
        var y = (top + floor((h - r.th) / 2.0) + r.asc).toFloat()
        for (l in lines) {
            val w = width(r.fi, r.f, l)
            drawLine(k, r.fi, r.f, l, if (left) cx else (cx - w / 2).roundToInt().toFloat(), y)
            y += r.lh
        }
    }

    /** a block of text as black on transparent, already converted to black/white */
    fun block(lines: List<String>, maxH: Int, maxW: Int, f0: Int, fontKey: String?, left: Boolean): Bitmap {
        val r = fit(lines, maxH, maxW, f0, fontKey)
        val bw = max(1, ceil(lines.maxOf { width(r.fi, r.f, it) }).toInt() + 2)
        val bh = max(1, r.th)
        val b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        drawLines(Canvas(b), lines, r, if (left) 1f else bw / 2f, 0, bh, left)
        mono(b)
        return b
    }

    companion object {
        /**
         * Black/white conversion. Text pixels are black; colour emoji become line art:
         * outline and dark details black, light fills white, mid tones 50 % dots.
         */
        fun mono(b: Bitmap) {
            val w = b.width
            val h = b.height
            val p = IntArray(w * h)
            b.getPixels(p, 0, w, 0, 0, w, h)
            fun on(i: Int) = (p[i] ushr 24) > 120
            val out = IntArray(w * h)
            for (y in 0 until h) for (x in 0 until w) {
                val i = y * w + x
                if (!on(i)) continue
                val c = p[i]
                val l = (0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c)) / 255f
                val edge = x == 0 || y == 0 || x == w - 1 || y == h - 1 ||
                    !on(i - 1) || !on(i + 1) || !on(i - w) || !on(i + w)
                if (edge || l < 0.42f || (l < 0.68f && ((x + y) and 1) == 1)) out[i] = Color.BLACK
            }
            b.setPixels(out, 0, w, 0, 0, w, h)
        }
    }
}
