package app.edgewise

import java.util.Calendar
import java.util.GregorianCalendar

/** Something typed that should be done rather than found. [sure] is false when it may just be a search. */
sealed class Command {
    abstract val sure: Boolean

    data class Timer(val seconds: Int, val label: String) : Command() { override val sure = true }
    data class Alarm(val hour: Int, val minute: Int, val label: String, val days: List<Int> = emptyList()) : Command() { override val sure = true }
    data class Remind(val text: String, val at: Long?, val repeat: String = "", override val sure: Boolean = true) : Command()
    data class Event(val text: String, val at: Long, val minutes: Int, val allDay: Boolean, val repeat: String = "", override val sure: Boolean = true) : Command()
    data class Note(val text: String) : Command() { override val sure = true }
    data class Person(val verb: String, val name: String, val message: String) : Command() { override val sure = true }
    data class Navigate(val place: String) : Command() { override val sure = true }
    /** [by] is "transit", "bicycling" or "walking". An empty [from] is where you are. [at] is a time that was typed, which Maps can't take over. */
    data class Travel(val from: String, val to: String, val by: String, val at: Long? = null, override val sure: Boolean = true) : Command()
    data class Play(val query: String, val on: String) : Command() { override val sure get() = on.isNotEmpty() }
}

/**
 * Finds a date, time, repeat and length anywhere in a sentence and returns the words that are left.
 * English plus common Dutch. Days come first (25/12 is 25 December) and bare hours mean the next sensible one.
 */
object Moments {
    class Found(val text: String, val at: Calendar?, val hasTime: Boolean, val hasDate: Boolean, val repeat: String, val minutes: Int?, val days: List<Int>)

    private val small = listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve")
    private val numbers: Map<String, Double> = HashMap<String, Double>().apply {
        small.forEachIndexed { i, w -> put(w, i.toDouble()) }
        listOf("nul", "een", "twee", "drie", "vier", "vijf", "zes", "zeven", "acht", "negen", "tien", "elf", "twaalf").forEachIndexed { i, w -> put(w, i.toDouble()) }
        putAll(mapOf("a" to 1.0, "an" to 1.0, "fifteen" to 15.0, "twenty" to 20.0, "thirty" to 30.0, "forty" to 40.0, "forty five" to 45.0, "forty-five" to 45.0,
            "fifty" to 50.0, "sixty" to 60.0, "ninety" to 90.0, "half an" to .5, "half a" to .5, "half" to .5, "een half" to .5, "a couple of" to 2.0, "a few" to 3.0,
            "vijftien" to 15.0, "twintig" to 20.0, "dertig" to 30.0, "veertig" to 40.0, "vijftig" to 50.0, "anderhalf" to 1.5, "one and a half" to 1.5))
    }
    private val numberWords = numbers.keys.sortedByDescending { it.length }.joinToString("|") { Regex.escape(it) }
    private const val UNIT = "hours?|hrs?|uren|uur|u|h|minutes?|minuten|minuut|mins?|m|seconds?|seconden|secs?|s|days?|dagen|dag|d|weeks?|weken|wk|months?|maanden|maand"
    private val piece = "(?:(?<!\\d)(\\d{1,4}(?:[.,]\\d{1,3})?)\\s*|\\b($numberWords)\\s+)($UNIT)(?![\\p{L}\\d])"
    private val span = Regex(piece)
    private val spans = "(?:${piece.replace("(\\d{1,4}(?:[.,]\\d{1,3})?)", "\\d{1,4}(?:[.,]\\d{1,3})?").replace("($numberWords)", "(?:$numberWords)").replace("($UNIT)", "(?:$UNIT)")}(?:\\s*(?:,|and|en|\\+)?\\s*)?)+"

    private val dayNames = mapOf(
        Calendar.MONDAY to listOf("monday", "maandag", "mon"), Calendar.TUESDAY to listOf("tuesday", "dinsdag", "tues", "tue"), Calendar.WEDNESDAY to listOf("wednesday", "woensdag", "wed"),
        Calendar.THURSDAY to listOf("thursday", "donderdag", "thurs", "thur", "thu"), Calendar.FRIDAY to listOf("friday", "vrijdag", "fri"),
        Calendar.SATURDAY to listOf("saturday", "zaterdag", "sat"), Calendar.SUNDAY to listOf("sunday", "zondag", "sun"))
    private val fullDay = dayNames.values.flatMap { it.take(2) }.joinToString("|")
    private val shortDay = dayNames.values.flatMap { it.drop(2) }.joinToString("|")
    private fun dayOf(w: String) = dayNames.entries.first { w in it.value }.key
    private val codes = mapOf(Calendar.MONDAY to "MO", Calendar.TUESDAY to "TU", Calendar.WEDNESDAY to "WE", Calendar.THURSDAY to "TH", Calendar.FRIDAY to "FR", Calendar.SATURDAY to "SA", Calendar.SUNDAY to "SU")

    private val months = listOf("january|januari|jan", "february|februari|feb", "march|maart|mrt|mar", "april|apr", "may|mei", "june|juni|jun", "july|juli|jul",
        "august|augustus|aug", "september|sept|sep", "october|oktober|oct|okt", "november|nov", "december|dec")
    private val monthAny = months.joinToString("|")
    private fun monthOf(w: String) = months.indexOfFirst { w in it.split('|') }

    /** Total length in milliseconds; months count as 30 days. */
    fun length(s: String): Double = span.findAll(s.lowercase()).sumOf { m ->
        val n = if (m.groupValues[1].isNotEmpty()) m.groupValues[1].replace(',', '.').toDouble() else numbers[m.groupValues[2]] ?: 0.0
        val u = m.groupValues[3]
        n * 1000 * when {
            u.startsWith("mo") || u.startsWith("maa") -> 2592000
            u.startsWith("w") -> 604800
            u.startsWith("d") -> 86400
            u.startsWith("h") || u.startsWith("u") -> 3600
            u.startsWith("m") -> 60
            else -> 1
        }
    }

