package app.edgewise

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.pow

/** Pure matching logic. No Android imports, so it can be unit tested on a plain JVM. */
object Search {
    private val marks = Regex("\\p{Mn}+")
    private val gaps = Regex("[^\\p{L}\\p{N}+#&]+")

    fun norm(s: String): String = plain(s) ?: gaps.replace(marks.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase(), " ").trim()

    /** The same as the full rules for text in plain letters, which is most of it, at a fraction of the cost. Null when there is anything else. */
    private fun plain(s: String): String? {
        val out = StringBuilder(s.length)
        var gap = false
        for (c in s) {
            if (c.code > 126) return null
            if (c in 'a'..'z' || c in '0'..'9' || c in 'A'..'Z' || c == '+' || c == '#' || c == '&') {
                if (gap && out.isNotEmpty()) out.append(' ')
                gap = false
                out.append(if (c in 'A'..'Z') c + 32 else c)
            } else gap = true
        }
        return out.toString()
    }

    private val camel = Regex("(\\p{Ll})(\\p{Lu})")
    private fun split(s: String) = if (s.isEmpty()) emptyList() else s.split(' ')

    /** Splits on spaces and on camelCase, so "YouTube" also answers to "yt". */
    fun words(s: String): List<String> {
        val humps = (1 until s.length).any { s[it].isUpperCase() && s[it - 1].isLowerCase() }
        return split(norm(if (humps) camel.replace(s, "$1 $2") else s))
    }

    /** With [later], for long lists such as files, the parts that a quick match doesn't need are only worked out when asked for. */
    class Text(private val title: String, private val context: String, later: Boolean = false) {
        val full = norm(title)
        private var w: List<String>? = null
        private var o: List<String>? = null
        private var x: List<String>? = null
        private var a: List<String>? = null
        val words: List<String> get() = w ?: words(title).also { w = it }
        /** Words as written, so "whatsapp" isn't only "whats" and "app". */
        val whole: List<String> get() = o ?: split(full).also { o = it }
        val extra: List<String> get() = x ?: words(context).also { x = it }
        val all: List<String> get() = a ?: (words + extra).also { a = it }
        init { if (!later) { whole; all } }
    }

    /** What was typed, taken apart once instead of again for every item. */
    class Query(val q: String) {
        val tokens = q.split(' ').filter { it.isNotEmpty() }
        val longest = tokens.sortedByDescending { it.length }
        val joined = tokens.joinToString("")
    }

    /** 0 means no match; otherwise roughly 25 (loose) to 100 (exact). */
    fun score(q: String, t: Text): Double = score(Query(q), t)

    fun score(typed: Query, t: Text): Double {
        val q = typed.q
        if (q.isEmpty()) return 0.0
        val full = t.full
        val shortBonus = 4.0 - min(4.0, full.length / 10.0)
        if (full == q) return 100.0
        if (full.startsWith(q)) return 86 + shortBonus
        val tokens = typed.tokens
        if (tokens.size == 1 && t.words.any { it.startsWith(q) }) return 76 + shortBonus
        if (tokens.size > 1) {
            if (tokensMatch(typed.longest, t.words) || tokensMatch(typed.longest, t.whole)) return 74 + shortBonus
            if (tokensMatch(typed.longest, t.all)) return 66 + shortBonus
        }
        val joined = typed.joined
        if (joined.length >= 2) {
            if (initials(joined, t.words)) return 62 + shortBonus
            if (initials(joined, t.extra + t.words)) return 50 + shortBonus
        }
        if (tokens.size == 1 && q.length >= 2 && t.extra.any { it.startsWith(q) }) return 48 + shortBonus
        if (q.length >= 3 && full.contains(q)) return 44 + shortBonus
        if (q.length >= 4 && (t.whole.any { near(q, it) } || t.words.any { near(q, it) })) return 28 + shortBonus
        return 0.0
    }

