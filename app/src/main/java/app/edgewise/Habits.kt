package app.edgewise

import java.util.Calendar
import java.util.GregorianCalendar
import java.util.TimeZone
import kotlin.math.exp
import kotlin.math.pow

/**
 * Learns at which hours, on weekdays and in weekends, you open something, and what you tend to open after what.
 * Plain logic without Android, so it can be tested. Old habits fade: an opening counts half after three weeks.
 */
class Habits(private val slots: HashMap<String, FloatArray> = HashMap(), private val after: HashMap<String, HashMap<String, Float>> = HashMap(), /** Everything before this moment has been counted. */ var until: Long = 0L, private var faded: Long = 0L) {
    val size get() = slots.size

    private fun hours(at: Long, zone: TimeZone): Pair<Boolean, Double> {
        val c = GregorianCalendar(zone).apply { timeInMillis = at }
        val day = c.get(Calendar.DAY_OF_WEEK)
        return (day == Calendar.SATURDAY || day == Calendar.SUNDAY) to c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60.0
    }

    /** [before] is what was open just before, if anything. */
    fun add(key: String, at: Long, before: String?, zone: TimeZone = TimeZone.getDefault()) {
        val (weekend, hour) = hours(at, zone)
        val s = slots.getOrPut(key) { FloatArray(48) }
        s[(if (weekend) 24 else 0) + hour.toInt()] += 1f
        if (before != null && before != key) after.getOrPut(before) { HashMap() }.let { it[key] = (it[key] ?: 0f) + 1f }
    }

    /** Call now and then. Forgets slowly, and drops what has nearly gone. */
    fun fade(now: Long) {
        if (faded == 0L) faded = now
        val days = (now - faded) / 86_400_000.0
        if (days < 1) return
        faded = now
        val f = 0.5.pow(days / 21).toFloat()
        for (s in slots.values) for (n in s.indices) s[n] *= f
        for (m in after.values) for (k in m.keys.toList()) m[k] = m.getValue(k) * f
        slots.entries.removeAll { e -> e.value.sum() < 0.2f }
        after.values.forEach { m -> m.entries.removeAll { it.value < 0.2f } }
        after.entries.removeAll { it.value.isEmpty() }
    }

    /** What you most likely want now, best first. Says nothing about things it has seen too little of. */
    fun predict(now: Long, last: String?, zone: TimeZone = TimeZone.getDefault()): List<String> {
        val (weekend, hour) = hours(now, zone)
        val near = DoubleArray(24) { h -> // an hour away still counts a lot, three hours hardly
            val d = kotlin.math.abs(h + 0.5 - hour).let { minOf(it, 24 - it) }
            if (d > 3.5) 0.0 else exp(-d * d / 2.9)
        }
        val usual = near.sum() / 24
        val follows = last?.let { after[it] }
        val all = follows?.values?.sum() ?: 0f
        val out = ArrayList<Pair<String, Double>>()
        for ((key, s) in slots) {
            var here = 0.0
            var total = 0.0
            for (h in 0 until 24) {
                val same = s[(if (weekend) 24 else 0) + h]
                val other = s[(if (weekend) 0 else 24) + h]
                here += near[h] * (same + 0.3 * other)
                total += same + 0.3 * other
            }
            val then = follows?.get(key) ?: 0f
            if (here < 1.2 && then < 2f) continue
            // Something you open mostly at this hour beats something you open all day long just as often.
            val special = (here / (total * usual + 0.01)).coerceIn(0.2, 6.0)
            out += key to here * special
        }
        // What usually follows the app you just left can overtake the rest.
        val most = out.maxOfOrNull { it.second } ?: 0.0
        return out.sortedByDescending { (key, score) -> score + if (all >= 4f) most * (follows?.get(key) ?: 0f) / all else 0.0 }.map { it.first }
    }

    fun copy(): Habits {
        val s = HashMap<String, FloatArray>(slots.size * 2)
        for ((k, v) in slots) s[k] = v.copyOf()
        val a = HashMap<String, HashMap<String, Float>>(after.size * 2)
        for ((k, v) in after) a[k] = HashMap(v)
        return Habits(s, a, until, faded)
    }

    /** One line per thing: what, then each hour with its count. Tabs can't occur in the keys. */
    fun write(): String {
        val b = StringBuilder("1\t$until\t$faded\n")
        for ((k, s) in slots) { b.append("s\t").append(k); for (n in s.indices) if (s[n] > 0.01f) b.append('\t').append(n).append('=').append(s[n]); b.append('\n') }
        for ((k, m) in after) { b.append("a\t").append(k); for ((t, v) in m) b.append('\t').append(v).append('=').append(t); b.append('\n') }
        return b.toString()
    }

    companion object {
        /** Starts afresh when the text can't be read. */
        fun read(text: String): Habits = try {
            val lines = text.lines()
            val head = lines[0].split('\t')
            require(head[0] == "1")
            val h = Habits(until = head[1].toLong(), faded = head[2].toLong())
            for (l in lines.drop(1)) {
                val p = l.split('\t')
                if (p[0] == "s") h.slots[p[1]] = FloatArray(48).also { s -> for (x in p.drop(2)) s[x.substringBefore('=').toInt()] = x.substringAfter('=').toFloat() }
                else if (p[0] == "a") h.after[p[1]] = HashMap<String, Float>().also { m -> for (x in p.drop(2)) m[x.substringAfter('=')] = x.substringBefore('=').toFloat() }
            }
            h
        } catch (e: Exception) {
            Habits()
        }
    }
}