    /** Compiling these on every keystroke would be slow, so each is kept after first use. */
    private val compiled = HashMap<String, Regex>()
    private fun rx(p: String): Regex = compiled.getOrPut(p) { Regex(p) }

    private class Work(var text: String) {
        /** Letter by letter, because lowercasing a whole string can change its length (Turkish İ) and shift positions. */
        val low get() = String(CharArray(text.length) { text[it].lowercaseChar() })
        /** Blanks the match but keeps positions, so the original capitals survive. */
        fun take(r: Regex): MatchResult? = r.find(low)?.also { blank(it.range) }
        private val taken = ArrayList<IntRange>()
        fun follows(start: Int) = taken.any { it.last < start && text.substring(it.last + 1, start).isBlank() }
        fun blank(r: IntRange) { taken += r; text = text.replaceRange(r, " ".repeat(r.last - r.first + 1)) }
    }

    private const val B = "(?<![\\p{L}\\d])"
    private const val E = "(?![\\p{L}\\d])"
    private const val AMPM = "(a\\.?m\\.?|p\\.?m\\.?)"

    private fun hour(w: String): Int? = w.toIntOrNull() ?: numbers[w]?.toInt()

    fun find(body: String, now: Calendar, loose: Boolean = false): Found {
        val w = Work(body.replace('’', '\''))
        var repeat = ""
        var days = emptyList<Int>()
        var date: Calendar? = null
        var time: IntArray? = null // hour, minute, 1 if the half of the day is certain
        var part = ""              // morning, afternoon, evening, night
        var minutes: Int? = null
        fun day(n: Int) = midnight(now).apply { add(Calendar.DATE, n) }

        // Repeats
        w.take(rx("$B(?:every|each|elke|iedere)\\s+(weekday|workday|werkdag)s?$E"))?.let { repeat = "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR"; days = listOf(2, 3, 4, 5, 6) }
        if (repeat.isEmpty()) w.take(rx("$B(?:every|each|elke|iedere)\\s+((?:$fullDay|$shortDay)(?:\\s*(?:,|and|en|&)\\s*(?:$fullDay|$shortDay))*)$E"))?.let { m ->
            days = rx("$fullDay|$shortDay").findAll(m.groupValues[1]).map { dayOf(it.value) }.toList().distinct()
            repeat = "FREQ=WEEKLY;BYDAY=" + days.joinToString(",") { codes.getValue(it) }
        }
        if (repeat.isEmpty()) w.take(rx("$B(?:every|each|elke|iedere)\\s+(morning|afternoon|evening|night|ochtend|middag|avond)$E"))?.let { repeat = "FREQ=DAILY"; days = (1..7).toList(); part = partOf(it.groupValues[1]) }
        if (repeat.isEmpty()) w.take(rx("$B(?:(?:every|each|elke|iedere)\\s+(day|week|month|year|dag|maand|jaar)|(daily|weekly|monthly|yearly|dagelijks|wekelijks|maandelijks|jaarlijks))$E"))?.let {
            val u = it.groupValues[1] + it.groupValues[2]
            repeat = "FREQ=" + when { u.startsWith("da") -> "DAILY"; u.startsWith("we") -> "WEEKLY"; u.startsWith("m") -> "MONTHLY"; else -> "YEARLY" }
            if (repeat == "FREQ=DAILY") days = (1..7).toList()
        }

        // "in 2 hours", "2 hours from now"
        val rel = w.take(rx("$B(?:in|over|after|binnen)\\s+($spans)")) ?: w.take(rx("$B($spans)\\s*(?:from now|later|vanaf nu)$E"))
        if (rel != null) {
            val ms = length(rel.groupValues[1])
            val monthsOnly = rx("^\\s*(\\d+|$numberWords)\\s*(months?|maand(en)?)\\s*$").find(rel.groupValues[1])
            val unitIsDay = !rx("\\d\\s*[hmsu]|hour|hr|min|sec|uur|uren").containsMatchIn(rel.groupValues[1]) || monthsOnly != null
            val at = now.clone() as Calendar
            if (monthsOnly != null) at.add(Calendar.MONTH, (monthsOnly.groupValues[1].toIntOrNull() ?: numbers[monthsOnly.groupValues[1]]!!.toInt())) else at.timeInMillis += ms.toLong()
            if (!unitIsDay) return Found(tidy(w.text), at, true, true, repeat, null, days)
            date = midnight(at)
        }

        // Dates
        if (date == null) w.take(rx("$B(day after tomorrow|overmorgen)$E"))?.let { date = day(2) }
        if (date == null) w.take(rx("$B(tonight|vanavond|this evening|this afternoon|vanmiddag|this morning|vanochtend|vanmorgen)$E"))?.let { date = day(0); part = partOf(it.value) }
        if (date == null) w.take(rx("$B(?:on )?(today|tomorrow|tomorow|tommorow|tommorrow|tmrw|tmr|vandaag|morgen)$E"))?.let { date = day(if (it.groupValues[1] in listOf("today", "vandaag")) 0 else 1) }
        if (date == null) w.take(rx("$B(?:on |op )?(\\d{4})-(\\d{1,2})-(\\d{1,2})$E"))?.let { m -> date = make(now, m.groupValues[3].toInt(), m.groupValues[2].toInt() - 1, m.groupValues[1].toInt()) }
        if (date == null) w.take(rx("$B(?:on |op )?(\\d{1,2})[/-](\\d{1,2})(?:[/-](\\d{4}|\\d{2}))?(?![\\p{L}\\d/:-])(?!\\s*$AMPM)"))?.let { m ->
            val d = make(now, m.groupValues[1].toInt(), m.groupValues[2].toInt() - 1, year(m.groupValues[3]))
            if (d != null) date = d else w.text = body // "1-13" isn't a date: put it back
        }
        if (date == null) w.take(rx("$B(?:on |op )?(?:the )?(\\d{1,2})(?:st|nd|rd|th|e)?(?: of)? ($monthAny)(?:,? (\\d{4}))?$E"))?.let { m -> date = make(now, m.groupValues[1].toInt(), monthOf(m.groupValues[2]), year(m.groupValues[3])) }
        if (date == null) w.take(rx("$B(?:on |op )?($monthAny) (\\d{1,2})(?:st|nd|rd|th)?(?:,? (\\d{4}))?(?![\\d:])$E"))?.let { m -> date = make(now, m.groupValues[2].toInt(), monthOf(m.groupValues[1]), year(m.groupValues[3])) }
        if (date == null) w.take(rx("$B(?:on |op )?(?:the )(\\d{1,2})(?:st|nd|rd|th)$E"))?.let { m ->
            val d = make(now, m.groupValues[1].toInt(), now.get(Calendar.MONTH), now.get(Calendar.YEAR)); if (d != null && d < day(0)) d.add(Calendar.MONTH, 1); date = d }
        if (date == null) w.take(rx("$B(next week|volgende week|next month|volgende maand|this weekend|dit weekend|next weekend)$E"))?.let {
            date = when { it.value.endsWith("week") -> day(7); it.value.contains("weekend") -> weekday(now, Calendar.SATURDAY, it.value.startsWith("next")); else -> day(0).apply { add(Calendar.MONTH, 1) } } }
        if (date == null) (w.take(rx("$B(?:(?:on|op|this|coming|aanstaande|komende)\\s+)?(next |volgende )?($fullDay)$E"))
            ?: w.take(rx("$B(?:on |this )(next )?($shortDay)$E")) ?: w.take(rx("$B(next )?($shortDay)(?=\\s*$|\\s+(?:at|om|@|\\d))")))?.let { m ->
            date = weekday(now, dayOf(m.groupValues[2]), m.groupValues[1].isNotEmpty()) }

        // Part of the day
        if (part.isEmpty()) w.take(rx("$B(?:in the |at |'s )?(morning|afternoon|evening|night|ochtends?|middags|avonds?|nachts?)$E"))?.let { part = partOf(it.groupValues[1]) }

        // Ranges: "13:00-14:00", "from 1 to 2pm"
        val rawHour = "(\\d{1,2})(?:[.:](\\d{2}))?\\s*$AMPM?"
        val range = w.take(rx("$B(?:from |van |at |om )?$rawHour\\s*(?:-|–|to|until|till|tot)\\s*$rawHour(?![\\d\\p{L}:])")) // both ends must be valid hours
        if (range != null) {
            val g = range.groupValues
            val end = clock(g[4], g[5], g[6])
            val start = clock(g[1], g[2], g[3].ifEmpty { if (g[6].startsWith("p") && g[1].toInt() <= g[4].toInt() && g[4] != "12") g[6] else "" })
            if (start != null && end != null) {
                var len = (end[0] * 60 + end[1]) - (start[0] * 60 + start[1])
                if (len <= 0 && g[6].isEmpty() && end[0] < 12) len += 720
                if (len <= 0) len += if (len + 720 > 0 && g[6].isEmpty()) 720 else 1440
                time = start; minutes = len
            } else w.text = body
        }

        // Single times, most explicit first
        val at = "(?:at |@ ?|om |by |around |rond |before |voor )"
        if (time == null) w.take(rx("$B$at?(\\d{1,2})[.:](\\d{2})\\s*$AMPM(?![\\p{L}\\d])"))?.let { time = clock(it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
        if (time == null) w.take(rx("$B$at?(\\d{1,2})\\s*$AMPM(?![\\p{L}\\d])"))?.let { time = clock(it.groupValues[1], "", it.groupValues[2]) }
        if (time == null) w.take(rx("$B$at?(\\d{1,2}):(\\d{2})(?:\\s*(?:uur|h))?$E"))?.let { time = clock(it.groupValues[1], it.groupValues[2], "")?.also { t -> t[2] = 1 } }
        if (time == null) w.take(rx("$B${at}(\\d{1,2})[.](\\d{2})(?:\\s*uur)?$E"))?.let { time = clock(it.groupValues[1], it.groupValues[2], "")?.also { t -> t[2] = 1 } }
        if (time == null) w.take(rx("$B$at?(noon|midday|midnight|middernacht)$E"))?.let { time = if (it.groupValues[1].startsWith("midn") || it.groupValues[1].startsWith("midde")) intArrayOf(0, 0, 1) else intArrayOf(12, 0, 1) }
        val word = "(\\d{1,2}|${small.drop(1).joinToString("|")}|${listOf("een", "twee", "drie", "vier", "vijf", "zes", "zeven", "acht", "negen", "tien", "elf", "twaalf").joinToString("|")})"
        if (time == null) w.take(rx("$B$at?(half|quarter|kwart|ten|five|twenty|\\d{1,2})\\s+(past|to|over|voor)\\s+$word$E"))?.let { m ->
            val h = hour(m.groupValues[3]); val n = when (m.groupValues[1]) { "half" -> 30; "quarter", "kwart" -> 15; else -> hour(m.groupValues[1]) ?: 0 }
            if (h != null && h in 1..12) { val t = (h * 60 + if (m.groupValues[2] in listOf("past", "over")) n else -n) % 1440; time = intArrayOf(t / 60, t % 60, 0) } }
        if (time == null) w.take(rx("${B}om half\\s+$word$E"))?.let { m -> hour(m.groupValues[1])?.let { time = intArrayOf((it + 11) % 12, 30, 0) } } // Dutch "half acht" is 7:30
        if (time == null) w.take(rx("$B$at?$word\\s*(?:o'?clock|uur)$E"))?.let { m -> time = clock("${hour(m.groupValues[1])}", "", "") }
        if (time == null) w.take(rx("$B(?:at |@ ?|om )$word(?![\\p{L}\\d:./-])(?!\\s*(?:$UNIT)(?![\\p{L}]))"))?.let { m -> time = clock("${hour(m.groupValues[1])}", "", "") }
        // "tomorrow 9" or "alarm 7": a bare number, only where it can't be anything else
        val lone = rx(if (loose) "(?<!\\S)(\\d{1,2})(?:[.](\\d{2}))?(?!\\S)" else "(?<!\\S)(\\d{1,2})()(?=\\s*$)")
        if (time == null && (loose || lone.find(w.low)?.let { w.follows(it.range.first) } == true)) w.take(lone)?.let { m ->
            time = clock(m.groupValues[1], m.groupValues[2], "")?.also { t -> if (m.groupValues[2].isNotEmpty()) t[2] = 1 } }

        if (minutes == null && time != null) w.take(rx("$B(?:for|voor)\\s+($spans)"))?.let { minutes = (length(it.groupValues[1]) / 60000).toInt() }

        val hasTime = time != null || part.isNotEmpty()
        var t = time
        if (t != null && t[2] == 0 && t[0] in 1..12) {
            val h = t[0]
            if (part == "evening" || part == "afternoon" || part == "night" && h in 6..11) t = intArrayOf(if (h == 12) (if (part == "afternoon") 12 else 0) else h + 12, t[1], 1)
            else if (part == "morning" || part == "night") t = intArrayOf(h % 12, t[1], 1)
        }
        if (t == null && part.isNotEmpty()) t = when (part) { "morning" -> intArrayOf(9, 0, 1); "afternoon" -> intArrayOf(14, 0, 1); "evening" -> intArrayOf(20, 0, 1); else -> intArrayOf(22, 0, 1) }

        val result: Calendar? = when {
            t != null -> {
                fun on(d: Calendar, h: Int) = (d.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, t[1]) }
                val open = t[2] == 0 && t[0] in 1..11 // could be morning or evening
                val named = date
                if (named != null) {
                    val c = on(named, t[0])
                    if (open && !loose && (t[0] <= 5 || c <= now)) on(named, t[0] + 12) else c
                } else if (days.isNotEmpty()) (0..7).map { day(it) }.filter { it.get(Calendar.DAY_OF_WEEK) in days }
                    .map { if (open && !loose && t[0] <= 5) on(it, t[0] + 12) else on(it, t[0]) }.first { it > now }
                else {
                    val c = on(day(0), t[0])
                    if (c > now && !(open && !loose && t[0] <= 5)) c
                    else if (open && !loose && on(day(0), t[0] + 12) > now) on(day(0), t[0] + 12)
                    else on(day(1), if (open && !loose && t[0] <= 5) t[0] + 12 else t[0])
                }
            }
            date != null -> date
            days.isNotEmpty() -> (0..7).map { day(it) }.first { it.get(Calendar.DAY_OF_WEEK) in days && (it.clone() as Calendar).apply { set(Calendar.HOUR_OF_DAY, 9) } > now }
            repeat.isNotEmpty() -> day(1)
            else -> null
        }
        return Found(tidy(w.text), result, hasTime, date != null, repeat, minutes, days)
    }

    private fun partOf(w: String) = when {
        w.contains("morning") || w.contains("ochtend") || w.contains("morgen") -> "morning"
        w.contains("afternoon") || w.contains("middag") -> "afternoon"
        w.contains("evening") || w.contains("avond") || w == "tonight" -> "evening"
        else -> "night"
    }

    private fun clock(hs: String, ms: String, half: String): IntArray? {
        var h = hs.toIntOrNull() ?: return null
        val m = ms.ifEmpty { "0" }.toInt()
        if (half.isNotEmpty() && h !in 1..12) return null
        if (half.startsWith("p") && h < 12) h += 12
        if (half.startsWith("a") && h == 12) h = 0
        return if (h in 0..23 && m in 0..59) intArrayOf(h, m, if (half.isNotEmpty()) 1 else 0) else null
    }

    private fun midnight(c: Calendar): Calendar = GregorianCalendar(c.timeZone).apply { clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DATE)) }
    private fun year(s: String) = if (s.isEmpty()) null else s.toInt().let { if (it < 100) 2000 + it else it }

    /** Without a year, the next time that day comes round. */
    private fun make(now: Calendar, d: Int, m: Int, y: Int?): Calendar? = try {
        fun build(yr: Int) = GregorianCalendar(now.timeZone).apply { isLenient = false; clear(); set(yr, m, d); timeInMillis; isLenient = true }
        val c = build(y ?: now.get(Calendar.YEAR))
        if (y == null && c < midnight(now)) build(now.get(Calendar.YEAR) + 1) else c
    } catch (e: IllegalArgumentException) { null }

    /** "friday" is the coming Friday; "next friday" is the one in the following calendar week. */
    private fun weekday(now: Calendar, d: Int, next: Boolean): Calendar {
        val c = midnight(now)
        if (next) { c.add(Calendar.DATE, 7 - (c.get(Calendar.DAY_OF_WEEK) + 5) % 7); c.add(Calendar.DATE, (d + 5) % 7) }
        else do c.add(Calendar.DATE, 1) while (c.get(Calendar.DAY_OF_WEEK) != d)
        return c
    }

    private val edgeWords = Regex("(?i)^(?:to|that|about|for|on|at|in|of|by|om te|om|te|dat|aan|op|and|en)(?:\\s*[,:]\\s*|\\s+)|\\s+(?:to|on|at|in|by|from|for|of|the|om|op|aan|van|and|en)$")
    fun tidy(s: String): String {
        var t = s.replace(Regex("\\s+"), " ").replace(Regex("\\s+([,.;:!?])"), "$1").trim().trim(',', ':', '-', ';').trim()
        while (true) { val n = t.replace(edgeWords, "").trim().trim(',', ':', '-', ';').trim(); if (n == t) return t; t = n }
    }
}

