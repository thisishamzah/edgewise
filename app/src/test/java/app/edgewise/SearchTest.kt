package app.edgewise

/** Plain main() so it runs without a test framework: kotlinc Search.kt SearchTest.kt, then java app.edgewise.SearchTestKt */
var failed = 0
fun check(name: String, ok: Boolean) { if (!ok) { failed++; println("FAIL  $name") } }

fun rank(q: String, vararg items: Pair<String, String>): List<String> {
    val n = Search.norm(q)
    return items.map { it.first to Search.score(n, Search.Text(it.first, it.second)) }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
}

fun main() {
    val m = arrayOf("Spotify" to "", "WhatsApp" to "wa chat", "YouTube" to "", "The Beatles" to "Spotify", "Samsung Browser" to "", "Maps" to "navigation route",
        "Zoë de Vries" to "Contact", "Zoë de Vries" to "WhatsApp", "Wi-Fi" to "Settings wifi wireless", "Photos" to "", "ING Bankieren" to "", "NS" to "")
    check("exact", rank("ns", *m).firstOrNull() == "NS")
    check("prefix", rank("spot", *m).firstOrNull() == "Spotify")
    check("accent-insensitive", rank("zoe", *m).firstOrNull() == "Zoë de Vries")
    check("app + shortcut", rank("spotify beat", *m).firstOrNull() == "The Beatles")
    check("initials across app and shortcut", "The Beatles" in rank("sb", *m))
    check("initials in title rank first", rank("sb", *m).firstOrNull() == "Samsung Browser")
    check("camel case", rank("yt", *m).firstOrNull() == "YouTube")
    check("typo", rank("spotfy", *m).firstOrNull() == "Spotify")
    check("swapped letters", rank("whastapp", *m).firstOrNull() == "WhatsApp")
    check("keyword", rank("route", *m).firstOrNull() == "Maps")
    check("hyphen", rank("wifi", *m).firstOrNull() == "Wi-Fi")
    check("person in app", rank("zoe whats", *m).size == 1)
    check("no match", rank("qqqq", *m).isEmpty())
    check("emoji or symbols only", Search.norm("🙂 !").isEmpty())
    check("arabic script", rank("حمزة", "حمزة خان" to "Contact").isNotEmpty())

    fun bold(q: String, s: String) = Search.highlight(q, s).map { s.substring(it) }.joinToString("|")
    fun hl(q: String, s: String, want: String) = check("highlight '$q' in '$s': want $want got ${bold(q, s)}", bold(q, s) == want)
    hl("spo", "Spotify: Desi Hits", "Spo"); hl("a", "AliExpress", "A"); hl("spo desi", "Spotify: Desi Hits", "Spo|Desi"); hl("desi spo", "Spotify: Desi Hits", "Spo|Desi")
    hl("sd", "Spotify: Desi Hits", "S|D"); hl("zoe", "Zoë de Vries", "Zoë"); hl("yt", "YouTube", "Y|T"); hl("tube", "YouTube", "Tube"); hl("xyz", "Spotify", ""); hl("", "Spotify", "")
    hl("i", "İstanbul", "İ"); hl("حمزة", "حمزة خان", "حمزة"); hl("🙂", "Hi 🙂", "")

    val seven = (1..7).toList()
    check("pins, right", Search.pinRows(seven, 5, true) == listOf(listOf(1, 2, 3, 4, 5), listOf(null, null, null, 6, 7)))
    check("pins, left", Search.pinRows(seven, 5, false)[1] == listOf(6, 7, null, null, null))
    check("recents, right: newest bottom right", Search.recentRows(seven, 5, true, true) == listOf(listOf(null, null, null, 7, 6), listOf(5, 4, 3, 2, 1)))
    check("recents, left, field on top: newest top left", Search.recentRows(seven, 5, false, false) == listOf(listOf(1, 2, 3, 4, 5), listOf(6, 7, null, null, null)))
    check("no items, no rows", Search.recentRows(emptyList<Int>(), 5, true, true).isEmpty())

    check("learned beats prefix", Search.score("s", Search.Text("The Beatles", "Spotify")) + Search.learnedBoost(3, 3) >= 40)
    check("decay halves at 14 days", Math.abs(Search.decay(8.0, 14L * 86_400_000) - 4.0) < 1e-9)
    check("usage boost is capped", Search.usageBoost(1e9) == 22.0)

    val sums = mapOf("12,50*3" to "37.5", "(4+5)^2" to "81", "20% of 80" to "16", "2^3^2" to "512", "-3+5" to "2", "0.1+0.2" to "0.3", "1,000.5*2" to "2001",
        "3 x 4" to "12", "10/4=" to "2.5", "-2^2" to "-4", "100-10%" to "90", "50+21%" to "60.5", "200*10%" to "20", "100-10%*2" to "99.8", "80+5-10%" to "76.5")
    for ((a, b) in sums) check("$a = $b, got ${Calc.eval(a)}", Calc.eval(a) == b)
    for (a in listOf("", "5", "-5", "1/0", "3+", "(2+3", "hello", "4g", "1.2.3+1", "x4", "%")) check("not a sum: '$a' got ${Calc.eval(a)}", Calc.eval(a) == null)

    toolChecks()

    // The quick way of simplifying text must give exactly what the full rules give.
    val rnd = java.util.Random(7)
    val bits = listOf("Ab", "cD", "x1", " ", "  ", "-", "_", ".", "+", "#", "&", "YouTube", "9", "(", "/", "\t", "é")
    repeat(20000) {
        val s = (0..rnd.nextInt(8)).joinToString("") { bits[rnd.nextInt(bits.size)] }
        val full = s.let { java.text.Normalizer.normalize(it, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^\\p{L}\\p{N}+#&]+"), " ").trim() }
        check("simplified '$s'", Search.norm(s) == full)
    }
    // Typing on may never bring back a file that had already dropped out, because the search goes on from what was left.
    val names = List(3000) { Search.Text((0..4).joinToString("") { bits[rnd.nextInt(bits.size)] }, "", later = true) }
    for (typed in listOf("abcd x1", "you tube 9", "x1 x1 ab", "cd ab+", "youtube")) for (n in 3 until typed.length) {
        val shorter = Search.Query(Search.norm(typed.take(n))); val longer = Search.Query(Search.norm(typed.take(n + 1)))
        check("narrowing '$typed' at $n", !longer.q.startsWith(shorter.q) || names.none { Search.quick(longer, it) > 0 && Search.quick(shorter, it) == 0.0 })
    }

    val t = System.nanoTime()
    val many = List(6000) { Search.Text("Person Number$it de Something", "WhatsApp Contact") }
    repeat(20) { for (x in many) Search.score("pns", x) }
    println("6000 items: ${(System.nanoTime() - t) / 20 / 1_000_000.0} ms per keystroke incl. warm-up")
    println(if (failed == 0) "All checks passed" else "$failed failed")
}
