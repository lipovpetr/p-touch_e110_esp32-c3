package mod.ptouch.esp32.render

import java.util.Calendar

/** Date / time text, same format codes as the web UI. */
object Stamp {
    private val MON = arrayOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private fun p2(n: Int) = n.toString().padStart(2, '0')

    fun date(c: Calendar, f: String?): String =
        Regex("YYYY|YY|MMM|MM|DD").replace(f?.ifEmpty { null } ?: "DD/MM/YYYY") {
            when (it.value) {
                "YYYY" -> c.get(Calendar.YEAR).toString()
                "YY" -> p2(c.get(Calendar.YEAR) % 100)
                "MMM" -> MON[c.get(Calendar.MONTH)]
                "MM" -> p2(c.get(Calendar.MONTH) + 1)
                else -> p2(c.get(Calendar.DAY_OF_MONTH))
            }
        }

    fun time(c: Calendar, f: String?): String {
        val h = c.get(Calendar.HOUR_OF_DAY)
        return Regex("HH|hh|MM|SS|A").replace(f?.ifEmpty { null } ?: "HH:MM:SS") {
            when (it.value) {
                "HH" -> p2(h)
                "hh" -> p2(if (h % 12 == 0) 12 else h % 12)
                "MM" -> p2(c.get(Calendar.MINUTE))
                "SS" -> p2(c.get(Calendar.SECOND))
                else -> if (h < 12) "AM" else "PM"
            }
        }
    }
}