/** Decides what a sentence is asking for. */
object Phrases {
    private fun rx(s: String) = Regex("(?i)$s", RegexOption.DOT_MATCHES_ALL)
    private const val MAKE = "(?:(?:please\\s+)?(?:set|add|create|make|new|take|write|save|start|put|schedule|zet|maak|voeg toe)(?:\\s+(?:up|in))?\\s+)"
    private const val ART = "(?:(?:a|an|the|my|me a|new|een|quick)\\s+)*"

    private val note = rx("^$MAKE?$ART(?:note|memo|notitie)(?:\\s+to self)?(?:\\s*[\\-:]\\s*|\\s+(?:(?:that|saying|dat|to)\\s+)?)(\\S.*)$")
    private val jot = rx("^(?:jot down|note down|write down|noteer|schrijf op)\\s*:?\\s*(\\S.*)$")
    private val remindMe = rx("^(?:please\\s+|can you\\s+|hey\\s+)?(?:remind\\s+(?:me|myself)|remember\\s+(?:me\\s+)?to|(?:don'?t|do not)\\s+(?:let me\\s+)?forget|herinner\\s+(?:me|mij)|vergeet niet)(?:\\s*[,:])?\\s+(\\S.*)$")
    private val reminder = rx("^($MAKE)?$ART(?:reminder|remind|herinnering|to-?do|task|taak)(?:\\s+(?:me|for me))?(\\s*:)?\\s+(\\S.*)$")
    private val timerWord = rx("(?<![\\p{L}\\d])(?:timer|countdown|kookwekker)(?![\\p{L}\\d])")
    private val alarm = rx("^$MAKE?$ART(?:alarm|wekker|wake me(?:\\s+up)?|maak me wakker)(?:\\s+(?:clock|for|to))?(?=\\s|$)(.*)$")
    private val event = rx("^(?:$MAKE$ART(?:calendar\\s+)?(event|appointment|meeting|afspraak|call)?|$ART(?:calendar\\s+)?(event|appointment|meeting|afspraak))(?:\\s*:?\\s+|(?<=\\s))(\\S.*)$")
    private val person = rx("^(call|phone|ring|bel|text|sms|message|msg|whatsapp|signal|telegram)\\s+(\\S.*?)(?:\\s*[,:]\\s*(\\S.*)|\\s+(?:saying|that|dat)\\s+(\\S.*))?$")
    private val go = rx("^(?:navigate(?:\\s+to)?|navigeer(?:\\s+naar)?|directions(?:\\s+to)?|route\\s+(?:to|naar)|take me to|drive to|breng me naar)\\s+(\\S.*)$")
    private const val TRANSIT = "train|trein|bus|tram|metro|subway|ferry|veerboot|transit|public transport|openbaar vervoer|ov"
    private const val WHEELS = "bike|cycle|cycling|bicycle|fiets|fietsen"
    private const val FEET = "walk|walking|loop|lopen|wandelen"
    private val trip = rx("^(?:(?:take\\s+)?(?:the\\s+|a\\s+|de\\s+|het\\s+)?)?($TRANSIT|$WHEELS|$FEET)(?:\\s+(?:line\\s+|lijn\\s+)?\\d{1,4})?(?:\\s+(from\\s+|van\\s+|vanaf\\s+|vanuit\\s+)?(\\S.*?))?\\s+(?:to|naar)\\s+(\\S.*)$")
    private val tripBy = rx("^(?:(?:go|get|travel|route|directions|navigate)\\s+)?(?:(?:from|van|vanaf|vanuit)\\s+(\\S.*?)\\s+)?(?:to|naar)\\s+(\\S.*?)\\s+(?:by|with|met|per|on)\\s+(?:the\\s+|de\\s+|het\\s+)?($TRANSIT|$WHEELS|foot|te voet)$")
    private val play = rx("^(?:play|speel)\\s+(\\S.*?)(?:\\s+(?:on|in|op|with)\\s+(spotify|youtube music|youtube))?$")

