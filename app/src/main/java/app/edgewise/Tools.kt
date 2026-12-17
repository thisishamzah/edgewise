package app.edgewise

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToLong

/** Offline answers: unit conversion, dates, world clock, colours. First is the answer, second explains it. */
object Tools {
    class Answer(val title: String, val detail: String, val color: Int? = null)

    fun answer(raw: String, now: Calendar = Calendar.getInstance()): Answer? {
        val s = raw.trim().lowercase()
        return color(s) ?: convert(s) ?: worldClock(s, now) ?: dates(s, now)
    }

    private fun color(s: String): Answer? {
        val m = Regex("#([0-9a-f]{6}|[0-9a-f]{3})").matchEntire(s) ?: return null
        val h = m.groupValues[1].let { if (it.length == 3) it.map { c -> "$c$c" }.joinToString("") else it }
        val v = h.toInt(16)
        return Answer("#${h.uppercase()}", "rgb(${v shr 16}, ${v shr 8 and 255}, ${v and 255})", v or (255 shl 24))
    }

    // ---- Units ---------------------------------------------------------------------------------

    private class Unit(val group: String, val factor: Double, val show: String)

    private val units: Map<String, Unit> = HashMap<String, Unit>().apply {
        fun u(group: String, factor: Double, show: String, names: String = "") =
            (names.split(' ').filter { it.isNotEmpty() } + show.lowercase()).forEach { put(it.replace('_', ' '), Unit(group, factor, show)) }
        u("length", .001, "mm", "millimeter millimeters millimetre millimetres"); u("length", .01, "cm", "centimeter centimeters centimetre centimetres")
        u("length", 1.0, "m", "meter meters metre metres"); u("length", 1000.0, "km", "kilometer kilometers kilometre kilometres")
        u("length", .0254, "in", "inch inches \""); u("length", .3048, "ft", "foot feet voet"); u("length", .9144, "yd", "yard yards")
        u("length", 1609.344, "mi", "mile miles mijl"); u("length", 1852.0, "nmi", "nautical_mile nautical_miles")
        u("mass", .001, "mg", "milligram milligrams"); u("mass", 1.0, "g", "gram grams gr"); u("mass", 1000.0, "kg", "kilo kilos kilogram kilograms")
        u("mass", 1e6, "t", "ton tonne tonnes"); u("mass", 28.349523125, "oz", "ounce ounces"); u("mass", 453.59237, "lb", "lbs pound pounds")
        u("mass", 6350.29318, "st", "stone stones")
        u("volume", .001, "ml", "milliliter milliliters"); u("volume", .01, "cl"); u("volume", .1, "dl"); u("volume", 1.0, "l", "liter liters litre litres")
        u("volume", 1000.0, "m³", "m3 cubic_meter cubic_meters"); u("volume", 3.785411784, "US gal", "gal gallon gallons"); u("volume", .473176473, "US pt", "pint pints")
        u("volume", .2365882365, "cup", "cups"); u("volume", .01478676478125, "tbsp", "tablespoon tablespoons"); u("volume", .00492892159375, "tsp", "teaspoon teaspoons")
        u("volume", .0295735295625, "fl oz", "floz")
        u("area", 1.0, "m²", "m2 sqm square_meter square_meters"); u("area", 1e6, "km²", "km2"); u("area", 1e4, "ha", "hectare hectares")
        u("area", .09290304, "ft²", "ft2 sqft square_feet"); u("area", 4046.8564224, "acre", "acres")
        u("speed", 1 / 3.6, "km/h", "kmh kph"); u("speed", 1.0, "m/s", "mps"); u("speed", .44704, "mph"); u("speed", 1852 / 3600.0, "kn", "knot knots")
        u("data", 1.0, "B", "byte bytes"); u("data", 1e3, "KB"); u("data", 1e6, "MB"); u("data", 1e9, "GB"); u("data", 1e12, "TB"); u("data", 1e15, "PB")
        u("data", 1024.0, "KiB"); u("data", 1048576.0, "MiB"); u("data", 1073741824.0, "GiB"); u("data", 1099511627776.0, "TiB")
        u("time", .001, "ms", "millisecond milliseconds"); u("time", 1.0, "s", "sec secs second seconds"); u("time", 60.0, "min", "mins minute minutes minuten")
        u("time", 3600.0, "h", "hr hrs hour hours uur"); u("time", 86400.0, "days", "day d dag dagen"); u("time", 604800.0, "weeks", "week weken")
        u("energy", 1.0, "J", "joule joules"); u("energy", 1e3, "kJ"); u("energy", 4184.0, "kcal", "calories"); u("energy", 3.6e6, "kWh")
        u("pressure", 1.0, "Pa", "pascal"); u("pressure", 100.0, "hPa", "mbar"); u("pressure", 1e5, "bar"); u("pressure", 6894.757293168, "psi"); u("pressure", 101325.0, "atm")
        u("power", 1.0, "W", "watt watts"); u("power", 1e3, "kW"); u("power", 735.49875, "hp", "pk")
        u("temp", 0.0, "°C", "c celsius"); u("temp", 1.0, "°F", "f fahrenheit"); u("temp", 2.0, "K", "kelvin")
    }