    /** Which letters of [shown] to make bold for [query]: the start of each word it matched. */
    fun highlight(query: String, shown: String): List<IntRange> {
        val q = norm(query)
        if (q.isEmpty()) return emptyList()
        val flat = CharArray(shown.length) { i -> Normalizer.normalize(shown[i].toString(), Normalizer.Form.NFD)[0].lowercaseChar() }
        fun begins(i: Int) = flat[i].isLetterOrDigit() && (i == 0 || !flat[i - 1].isLetterOrDigit() || shown[i].isUpperCase() && shown[i - 1].isLowerCase())
        val out = ArrayList<IntRange>()
        for (tok in q.split(' ')) {
            val at = flat.indices.firstOrNull { i -> begins(i) && i + tok.length <= flat.size && tok.indices.all { flat[i + it] == tok[it] } && out.none { r -> i in r } } ?: continue
            out += at until at + tok.length
        }
        if (out.isNotEmpty()) return out.sortedBy { it.first }
        // "sb" in "Spotify: Beatles": letters spread over the starts of words
        val letters = q.replace(" ", "")
        var n = 0
        for (i in flat.indices) if (n < letters.length && flat[i] == letters[n] && (begins(i) || out.isNotEmpty() && out.last().last == i - 1)) { out += i..i; n++ }
        return if (n == letters.length) out else emptyList()
    }

    /** Cheaper and stricter matching for long lists such as files: every token must appear as typed. */
    fun quick(q: Query, t: Text): Double = when {
        t.full.startsWith(q.q) -> 80.0
        !q.longest.all { t.full.contains(it) } -> 0.0
        tokensMatch(q.longest, t.whole) -> 68.0
        else -> 42.0
    }

    /** Every token must start a different word. Expects the longest token first. */
    private fun tokensMatch(tokens: List<String>, words: List<String>): Boolean {
        val used = BooleanArray(words.size)
        for (tok in tokens) {
            var i = 0
            while (i < words.size && (used[i] || !words[i].startsWith(tok))) i++
            if (i == words.size) return false
            used[i] = true
        }
        return true
    }

    /** "sb" or "spobea" matches "Spotify Beatles": each letter continues a word or starts a later one. */
    private fun initials(q: String, words: List<String>): Boolean {
        fun go(qi: Int, from: Int): Boolean {
            if (qi == q.length) return true
            for (w in from until words.size) {
                var n = 0
                while (qi + n < q.length && n < words[w].length && words[w][n] == q[qi + n]) n++
                while (n > 0) {
                    if (go(qi + n, w + 1)) return true
                    n--
                }
            }
            return false
        }
        return go(0, 0)
    }

    /** One typo (wrong, missing, extra or swapped letter) against the start of a word. */
    private fun near(q: String, word: String): Boolean {
        if (word.isEmpty() || word[0] != q[0]) return false
        for (len in q.length - 1..q.length + 1) {
            if (len in 3..word.length && oneEdit(q, word.substring(0, len))) return true
        }
        return false
    }