    fun parse(raw: String, now: Calendar): Command? {
        val s = raw.trim().replace('’', '\'')
        if (s.length < 4) return null
        (note.find(s) ?: jot.find(s))?.let { return Command.Note(it.groupValues[1].trim()) }
        remindMe.find(s)?.let { return remind(it.groupValues[1], now, true) }
        if (timerWord.containsMatchIn(s)) timer(s)?.let { return it }
        alarm.find(s)?.let { m -> alarm(m.groupValues[1], now)?.let { return it } }
        reminder.find(s)?.let { m -> return remind(m.groupValues[3], now, m.groupValues[1].isNotEmpty() || m.groupValues[2].isNotEmpty()) }
        event.find(s)?.let { m ->
            val kind = (m.groupValues[1] + m.groupValues[2]).lowercase()
            val f = Moments.find(m.groupValues[3], now)
            val title = if (kind == "meeting" || kind == "call") (kind + " " + f.text).replaceFirstChar { it.uppercase() } else f.text
            val clear = kind.isNotEmpty() || Regex("(?i)^(please |can you )?(schedule|add|create|zet)\\b").containsMatchIn(s)
            if (clear && f.at != null && title.isNotBlank()) return eventFrom(title.trim(), f, true)
        }
        tripBy.find(s)?.let { m -> return travel(m.groupValues[1], m.groupValues[2], m.groupValues[3], now, true) }
        trip.find(s)?.let { m -> return travel(m.groupValues[3], m.groupValues[4], m.groupValues[1], now, m.groupValues[3].isEmpty() || m.groupValues[2].isNotEmpty()) }
        go.find(s)?.let { return Command.Navigate(it.groupValues[1].trim()) }
        play.find(s)?.let { return Command.Play(it.groupValues[1].trim(), it.groupValues[2].lowercase()) }
        person.find(s)?.let { m ->
            val verb = when (val v = m.groupValues[1].lowercase()) { "phone", "ring", "bel" -> "call"; "sms" -> "text"; "msg" -> "message"; else -> v }
            return Command.Person(verb, m.groupValues[2].trim(), (m.groupValues[3] + m.groupValues[4]).trim())
        }
        // "dentist friday 14:00": no verb, but a clear day or time next to some words
        val f = Moments.find(s, now)
        if (f.at != null && f.hasTime && f.text.length >= 3 && f.text.any { it.isLetter() } && f.text.length < s.length - 2) return eventFrom(f.text, f, false)
        return null
    }

