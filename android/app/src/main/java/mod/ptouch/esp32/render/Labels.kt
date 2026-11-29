package mod.ptouch.esp32.render

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Settings as the renderers see them (keys are the web UI's "U" keys). */
interface Opts {
    fun num(k: String): Float
    fun str(k: String): String
    fun flag(k: String) = num(k) != 0f
}

/** Text, cable wrap and panel strip labels. */
class Labels(private val text: TextRender) {

    class Out(val bmp: Bitmap, val info: String)

    fun bandText(o: Opts) = Label.band(o.num("ptop").roundToInt(), o.num("pbot").roundToInt())
    fun bandImage(o: Opts) = Label.band(o.num("ptop").roundToInt(), o.num("pboti").roundToInt())
    fun cols(o: Opts, n: Int) = n + o.num("mpre").roundToInt() + o.num("mpost").roundToInt()

    fun stamp(o: Opts, now: Calendar): String {
        val parts = ArrayList<String>()
        if (o.flag("tdate")) parts.add(Stamp.date(now, o.str("dfmt")))
        if (o.flag("ttime")) parts.add(Stamp.time(now, o.str("tfmt")))
        return parts.joinToString(" ")
    }

    fun labelText(o: Opts, now: Calendar): String {
        val t = o.str("txt")
        val s = stamp(o, now)
        if (s.isEmpty()) return t.ifEmpty { " " }
        if (t.isBlank()) return s
        return if (o.str("dtpos") == "same") "$t $s" else "$t\n$s"
    }

    fun text(o: Opts, cable: Boolean, now: Calendar = Calendar.getInstance()): Out {
        val b = bandText(o)
        val lines = labelText(o, now).split("\n")
        val rot = o.num("trot").roundToInt()
        val across = rot == 90 || rot == 270
        val left = o.str("talign") == "left"
        val size = o.num("tsize").roundToInt()
        val blk = if (across) text.block(lines, 100000, b.h - 2, size, o.str("tfont"), left)
                  else text.block(lines, b.h, 0, min(size, b.h), o.str("tfont"), left)
        val bw = blk.width
        val bh = blk.height
        val c = Label.blank(if (across) bh else bw)
        val k = Canvas(c)
        val p = Paint()
        if (!across) {
            val y0 = b.a + (b.h - bh) / 2
            if (rot == 180) { k.translate(bw.toFloat(), (y0 + bh).toFloat()); k.rotate(180f); k.drawBitmap(blk, 0f, 0f, p) }
            else k.drawBitmap(blk, 0f, y0.toFloat(), p)
        } else {
            val y0 = b.a + max(0, (b.h - bw) / 2)
            if (rot == 90) { k.translate(bh.toFloat(), y0.toFloat()); k.rotate(90f) }
            else { k.translate(0f, (y0 + bw).toFloat()); k.rotate(-90f) }
            k.drawBitmap(blk, 0f, 0f, p)
        }
        val part = if (o.flag("tsep")) Label.withSep(c) else c
        if (!cable) return Out(part, Label.mm(cols(o, part.width)) + " incl. margins")
        val gap = ((max(1f, o.num("ccirc")) + Label.WRAP_EXTRA_MM) * Label.PXMM).roundToInt()
        val all = Label.concat(part, gap, part)
        return Out(all, Label.mm(cols(o, all.width)) + " incl. margins - each flag " +
            Label.mm(part.width) + ", around the cable " + Label.mm(gap))
    }

    fun strip(o: Opts): Out? {
        val mod = max(5f, o.num("bmod"))
        val items = o.str("brk").split("\n").map { it.trim() }.filter { it.isNotEmpty() }
        if (items.isEmpty()) return null
        class Cell(val t: String, val a: Int, val b: Int)
        val cells = ArrayList<Cell>()
        var cum = 0f
        val re = Regex("^(.*)\\*(\\d+(?:\\.\\d+)?)\\s*$")
        for (it in items) {
            var n = 1f
            var t = it
            re.find(it)?.let { m -> t = m.groupValues[1].trim(); n = m.groupValues[2].toFloatOrNull() ?: 1f }
            cells.add(Cell(t, (cum * Label.PXMM).roundToInt(), ((cum + n * mod) * Label.PXMM).roundToInt()))
            cum += n * mod
        }
        val w = cells.last().b + 1
        val c = Label.blank(w)
        val k = Canvas(c)
        val b = bandText(o)
        for (cl in cells) {
            if (o.flag("bsep")) {
                k.drawRect(cl.a.toFloat(), b.a.toFloat(), cl.a + 1f, (b.a + b.h).toFloat(), Label.black)
                k.drawRect(cl.b.toFloat(), b.a.toFloat(), cl.b + 1f, (b.a + b.h).toFloat(), Label.black)
            }
            if (cl.t.isBlank()) continue
            val lines = cl.t.split("|")
            val blk = text.block(lines, b.h - 2, cl.b - cl.a - 6, o.num("bfs").roundToInt(), o.str("bfont"), false)
            val x = ((cl.a + cl.b) / 2f - blk.width / 2f).roundToInt()
            val y = b.a + 1 + (b.h - 2 - blk.height) / 2
            k.drawBitmap(blk, x.toFloat(), y.toFloat(), null)
        }
        val info = "${cells.size} breakers, ${String.format("%.1f", cum)} mm, ${cols(o, w)} columns" +
            if (cols(o, w) > Label.MAXC) " - TOO LONG" else ""
        return Out(c, info)
    }
}