    private fun oneEdit(a: String, b: String): Boolean {
        if (abs(a.length - b.length) > 1) return false
        var i = 0
        while (i < a.length && i < b.length && a[i] == b[i]) i++
        return when {
            a.length == b.length -> a.drop(i + 1) == b.drop(i + 1) ||
                (i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] && a.drop(i + 2) == b.drop(i + 2))
            a.length > b.length -> a.drop(i + 1) == b.drop(i)
            else -> a.drop(i) == b.drop(i + 1)
        }
    }

    /** Rows of [cols] places for the home grid, short rows hugging the thumb's side. Null is an empty place. */
    fun <T> pinRows(list: List<T>, cols: Int, right: Boolean): List<List<T?>> = list.chunked(cols).map { r ->
        val gap = List<T?>(cols - r.size) { null }
        if (right) gap + r else r + gap
    }

    /** Newest first in [list]. The newest lands in the corner nearest the thumb, the rest lead away from it. */
    fun <T> recentRows(list: List<T>, cols: Int, right: Boolean, fromBottom: Boolean): List<List<T?>> {
        val rows = list.chunked(cols).map { r -> (r + List<T?>(cols - r.size) { null }).let { if (right) it.asReversed() else it } }
        return if (fromBottom) rows.asReversed() else rows
    }

    /** Frequency boost with diminishing returns. */
    fun usageBoost(uses: Double): Double = min(22.0, 7.0 * ln(1.0 + uses))

    /** Boost for "last time you typed this, you picked that". */
    fun learnedBoost(picks: Int, totalForQuery: Int): Double =
        if (picks <= 0 || totalForQuery <= 0) 0.0 else 40.0 * picks / totalForQuery * min(1.0, 0.6 + picks * 0.2)

    /** Old habits fade: a use counts half after 14 days. */
    fun decay(value: Double, ageMs: Long): Double = value * 0.5.pow(ageMs.coerceAtLeast(0) / (14 * 86_400_000.0))
    /** Where a pin dragged by dx, dy lands: the key it takes the place of, END for an empty spot in the last row, or null when off the grid. */
    fun dropOn(keys: List<List<String?>>, r: Int, c: Int, dx: Float, dy: Float, w: Int, h: Int): String? {
        val nr = r + Math.round(dy / h.coerceAtLeast(1))
        val nc = c + Math.round(dx / w.coerceAtLeast(1))
        val row = keys.getOrNull(nr) ?: return null
        if (nc !in row.indices) return null
        return row[nc] ?: if (nr == keys.lastIndex) END else null
    }

    /** Puts key where to was; the others close up. */
    fun movePin(pins: List<String>, key: String, to: String): List<String> {
        if (key !in pins || key == to) return pins
        val rest = pins - key
        if (to == END || to !in pins) return rest + key
        return rest.toMutableList().apply { add(pins.indexOf(to), key) }
    }

    const val END = "\u0000end"

}

/** Tiny calculator for queries such as "12,50*3" or "(4+5)^2" or "20% of 80". */
object Calc {
    fun eval(input: String): String? {
        var s = input.lowercase().replace("×", "*").replace("÷", "/").replace("−", "-")
            .replace(Regex("%\\s*(of|van)\\s*"), "/100*").replace(Regex("(?<=[\\d)])\\s*x\\s*(?=[\\d(])"), "*")
            .replace(" ", "").removeSuffix("=")
        if (!s.any { it.isDigit() } || !s.drop(1).any { it in "+-*/^%" }) return null
        if (!s.all { it.isDigit() || it in "+-*/^%()., ".trim() }) return null
        s = if (s.contains(',') && !s.contains('.')) s.replace(',', '.') else s.replace(",", "")
        return try {
            val p = Parser(s)
            val v = p.expr()
            if (p.i != s.length || v.isNaN() || v.isInfinite()) null else format(v)
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    private fun format(v: Double): String =
        if (abs(v) < 1e15) java.math.BigDecimal(v).setScale(8, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().let { if (it.signum() == 0) "0" else it.toPlainString() }
        else v.toString()

    private class Parser(val s: String) {
        var i = 0
        private fun peek() = if (i < s.length) s[i] else '\u0000'

        fun expr(): Double {
            var v = term()
            while (true) v = when (peek()) {
                '+' -> { i++; v + share(v) }
                '-' -> { i++; v - share(v) }
                else -> return v
            }
        }

        /** "100-10%" takes off a tenth, as on any calculator. */
        private fun share(of: Double): Double {
            val from = i
            val t = term()
            return if (i - from > 1 && s[i - 1] == '%' && s.substring(from, i - 1).all { it.isDigit() || it == '.' }) of * t else t
        }

        private fun term(): Double {
            var v = unary()
            while (true) v = when (peek()) {
                '*' -> { i++; v * unary() }
                '/' -> { i++; v / unary() }
                else -> return v
            }
        }

        private fun unary(): Double = when (peek()) {
            '-' -> { i++; -unary() }
            '+' -> { i++; unary() }
            else -> power()
        }

        private fun power(): Double {
            val base = atom()
            return if (peek() == '^') { i++; base.pow(unary()) } else base
        }

        private fun atom(): Double {
            var v: Double
            if (peek() == '(') {
                i++
                v = expr()
                require(peek() == ')')
                i++
            } else {
                val start = i
                while (peek().isDigit() || peek() == '.') i++
                v = s.substring(start, i).toDoubleOrNull() ?: throw IllegalArgumentException()
            }
            while (peek() == '%') { i++; v /= 100 }
            return v
        }
    }

}