    private fun travel(from: String, to: String, by: String, now: Calendar, sure: Boolean): Command {
        val way = by.lowercase().let { if (Regex(WHEELS).matches(it)) "bicycling" else if (Regex("$FEET|foot|te voet").matches(it)) "walking" else "transit" }
        // "to Utrecht tomorrow 9:00": the time isn't part of the place.
        val f = Moments.find(to, now)
        val timed = f.at != null && (f.hasTime || f.hasDate) && f.text.isNotBlank()
        return Command.Travel(from.trim(), if (timed) f.text.trim() else to.trim(), way, if (timed) f.at!!.timeInMillis else null, sure)
    }

    private fun eventFrom(title: String, f: Moments.Found, sure: Boolean): Command {
        val allDay = !f.hasTime
        return Command.Event(title, f.at!!.timeInMillis, f.minutes ?: if (allDay) 1440 else 60, allDay, f.repeat, sure)
    }

    private fun remind(body: String, now: Calendar, sure: Boolean): Command? {
        val f = Moments.find(body, now)
        val text = f.text
        if (text.isEmpty() || text.lowercase() in listOf("me", "mij", "myself")) return null
        val at = f.at?.clone() as Calendar? ?: return Command.Remind(text, null, "", sure)
        if (!f.hasTime) { // a day without a time
            at.set(Calendar.HOUR_OF_DAY, 9)
            if (at <= now) { at.set(Calendar.HOUR_OF_DAY, 18); if (at <= now) at.timeInMillis = now.timeInMillis + 3_600_000 }
        }
        return if (at <= now) Command.Remind(text, null, "", true) else Command.Remind(text, at.timeInMillis, f.repeat, true)
    }