    private val conversion = Regex("(-?\\d[\\d.,]*)\\s*(\\D\\S*(?:\\s\\S+)?|\\D)\\s+(?:in|to|naar|as)\\s+(.+)")

    private fun convert(s: String): Answer? {
        val m = conversion.matchEntire(s) ?: return null
        val v = number(m.groupValues[1]) ?: return null
        val a = units[m.groupValues[2].trim()] ?: return null
        val b = units[m.groupValues[3].trim()] ?: return null
        if (a.group != b.group) return null
        val r = if (a.group == "temp") {
            val c = when (a.factor) { 0.0 -> v; 1.0 -> (v - 32) / 1.8; else -> v - 273.15 }
            when (b.factor) { 0.0 -> c; 1.0 -> c * 1.8 + 32; else -> c + 273.15 }
        } else v * a.factor / b.factor
        return Answer("${show(r)} ${b.show}", "${show(v)} ${a.show}, tap to copy")
    }

    private fun number(t: String): Double? {
        val last = maxOf(t.lastIndexOf(','), t.lastIndexOf('.'))
        val both = t.contains(',') && t.contains('.')
        return (if (both) t.filterIndexed { i, c -> c.isDigit() || c == '-' || i == last }.replace(',', '.') else t.replace(',', '.')).toDoubleOrNull()
    }

    private fun show(v: Double): String = java.math.BigDecimal(v).round(java.math.MathContext(7))
        .let { if (abs(v) >= 1e7) it.setScale(0, java.math.RoundingMode.HALF_UP) else it }.stripTrailingZeros().let { if (it.signum() == 0) "0" else it.toPlainString() }

    // ---- World clock ---------------------------------------------------------------------------

    private val places = mapOf(
        "pakistan" to "Asia/Karachi", "lahore" to "Asia/Karachi", "islamabad" to "Asia/Karachi", "india" to "Asia/Kolkata", "mumbai" to "Asia/Kolkata",
        "delhi" to "Asia/Kolkata", "new delhi" to "Asia/Kolkata", "bangalore" to "Asia/Kolkata", "netherlands" to "Europe/Amsterdam", "uk" to "Europe/London",
        "beijing" to "Asia/Shanghai", "china" to "Asia/Shanghai", "japan" to "Asia/Tokyo", "uae" to "Asia/Dubai", "abu dhabi" to "Asia/Dubai",
        "mecca" to "Asia/Riyadh", "jeddah" to "Asia/Riyadh", "san francisco" to "America/Los_Angeles", "california" to "America/Los_Angeles",
        "seattle" to "America/Los_Angeles", "boston" to "America/New_York", "miami" to "America/New_York", "washington" to "America/New_York",
        "texas" to "America/Chicago", "dallas" to "America/Chicago", "houston" to "America/Chicago", "utc" to "UTC", "gmt" to "UTC"
    )
    private val zones: Map<String, String> by lazy {
        TimeZone.getAvailableIDs().filter { it.contains('/') && !it.startsWith("Etc") && !it.startsWith("SystemV") }
            .associateBy { it.substringAfterLast('/').replace('_', ' ').lowercase() } + places
    }

    private fun worldClock(s: String, now: Calendar): Answer? {
        val place = (Regex("(?:time|tijd) (?:in )?(.+)").matchEntire(s) ?: Regex("(.+) time").matchEntire(s))?.groupValues?.get(1)?.trim() ?: return null
        val tz = TimeZone.getTimeZone(zones[place] ?: return null)
        val f = SimpleDateFormat("HH:mm", Locale.ENGLISH).apply { timeZone = tz }
        val d = SimpleDateFormat("EEEE", Locale.ENGLISH).apply { timeZone = tz }
        val diff = (tz.getOffset(now.timeInMillis) - now.timeZone.getOffset(now.timeInMillis)) / 60000
        val h = "${abs(diff) / 60}" + if (diff % 60 != 0) ":%02d".format(abs(diff) % 60) else ""
        val rel = if (diff == 0) "same time as you" else "$h h " + if (diff > 0) "ahead of you" else "behind you"
        return Answer(f.format(now.time), "${d.format(now.time)} in ${place.split(' ').joinToString(" ") { if (it in setOf("uk", "uae", "utc", "gmt")) it.uppercase() else it.replaceFirstChar { c -> c.uppercase() } }}, $rel")
    }

