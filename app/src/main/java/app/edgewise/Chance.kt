package app.edgewise

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** "flip a coin", "roll 2 dice", "2d20", "random 1-50". */
object Chance {
    /** [count] dice with [high] sides, one number from [low] to [high], or a coin. */
    class Ask(val tool: String, val count: Int, val low: Int, val high: Int)

    private val coin = Regex("(?:flip|toss)(?: an?| the)? coin|coin ?(?:flip|toss)|heads or tails|kop of munt|munt opgooien")
    private val dice = Regex("(?:roll|throw|gooi)(?: (?:an? |the )?)?(\\d{1,2})? ?(?:dice|die|dobbelste(?:en|nen))|(\\d{1,2})?d(\\d{1,4})")
    private val random = Regex("(?:random(?: number)?|pick a number|willekeurig(?: getal)?)(?: (?:from|between|van|tussen))? (-?\\d{1,9}) ?(?:-|to|and|tot|en|\\.\\.) ?(-?\\d{1,9})")

    fun parse(raw: String): Ask? {
        val s = raw.trim().lowercase().replace(Regex("\\s+"), " ")
        if (coin.matches(s)) return Ask("coin", 1, 0, 1)
        dice.matchEntire(s)?.let { m ->
            val n = (m.groupValues[1] + m.groupValues[2]).toIntOrNull() ?: 1
            val sides = m.groupValues[3].toIntOrNull() ?: 6
            return if (n in 1..10 && sides in 2..1000) Ask("dice", n, 1, sides) else null
        }
        random.matchEntire(s)?.let { m ->
            val a = m.groupValues[1].toInt()
            val b = m.groupValues[2].toInt()
            return Ask("random", 1, minOf(a, b), maxOf(a, b))
        }
        return null
    }
}

/** Turns what the motion sensors say into angles. */
object Tilt {
    /** [flat]: lying down, with how far the right side ([across]) and the top ([along]) are up. Otherwise standing on an edge, [across] from straight. */
    class Angle(val flat: Boolean, val across: Double, val along: Double, /** How far the horizon turns on screen. */ val turn: Double)

    fun of(x: Double, y: Double, z: Double): Angle {
        val g = sqrt(x * x + y * y + z * z).coerceAtLeast(0.01)
        fun up(v: Double) = Math.toDegrees(asin((v / g).coerceIn(-1.0, 1.0)))
        val turn = Math.toDegrees(atan2(x, y))
        if (abs(z) / g > 0.8) return Angle(true, up(x), up(y), turn)
        return Angle(false, turn - 90 * (turn / 90).roundToInt(), 0.0, turn)
    }

    private val winds = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    /** "NW 312°" */
    fun heading(degrees: Double): String { val d = ((degrees % 360) + 360) % 360; return winds[((d + 22.5) / 45).toInt() % 8] + " " + d.roundToInt() % 360 + "\u00b0" }
}