    private fun timer(s: String): Command? {
        var rest = s.replace(timerWord, " ")
        var secs = Moments.length(rest.replace(Regex("(?i)(?<![\\p{L}\\d])(set|start|a|an|for|me)\\s+(?=\\d)"), " ")) / 1000
        if (secs > 0) rest = Regex("(?i)(?<![\\p{L}\\d])(?:\\d+(?:[.,]\\d+)?\\s*|(?:half an?|an?|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|forty|fifty|sixty|ninety)\\s+)(hours?|hrs?|uren|uur|h|minutes?|minuten|minuut|mins?|m|seconds?|seconden|secs?|s)(?![\\p{L}\\d])").replace(rest, " ")
        else {
            val clock = Regex("(?<!\\S)(\\d{1,2}):(\\d{2})(?!\\S)").find(rest)
            val n = clock ?: Regex("(?<!\\S)(\\d{1,3})(?!\\S)").find(rest) ?: return null
            secs = if (clock != null) clock.groupValues[1].toInt() * 60.0 + clock.groupValues[2].toInt() else n.value.toInt() * 60.0
            rest = rest.removeRange(n.range)
        }
        if (secs < 1 || secs > 86400) return null
        val label = rest.replace(Regex("(?i)(?<![\\p{L}\\d])(please|set|start|create|make|put|on|a|an|for|of|and|en|voor|van|zet|called|named)(?![\\p{L}\\d])"), " ")
        return Command.Timer(secs.toInt(), Moments.tidy(label))
    }

    private fun alarm(body: String, now: Calendar): Command? {
        val f = Moments.find(body, now, loose = true)
        val at = f.at ?: return null
        if (!f.hasTime) return null
        val label = f.text.replace(Regex("(?i)^(?:up|called|named)\\s+"), "")
        // Clock apps can only ring within a day or on weekdays, so a later date becomes a reminder.
        if (f.days.isEmpty() && at.timeInMillis - now.timeInMillis > 86_400_000) return Command.Remind(label.ifEmpty { "Alarm" }, at.timeInMillis)
        return Command.Alarm(at.get(Calendar.HOUR_OF_DAY), at.get(Calendar.MINUTE), label, f.days)
    }
}

/** Recognises a typed phone number. */
object Dial {
    class Number(val digits: String, val shown: String, /** False when it could as well be a sum or a search. */ val sure: Boolean)

    private val form = Regex("\\+?[\\d][\\d\\s().-]*")

    fun parse(raw: String): Number? {
        val s = raw.trim()
        if (!form.matches(s)) return null
        val digits = s.filter { it.isDigit() }
        if (digits.length !in 3..15) return null
        val abroad = s.startsWith("+") || s.startsWith("00")
        val local = s.startsWith("0")
        // "100-20" and "12.50" are sums or amounts; a number people dial starts with 0 or +.
        if (!abroad && !local && s.any { it in "-.()" }) return null
        val sure = digits in listOf("112", "911", "999", "144") || (abroad || local) && digits.length >= 8
        return Number((if (s.startsWith("+")) "+" else "") + digits, s, sure)
    }