    // ---- Dates ---------------------------------------------------------------------------------

    private val months = listOf("jan", "feb", "mar mrt maa", "apr", "may mei", "jun", "jul", "aug", "sep", "oct okt", "nov", "dec")
    private fun month(w: String) = months.indexOfFirst { m -> m.split(' ').any { w.startsWith(it) } }

    private fun parseDate(t: String, now: Calendar): Calendar? {
        val s = t.trim().replace(",", "")
        fun day(offset: Int) = midnight(now).apply { add(Calendar.DATE, offset) }
        when (s) { "today", "now", "vandaag" -> return day(0); "tomorrow", "morgen" -> return day(1); "yesterday", "gisteren" -> return day(-1) }
        fun make(y: Int, m: Int, d: Int): Calendar? = try {
            GregorianCalendar(now.timeZone).apply { isLenient = false; clear(); set(y, m, d); timeInMillis; isLenient = true }
        } catch (e: IllegalArgumentException) { null }
        val y = now.get(Calendar.YEAR)
        Regex("(\\d{4})-(\\d{1,2})-(\\d{1,2})").matchEntire(s)?.let { val (a, b, c) = it.destructured; return make(a.toInt(), b.toInt() - 1, c.toInt()) }
        Regex("(\\d{1,2})[-/.](\\d{1,2})(?:[-/.](\\d{4}))?").matchEntire(s)?.let { val (a, b, c) = it.destructured; return make(c.ifEmpty { "$y" }.toInt(), b.toInt() - 1, a.toInt()) }
        val m = Regex("(\\d{1,2})(?:st|nd|rd|th|e)? ([a-z]{3,})(?: (\\d{4}))?").matchEntire(s)
        if (m != null && month(m.groupValues[2]) >= 0) return make(m.groupValues[3].ifEmpty { "$y" }.toInt(), month(m.groupValues[2]), m.groupValues[1].toInt())
        val n = Regex("([a-z]{3,}) (\\d{1,2})(?:st|nd|rd|th)?(?: (\\d{4}))?").matchEntire(s)
        if (n != null && month(n.groupValues[1]) >= 0) return make(n.groupValues[3].ifEmpty { "$y" }.toInt(), month(n.groupValues[1]), n.groupValues[2].toInt())
        return null
    }

    private fun midnight(c: Calendar) = GregorianCalendar(c.timeZone).apply { clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DATE)) }
    private fun days(a: Calendar, b: Calendar) = ((b.timeInMillis - a.timeInMillis) / 86_400_000.0).roundToLong() // rounding absorbs clock changes
    private fun full(c: Calendar) = SimpleDateFormat("EEEE d MMMM yyyy", Locale.ENGLISH).apply { timeZone = c.timeZone }.format(c.time)
    private fun count(n: Long) = if (abs(n) == 1L) "${abs(n)} day" else "${abs(n)} days"

    private fun dates(s: String, now: Calendar): Answer? {
        val today = midnight(now)
        if (Regex("week( ?(number|nr|no|nummer))?").matches(s) && s != "week") {
            val c = now.clone() as Calendar
            c.firstDayOfWeek = Calendar.MONDAY
            c.minimalDaysInFirstWeek = 4
            return Answer("Week ${c.get(Calendar.WEEK_OF_YEAR)}", full(today))
        }
        Regex("(?:days |how long )?(until|till|to|since|tot|sinds) (.+)").matchEntire(s)?.let { m ->
            val hasYear = Regex("\\d{4}").containsMatchIn(m.groupValues[2])
            val d = parseDate(m.groupValues[2], now) ?: return null
            val back = m.groupValues[1].startsWith("sin")
            if (!hasYear && !back && d < today) d.add(Calendar.YEAR, 1)
            if (!hasYear && back && d > today) d.add(Calendar.YEAR, -1)
            return Answer(count(days(today, d)), (if (back) "since " else "until ") + full(d))
        }
        Regex("(?:between )?(.+?) (?:to|and|until|tot|en) (.+)").matchEntire(s)?.let { m ->
            val a = parseDate(m.groupValues[1], now)
            val b = parseDate(m.groupValues[2], now)
            if (a != null && b != null) return Answer(count(days(a, b)), "${full(a)} to ${full(b)}")
        }
        Regex("(?:in )?(\\d{1,5}) (day|week|month|year)s?(?: (from|after|before|ago)(?: (.+))?)?").matchEntire(s)?.let { m ->
            val word = m.groupValues[3]
            if (word.isEmpty() && !s.startsWith("in ")) return null
            if (word == "ago" && m.groupValues[4].isNotEmpty() || word == "before" && m.groupValues[4].isEmpty()) return null
            val d = if (m.groupValues[4].isEmpty()) midnight(now) else parseDate(m.groupValues[4], now) ?: return null
            val n = m.groupValues[1].toInt() * if (word == "ago" || word == "before") -1 else 1
            d.add(when (m.groupValues[2]) { "day" -> Calendar.DATE; "week" -> Calendar.WEEK_OF_YEAR; "month" -> Calendar.MONTH; else -> Calendar.YEAR }, n)
            return Answer(full(d), relative(days(today, d)))
        }
        if (Regex("\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}[-/.]\\d{1,2}[-/.]\\d{4}").matches(s)) {
            val d = parseDate(s, now) ?: return null
            return Answer(full(d), relative(days(today, d)))
        }
        return null
    }

    private fun relative(n: Long) = if (n == 0L) "today" else if (n > 0) "${count(n)} from now" else "${count(n)} ago"

    fun day(at: Long): String = moment(at, false).substringBeforeLast(' ')

    /** "Today 14:00", "Tomorrow", "Fri 25 Dec 09:30". */
    fun moment(at: Long, allDay: Boolean, now: Calendar = Calendar.getInstance()): String {
        val c = now.clone() as Calendar
        if (allDay) { // stored as midnight UTC
            val u = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = at }
            c.clear(); c.set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DATE))
        } else c.timeInMillis = at
        val day = when (days(midnight(now), midnight(c))) {
            0L -> "Today"; 1L -> "Tomorrow"; -1L -> "Yesterday"
            else -> SimpleDateFormat("EEE d MMM", Locale.ENGLISH).apply { timeZone = c.timeZone }.format(c.time)
        }
        return if (allDay) day else day + " " + SimpleDateFormat("HH:mm", Locale.ENGLISH).apply { timeZone = c.timeZone }.format(Date(at))
    }
}