    /** Whether the typed digits are part of [number], whichever way its country code is written. */
    fun matches(typed: String, number: String): Boolean {
        val t = typed.removePrefix("+").removePrefix("00").trimStart('0')
        val n = number.filter { it.isDigit() }.removePrefix("00").trimStart('0')
        return t.length >= 3 && (n.contains(t) || t.length >= 9 && n.length >= 8 && n.takeLast(8) == t.takeLast(8))
    }
}

/** Finds what can be done with a piece of copied text: numbers to call, addresses to go to, amounts to convert. */
object Copied {
    enum class What { PHONE, LINK, MAIL, PLACE, AMOUNT, EVENT }
    class Found(val what: What, val text: String)

    private val link = Regex("(?i)\\b(?:https?://|www\\.)[^\\s<>\"]+")
    private val mail = Regex("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+")
    private val phone = Regex("(?<![\\p{L}\\d.,/:-])\\(?(?:\\+|0)\\d?(?:[ ().-]{0,3}\\d){6,14}(?![\\p{L}\\d])")
    private val postcode = Regex("(?<![\\p{L}\\d])[1-9]\\d{3} ?[A-Z]{2}(?![\\p{L}\\d])")
    private const val STREET = "(?:straat|laan|weg|plein|kade|singel|gracht|dijk|dreef|hof|steeg|markt|boulevard|avenue|street|road|lane|square|drive)"
    private val house = Regex("(?i)(?:[\\p{L}][\\p{L}.'-]* ){0,4}[\\p{L}.'-]*$STREET \\d{1,5}(?: ?[a-z](?![\\p{L}]))?(?:[-/ ]\\d{1,4}(?!\\d))?(?:\\s*,\\s*[^,\\n]{2,40}){0,3}")
    private val spot = Regex("(?<![\\d.])-?\\d{1,2}\\.\\d{3,},\\s*-?\\d{1,3}\\.\\d{3,}(?![\\d.])")
    private val amount = Regex("(?i)(?:[€$£₨₹¥₺]\\s?\\d[\\d.,]*\\d|[€$£₨₹¥₺]\\s?\\d|(?<![\\p{L}\\d.,])\\d[\\d.,]*\\s?(?:[€$£₨₹¥₺]|(?:[a-z]{3,8})(?![\\p{L}\\d])))")

    private val small = setOf("de", "der", "den", "van", "het", "'t", "ten", "ter", "te", "la", "le", "of", "the")

    /** "We meet at Witte de Withstraat 12": the name starts at the last run of words with capitals. */
    private fun streetOnly(s: String): String {
        val words = s.trim().split(' ')
        val number = words.indexOfFirst { it.firstOrNull()?.isDigit() == true }
        var start = (number - 1).coerceAtLeast(0)
        for (n in start - 1 downTo 0) if (words[n].firstOrNull()?.isUpperCase() == true) start = n else if (words[n] !in small) break
        return words.drop(start).joinToString(" ")
    }

    /** [address] is how sure the phone itself is that this is an address, from 0 to 1. */
    fun find(raw: String, now: Calendar, known: Set<String>, mine: Collection<String>, address: Float = 0f): List<Found> {
        var t = raw.trim().take(1500)
        val out = ArrayList<Found>()
        // Each thing found is taken out, so a number inside a link or an address isn't offered again as something else.
        fun take(r: Regex, what: What, max: Int, ok: (String) -> String?) {
            var n = 0
            for (m in r.findAll(t).toList()) { if (n == max) break; val v = ok(m.value) ?: continue; n++; t = t.replace(m.value, " \u0000 "); if (out.none { it.what == what && it.text == v }) out += Found(what, v) }
        }
        take(link, What.LINK, 2) { it.trimEnd('.', ',', ')', ']', ';', ':', '!', '?', '\'') .let { u -> if (u.startsWith("www.", true)) "https://$u" else u } }
        take(mail, What.MAIL, 1) { it }
        val lines = t.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (spot.matches(t.trim())) return listOf(Found(What.PLACE, t.trim()))
        val at = lines.indexOfFirst { postcode.containsMatchIn(it) }
        if (at >= 0) {
            // The street is on the same line, or on the line above the postcode.
            val here = lines[at]
            val before = postcode.find(here)!!.range.first
            val street = if (before > 4) null else lines.getOrNull(at - 1)?.takeIf { l -> l.length <= 60 && l.any { it.isDigit() } && l.any { it.isLetter() } }
            val place = (listOfNotNull(street, here).joinToString(", ")).let { if (it.length <= 120) it else house.find(it)?.value?.takeIf { h -> postcode.containsMatchIn(h) } ?: postcode.find(it)!!.value }
            out += Found(What.PLACE, place.trim().trimEnd('.', ','))
            t = lines.filterIndexed { n, _ -> n != at && !(street != null && n == at - 1) }.joinToString("\n")
        } else if (address >= 0.7f && t.length <= 120 && '\u0000' !in t) { out += Found(What.PLACE, lines.joinToString(", ")); t = "" }
        else take(house, What.PLACE, 1) { streetOnly(it).trim().trimEnd('.', ',') }
        take(phone, What.PHONE, 2) { p -> Dial.parse(p.replace("(", "").replace(")", "").trim())?.takeIf { it.sure && it.digits.toSet().size > 2 }?.shown }
        take(amount, What.AMOUNT, 2) { a -> Money.parse(a, known, mine)?.let { if ((mine - it.from).isEmpty()) null else a.trim() } }
        if (t.isNotBlank() && raw.length <= 160 && '\n' !in raw.trim() && out.none { it.what == What.LINK }) {
            val c = Phrases.parse(raw.trim(), now)
            if (c is Command.Event && c.at > now.timeInMillis) out += Found(What.EVENT, raw.trim())
        }
        return out.take(4)
    }
}

/** "100 eur to pkr", "€50 in usd", "20 dollars". The whole rate table is downloaded, so amounts never leave the phone. */
object Money {
    /** [to] holds the currencies that were asked for, or nothing when only an amount was typed. */
    class Ask(val amount: Double, val from: String, val to: List<String>)

    private val names = mapOf(
        "EUR" to "€ euro euros", "USD" to "$ dollar dollars us_dollar us_dollars bucks", "GBP" to "£ pound_sterling british_pound british_pounds quid", "JPY" to "¥ yen",
        "INR" to "₹ indian_rupee indian_rupees", "PKR" to "₨ rs rupee rupees pakistani_rupee pakistani_rupees", "AED" to "dirham dirhams", "SAR" to "riyal riyals", "TRY" to "₺ lira",
        "CNY" to "yuan rmb renminbi", "CHF" to "franc francs swiss_franc swiss_francs", "PLN" to "zloty zł", "SEK" to "swedish_krona swedish_kronor", "NOK" to "norwegian_krone",
        "DKK" to "danish_krone", "CAD" to "canadian_dollar canadian_dollars", "AUD" to "australian_dollar australian_dollars", "KRW" to "₩ won", "THB" to "baht", "ZAR" to "rand",
        "BRL" to "real reais", "MXN" to "mexican_peso mexican_pesos", "IDR" to "rupiah", "MYR" to "ringgit", "ILS" to "₪ shekel shekels", "UAH" to "₴ hryvnia", "CZK" to "koruna", "HUF" to "forint")
    private val byName = names.flatMap { (code, all) -> (all.split(' ') + code.lowercase()).map { it.replace('_', ' ') to code } }.toMap()
    private const val N = "(\\d[\\d.,' ]*\\d|\\d)\\s*(k|m|mln|million)?"
    private const val C = "([\\p{Sc}]|zł|\\p{L}[\\p{L} ]*?)"
    private val full = Regex("(?:$C\\s*)?$N(?:\\s*$C)?(?:\\s+(?:in|to|naar|as|into)\\s+|\\s*=\\s*)$C")
    private val bare = Regex("(?:$C\\s*)?$N(?:\\s*$C)?")
    private val pair = Regex("$C(?:\\s+(?:in|to|naar)\\s+|\\s*/\\s*|\\s+)$C")

    fun code(s: String, known: Set<String>): String? = s.trim().lowercase().let { byName[it] ?: it.uppercase().takeIf { c -> c.length == 3 && c in known } }

    private val into = Regex("\\s(?:in|to|naar|as|into)\\s+")
    private val listed = Regex("\\s*[,&+/]\\s*(?:(?:and|en)\\s+)?|\\s+(?:and|en)\\s+")

    /** Words that stand for a currency, to find it in a list. */
    fun words(code: String): String = names[code]?.replace('_', ' ') ?: ""

    /** [mine] are the currencies the user chose; their codes always count, however much they look like a word. */
    fun parse(raw: String, known: Set<String>, mine: Collection<String> = emptyList()): Ask? {
        val s = raw.trim().lowercase()
        fun common(t: String) = byName[t] ?: t.uppercase().takeIf { it in mine }
        // "100 eur to pkr, usd and gbp"
        into.findAll(s).lastOrNull()?.let { w ->
            val parts = s.substring(w.range.last + 1).split(listed)
            if (parts.size > 1) {
                val codes = parts.map { code(it, known) ?: return null }
                return parse(s.substring(0, w.range.last + 1) + parts[0], known, mine)?.let { Ask(it.amount, it.from, codes.distinct()) }
            }
        }
        val m = full.matchEntire(s)
        if (m != null) {
            val g = m.groupValues
            if (g[1].isNotEmpty() == g[4].isNotEmpty()) return null
            return Ask(amount(g[2], g[3]) ?: return null, code(g[1] + g[4], known) ?: return null, listOf(code(g[5], known) ?: return null))
        }
        val b = bare.matchEntire(s)
        if (b != null) {
            val g = b.groupValues
            if (g[1].isNotEmpty() == g[4].isNotEmpty()) return null
            return Ask(amount(g[2], g[3]) ?: return null, common(g[1] + g[4]) ?: return null, emptyList()) // rare codes such as "all" need "to"
        }
        val p = pair.matchEntire(s) ?: return null
        val a = p.groupValues[1]
        val c = p.groupValues[2]
        if (a.length != 3 || c.length != 3) return null
        return Ask(1.0, common(a) ?: return null, listOf(common(c) ?: return null))
    }

    private fun amount(t: String, unit: String): Double? {
        val s = t.replace(" ", "").replace("'", "")
        val last = maxOf(s.lastIndexOf(','), s.lastIndexOf('.'))
        val n = if (last < 0) s else {
            val sep = s[last]
            val mixed = s.contains(',') && s.contains('.')
            val thousands = !mixed && (s.count { it == sep } > 1 || s.length - last == 4 && s.take(last).length <= 3 && !s.startsWith("0"))
            if (thousands) s.filter { it.isDigit() } else s.take(last).filter { it.isDigit() } + "." + s.drop(last + 1)
        }
        return (n.toDoubleOrNull() ?: return null) * when (unit) { "k" -> 1e3; "m", "mln", "million" -> 1e6; else -> 1.0 }
    }

    /** [rates] is units per one base currency. */
    fun convert(a: Ask, to: String, rates: Map<String, Double>): Double? {
        val f = rates[a.from] ?: return null
        val t = rates[to] ?: return null
        return if (f <= 0) null else a.amount / f * t
    }

    fun show(v: Double, code: String): String {
        val places = if (v != 0.0 && Math.abs(v) < 0.1) 5 else 2
        return String.format(java.util.Locale.ENGLISH, "%,.${places}f", v) + " " + code
    }
}