/** One occurrence of a calendar event. [begin] and [end] are in the phone's own time, also for all-day events; [raw] is how the calendar stores the start. */
class Happening(val id: Long, val title: String, val begin: Long, val end: Long, val allDay: Boolean, val place: String, val raw: Long, val rawEnd: Long = end)

/** Decides which events search finds and which ones the panel lists. */
object Agenda {
    const val FUTURE = -1
    const val ALL = -2

    /** All-day events are stored as midnight UTC; this is midnight on the same date here. */
    fun local(utc: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        val u = GregorianCalendar(TimeZone.getTimeZone("UTC")).apply { timeInMillis = utc }
        return GregorianCalendar(zone).apply { clear(); set(u.get(Calendar.YEAR), u.get(Calendar.MONTH), u.get(Calendar.DATE)) }.timeInMillis
    }

    /** Midnight this many days from today. */
    fun midnight(now: Calendar, days: Int): Long =
        GregorianCalendar(now.timeZone).apply { clear(); set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DATE)); add(Calendar.DATE, days) }.timeInMillis

    /** Where the panel stops listing. */
    fun panelEnd(now: Long, hours: Int) = if (hours < 0) Long.MAX_VALUE else now + hours * 3_600_000L

    /** Nearest first, with whether search should find it. A repeating event counts once in search, but the panel gets each time it happens. */
    fun arrange(all: List<Happening>, now: Calendar, days: Int, hours: Int): List<Pair<Happening, Boolean>> {
        val today = midnight(now, 0)
        val t = now.timeInMillis
        val last = if (days < 0) Long.MAX_VALUE else midnight(now, days + 1)
        val stop = panelEnd(t, hours)
        val (coming, past) = all.partition { it.end > today || it.begin >= today }
        val seen = HashSet<Long>()
        val out = ArrayList<Pair<Happening, Boolean>>()
        var listed = 0
        for (h in coming.sortedBy { it.begin } + past.sortedByDescending { it.begin }) {
            val inSearch = (days == ALL || (h.end > today || h.begin >= today) && h.begin < last) && seen.add(h.id)
            val onPanel = h.end > t && h.begin < stop && listed < 100
            if (onPanel) listed++
            if (inSearch || onPanel) out += h to inSearch
        }
        return out
    }
}

/** Reads the bookmarks file that desktop browsers export. */
object Bookmarks {
    private val link = Regex("<a\\s[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private fun plain(s: String) = s.replace(Regex("<[^>]+>"), "").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&").trim()
    fun parse(html: String): List<Pair<String, String>> = link.findAll(html).map { plain(it.groupValues[2]) to plain(it.groupValues[1]) }
        .filter { it.second.startsWith("http") }.map { (n, u) -> n.ifEmpty { u } to u }.distinctBy { it.second }.take(5000).toList()
}
