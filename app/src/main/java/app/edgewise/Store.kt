package app.edgewise

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** A shortcut or search engine the user made. A url containing %s is a search. */
data class Link(val id: String, val name: String, val url: String) {
    val isSearch get() = url.contains("%s")
}

/** [reach] actions need the optional accessibility service, the only way Android lets an app press Back or take a screenshot. */
enum class EdgeAction(val label: String, val reach: Boolean = false) {
    PANEL("Open panel"), SEARCH("Search with keyboard"), FIRST_PIN("Launch first pinned item"), NOTE("Write a note"), REMIND("Set a reminder"),
    FLASHLIGHT("Flashlight"), FINDER("Samsung Finder (experimental)"),
    BACK("Back", true), HOME("Home", true), RECENTS("Recent apps", true), NOTIFICATIONS("Notifications", true), QUICK_SETTINGS("Quick settings", true),
    SCREENSHOT("Screenshot", true), LOCK("Lock screen", true), NONE("Nothing")
}

val edgeGestures = listOf("tap" to "Tap", "in" to "Swipe in", "up" to "Swipe in and up", "down" to "Swipe in and down", "hold" to "Swipe in and hold", "tap2" to "Double tap", "press" to "Press and hold")

data class Note(val id: String, val text: String)
data class Reminder(val id: Int, val text: String, val at: Long, val repeat: String = "")

/** Everything the app remembers. Main thread only, except [links], [hidden] which are read while indexing. */
class Store(ctx: Context) {
    val prefs: SharedPreferences = ctx.getSharedPreferences("edgewise", Context.MODE_PRIVATE)

    var edgeOn by Bool("edgeOn", false)
    var left by Bool("left", false)
    var right by Bool("right", true)
    var hideLandscape by Bool("hideLandscape", true)
    var haptics by Bool("haptics", true)
    private val oldPos by Num("posPct", 45) // before version 2 both edges shared one position
    var posL: Int
        get() = prefs.getInt("posL", oldPos)
        set(v) = prefs.edit().putInt("posL", v).apply()
    var posR: Int
        get() = prefs.getInt("posR", oldPos)
        set(v) = prefs.edit().putInt("posR", v).apply()
    var barDp by Num("barDp", 4)
    var gapDp by Num("gapDp", 2)
    var swipeDp by Num("swipeDp", 22)
    /** Widens the touch area past the zone where Android listens for the back swipe. */
    var overBack by Bool("overBack", true)
    /** Draw the bar through the accessibility service, so permission questions in other apps still take taps. */
    /** When the bar was last found missing and put back, and why. */
    var barMended by Text("barMended", "")
    /** Draw the bar through accessibility. A new name since 2.23, so everyone starts with it off: some phones keep taking that window away. */
    var trustedBar by Bool("barThroughReach", false)
    var lens by Bool("lens", true)
    /** What the Lens button does, by the ids in [Lens.choices]. */
    var lensTap by Text("lensTap", "lens")
    var lensHold by Text("lensHold", "settings")
    var lensWidget by Num("lensWidget", 0)
    /** Set when the Google widget turned out to have no Lens button. */
    var lensNoWidget by Bool("lensNoWidget", false)
    /** Include files and folders whose name starts with a dot. */
    var dotFiles by Bool("dotFiles", false)
    /** "all" settings pages of the phone, or only the "common" ones. */
    var settingScope by Text("settingScope", "all")
    var barColor by Text("barColor", "accent")

    // Panel
    var side by Text("side", "swipe") // swipe, left, right, center
    var liftPct by Num("liftPct", 0)
    var widthPct by Num("widthPct", 92)
    var maxPct by Num("maxPct", 100)
    var fieldTop by Bool("fieldTop", false)
    var cols by Num("cols", 5)
    var iconDp by Num("iconDp", 48)
    var labels by Bool("labels", false)
    /** Empty space in the full screen layout, on the side away from the thumb and on the thumb's own side. */
    var farDp by Num("farDp", 80)
    var nearDp by Num("nearDp", 0)
    /** Give the search field, the keyboard and All apps the same padding. */
    var oneHand by Bool("oneHand", false)
    var airDp by Num("airDp", 5)
    var headings by Bool("headings", false)
    /** Leave pinned items out of the recent ones. */
    var noDoubles by Bool("noDoubles2", false)
    var keyDp by Num("keyDp", 50)
    /** "now": the keyboard shows when the panel opens, "tap": when the search field is touched. */
    var keysWhen by Text("keysWhen", "now")
    var showTools by Bool("showTools", false)
    var recordSound by Bool("recordSound", false)
    /** The level's own zero, in hundredths of a degree. */
    var levelX by Num("levelX", 0)
    var levelY by Num("levelY", 0)
    var showMissed by Bool("showMissed", true)
    var fieldSize by Text("fieldSize", "small")
    /** "always", or "typing": the field stays out of sight until something is typed. */
    var fieldShow by Text("fieldShow", "always")
    var iconsInside by Bool("iconsInside", true)
    var appsButton by Bool("appsButton", true)
    var gearButton by Bool("gearButton", true)
    /** Missed calls and events at the top of the screen instead of next to the apps. */
    var alertsTop by Bool("alertsTop", true)
    var showEvents by Bool("showEvents", true)
    var showReminders by Bool("showReminders", true)
    /** What sits under the line: "recent", "often" or "none". */
    var below: String
        get() = prefs.getString("below", null) ?: if (prefs.getBoolean("showOften", true)) "recent" else "none"
        set(v) = prefs.edit().putString("below", v).apply()
    /** Sizes of one section: "usual", "pin" or "recent". See [Fit.count] for what 0 means. */
    fun cols(section: String) = prefs.getInt("${section}Cols", cols)
    fun rows(section: String) = prefs.getInt("${section}Rows", when (section) { "usual", "tool" -> 1; "recent" -> 2; else -> 0 })
    fun items(section: String) = prefs.getInt("${section}Items", 0)
    fun setSize(section: String, what: String, n: Int) = prefs.edit().putInt(section + what, n).apply()
    /** Columns under All apps. */
    var gridCols: Int
        get() = prefs.getInt("gridCols", minOf(cols, 5))
        set(v) = prefs.edit().putInt("gridCols", v).apply()
    var usageHints by Num("usageHints", 0)
    var showPins by Bool("showPins", true)
    /** A row of what you usually open around this time. */
    var showNow by Bool("showNow", true)
    /** What to do with text you just copied: "auto" reads it when the panel opens, "tap" waits until you ask, "off". */
    var clipMode by Text("clipMode", "auto")
    /** When the copied text that was used or dismissed had been copied. */
    var clipDone: Long
        get() = prefs.getLong("ratesClip", 0L)
        set(v) = prefs.edit().putLong("ratesClip", v).apply()
    /** How far ahead the panel lists events and reminders, in hours. -1 is everything to come. */
    var aheadHours by Num("aheadHours", 24)
    var aheadMax by Num("aheadMax", 3)
    var showAllDay by Bool("showAllDay", true)
    /** Which events search finds: the next so many days, or [Agenda.FUTURE] or [Agenda.ALL]. */
    var eventDays by Num("eventDays", Agenda.FUTURE)
    /** Ids of calendars that stay out of the panel and search. */
    var offCalendars: Set<String>
        get() = strings("offCalendars").toSet()
        set(v) = prefs.edit().putString("offCalendars", JSONArray(v.toList()).toString()).apply()

    /** "full" covers the screen, "panel" is the sheet at the edge. */
    var layout by Text("layout", "full")
    var ownKeys by Bool("ownKeys", true)
    var fullPct by Num("fullPct", 80)
    var badges by Bool("badges", true)
    var usageRank by Bool("usageRank", true)
    var spotifyId by Text("spotifyId", "")
    var spotifyAt: Long
        get() = prefs.getLong("ratesSpotify", 0L)
        set(v) = prefs.edit().putLong("ratesSpotify", v).apply()

    // Theme
    var mode: String
        get() = prefs.getString("mode", null) ?: if (prefs.getBoolean("black", false)) "black" else "system"
        set(v) = prefs.edit().putString("mode", v).apply()
    var accent by Text("accent", "system")
    var radius by Num("radius", 28)
    var opaquePct by Num("opaquePct", 100)
    var blur by Bool("blur", false)
    var dimPct by Num("dimPct", 35)

    // Where typed actions go. Empty means ask the first time.
    var destRemind by Text("destRemind", "")
    var destEvent by Text("destEvent", "")
    var destNote by Text("destNote", "")
    var destClock by Text("destClock", "")

    // Currency
    var online by Bool("online", true)
    /** An amount is shown in each of these, in this order. Before version 2.7 there were two fixed places. */
    var currencies: List<String>
        get() = strings("currencies").ifEmpty {
            val home = prefs.getString("homeCurrency", null) ?: try { java.util.Currency.getInstance(java.util.Locale.getDefault()).currencyCode } catch (e: Exception) { "EUR" }
            listOf(home, prefs.getString("otherCurrency", null) ?: "USD").distinct()
        }
        set(v) = prefs.edit().putString("currencies", JSONArray(v.distinct()).toString()).apply()
    private var ratesRaw: String? = null
    private var ratesMap: Map<String, Double> = emptyMap()
    /** Units per euro, with the time they were published. */
    var rates: Map<String, Double>
        get() {
            val raw = prefs.getString("rates", null)
            if (raw != null && raw != ratesRaw) {
                ratesMap = try { JSONObject(raw).let { o -> o.keys().asSequence().associateWith { o.getDouble(it) } } } catch (e: Exception) { emptyMap() }
                ratesRaw = raw
            }
            return ratesMap
        }
        set(v) = prefs.edit().putString("rates", JSONObject(v).toString()).apply()
    var ratesAt: Long
        get() = prefs.getLong("ratesAt", 0L)
        set(v) = prefs.edit().putLong("ratesAt", v).apply()
    var heightDp by Num("heightDp", 170)
    var touchDp by Num("touchDp", 18)
    var opacityPct by Num("opacityPct", 45)
    var keepRecent by Bool("keepRecent", true)
    private var nextReminder by Num("nextReminder", 1)

    private inner class Bool(val k: String, val d: Boolean) {
        operator fun getValue(t: Any?, p: kotlin.reflect.KProperty<*>) = prefs.getBoolean(k, d)
        operator fun setValue(t: Any?, p: kotlin.reflect.KProperty<*>, v: Boolean) = prefs.edit().putBoolean(k, v).apply()
    }

    private inner class Num(val k: String, val d: Int) {
        operator fun getValue(t: Any?, p: kotlin.reflect.KProperty<*>) = prefs.getInt(k, d)
        operator fun setValue(t: Any?, p: kotlin.reflect.KProperty<*>, v: Int) = prefs.edit().putInt(k, v).apply()
    }

    private inner class Text(val k: String, val d: String) {
        operator fun getValue(t: Any?, p: kotlin.reflect.KProperty<*>): String = prefs.getString(k, d) ?: d
        operator fun setValue(t: Any?, p: kotlin.reflect.KProperty<*>, v: String) = prefs.edit().putString(k, v).apply()
    }

    /** An [EdgeAction] name, or "item:" and the key of an app or shortcut. */
    fun gesture(dir: String): String {
        val saved = prefs.getString("g_$dir", null)
        if (saved != null && (saved.startsWith("item:") || EdgeAction.values().any { it.name == saved })) return saved
        return when (dir) { "in", "tap" -> "PANEL"; "up" -> "SEARCH"; "down" -> "FIRST_PIN"; else -> "NONE" }
    }

    fun setGesture(dir: String, a: String) = prefs.edit().putString("g_$dir", a).apply()

    /** Result types switched off in search: [Kind] names plus TOOLS, ACTIONS and CURRENCY. */
    var offTypes: Set<String>
        get() = strings("offTypes").toSet()
        set(v) = prefs.edit().putString("offTypes", JSONArray(v.toList()).toString()).apply()
    /** Apps whose shortcuts stay out of search. */
    var offShortcuts: Set<String>
        get() = strings("offShortcuts").toSet()
        set(v) = prefs.edit().putString("offShortcuts", JSONArray(v.toList()).toString()).apply()
    /** Which contacts show: "all", "starred" or "chosen". */
    var contactMode by Text("contactMode", "all")
    /** People and settings pages that show although the general rule leaves them out. */
    var picked: Set<String>
        get() = strings("pickedContacts").toSet()
        set(v) = prefs.edit().putString("pickedContacts", JSONArray(v.toList()).toString()).apply()
    var contactTap by Text("contactTap", "card")
    var contactCall by Text("contactCall", "call")
    var contactMessage by Text("contactMessage", "sms")

    /** One person's own choice for "tap", "call" or "message"; empty follows the general setting. */
    fun contactChoice(key: String, what: String): String = people().optJSONObject(key)?.optString(what) ?: ""
    fun setContactChoice(key: String, what: String, v: String) {
        val all = people()
        all.put(key, (all.optJSONObject(key) ?: JSONObject()).put(what, v))
        prefs.edit().putString("people", all.toString()).apply()
    }
    private fun people() = json("people")

    /** Kinds of file left out of search, and the oldest file to include in days (0 for no limit). */
    var offFileKinds: Set<String>
        get() = strings("offFileKinds").toSet()
        set(v) = prefs.edit().putString("offFileKinds", JSONArray(v.toList()).toString()).apply()
    var fileDays by Num("fileDays", 0)

    /** Folders left out of file search, such as "DCIM/". */
    var offFolders: Set<String>
        get() = if (prefs.contains("offFolders")) strings("offFolders").toSet() else setOf("DCIM/")
        set(v) = prefs.edit().putString("offFolders", JSONArray(v.toList()).toString()).apply()

    // Pins and hidden items
    var pins: List<String>
        get() = strings("pins")
        set(v) = prefs.edit().putString("pins", JSONArray(v).toString()).apply()
    /** Events and missed calls taken off the panel. They stay in search and in their own apps. The newest few hundred are kept. */
    var dismissed: Set<String>
        get() = strings("dismissed").toSet()
        set(v) = prefs.edit().putString("dismissed", JSONArray(v.toList().takeLast(300)).toString()).apply()
    fun dismiss(key: String) { dismissed = (strings("dismissed") - key + key).toSet() }

    // Clipboard
    /** Text that was on the clipboard when the panel opened, newest first. Pinned ones stay through "Clear all". */
    var clips: List<Clip>
        get() = try {
            val a = JSONArray(clipFile.readText())
            (0 until a.length()).map { a.getJSONObject(it) }.map { Clip(it.getString("t"), it.getLong("at"), it.optBoolean("pin")) }
        } catch (e: Exception) {
            emptyList()
        }
        set(v) {
            var loose = 0
            val a = JSONArray()
            v.filter { it.pin || ++loose <= 50 }.forEach { a.put(JSONObject().put("t", it.text).put("at", it.at).put("pin", it.pin)) }
            try { clipFile.writeText(a.toString()) } catch (e: java.io.IOException) { android.util.Log.w("Edgewise", "Clipboard not saved", e) }
        }
    /** Outside the settings, in the folder Android never backs up or moves to a new phone. */
    private val clipFile = java.io.File(ctx.noBackupFilesDir, "clips.json")
    fun addClip(text: String, at: Long) { val old = clips; clips = listOf(Clip(text, at, old.any { it.text == text && it.pin })) + old.filter { it.text != text } }
    /** When the last text that went into the list had been copied, so it is read only once. */
    var clipLogged: Long
        get() = prefs.getLong("clipLogged", 0L)
        set(v) = prefs.edit().putLong("clipLogged", v).apply()
    var keepClips by Bool("keepClips", true)
    var clipShots by Bool("clipShots", true)
    var clipButton by Bool("clipButton", true)
    /** Screenshots taken out of the list. The pictures themselves stay. */
    var shotsGone: Set<String>
        get() = strings("shotsGone").toSet()
        set(v) = prefs.edit().putString("shotsGone", JSONArray(v.toList().takeLast(200)).toString()).apply()
    var shotsPinned: List<String>
        get() = strings("shotsPinned")
        set(v) = prefs.edit().putString("shotsPinned", JSONArray(v).toString()).apply()
    /** "Clear all" hides screenshots taken before this. */
    var shotsClearedAt: Long
        get() = prefs.getLong("shotsClearedAt", 0L)
        set(v) = prefs.edit().putLong("shotsClearedAt", v).apply()
    var hidden: Set<String>
        get() = strings("hidden").toSet()
        set(v) = prefs.edit().putString("hidden", JSONArray(v.toList()).toString()).apply()

    private fun strings(k: String): List<String> = try {
        val a = JSONArray(prefs.getString(k, "[]"))
        (0 until a.length()).map { a.getString(it) }
    } catch (e: Exception) {
        emptyList()
    }

    // Aliases: word -> item or engine key. Called triggers in saved data since 1.1.
    var aliases: Map<String, String>
        get() = try {
            val o = JSONObject(prefs.getString("triggers", "{}") ?: "{}")
            o.keys().asSequence().associateWith { o.getString(it) }
        } catch (e: Exception) {
            emptyMap()
        }
        set(v) = prefs.edit().putString("triggers", JSONObject(v).toString()).apply()

    /** Null until the user changes the selection, so new defaults can still reach them. */
    var engines: Set<String>?
        get() = if (prefs.contains("engines")) strings("engines").toSet() else null
        set(v) = prefs.edit().putString("engines", JSONArray((v ?: emptySet()).toList()).toString()).apply()

    var recent: List<String>
        get() = if (keepRecent) strings("recent") else emptyList()
        set(v) = prefs.edit().putString("recent", JSONArray(v.take(8)).toString()).apply()

    // Notes, reminders, bookmarks
    var notes: List<Note>
        get() = objects("notes") { Note(it.getString("id"), it.getString("text")) }
        set(v) = save("notes", v) { JSONObject().put("id", it.id).put("text", it.text) }
    var reminders: List<Reminder>
        get() = objects("reminders") { Reminder(it.getInt("id"), it.getString("text"), it.getLong("at"), it.optString("repeat")) }
        set(v) = save("reminders", v) { JSONObject().put("id", it.id).put("text", it.text).put("at", it.at).put("repeat", it.repeat) }
    var bookmarks: List<Pair<String, String>>
        get() = objects("bookmarks") { it.getString("n") to it.getString("u") }
        set(v) = save("bookmarks", v) { JSONObject().put("n", it.first).put("u", it.second) }

    fun newReminder(text: String, at: Long, repeat: String = ""): Reminder {
        val r = Reminder(nextReminder, text, at, repeat)
        nextReminder = nextReminder + 1
        reminders = reminders + r
        return r
    }

    private fun <T> objects(k: String, read: (JSONObject) -> T): List<T> = try {
        val a = JSONArray(prefs.getString(k, "[]"))
        (0 until a.length()).map { read(a.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun <T> save(k: String, v: List<T>, write: (T) -> JSONObject) {
        val a = JSONArray()
        v.forEach { a.put(write(it)) }
        prefs.edit().putString(k, a.toString()).apply()
    }

    // Backup
    fun export(): String {
        val o = JSONObject()
        for ((k, v) in prefs.all) if (!k.startsWith("rates") && k != "lensWidget" && k != "clips") o.put(k, v)
        return JSONObject().put("app", "edgewise").put("format", 1).put("data", o).toString(1)
    }

    /** Replaces everything, or changes nothing if the file isn't an Edgewise backup. */
    fun import(text: String): Boolean {
        val data = try {
            val o = JSONObject(text)
            if (o.optString("app") != "edgewise") return false
            o.getJSONObject("data")
        } catch (e: Exception) {
            return false
        }
        val e = prefs.edit().clear()
        for (k in data.keys()) when (val v = data.get(k)) {
            is Boolean -> e.putBoolean(k, v)
            is Int -> e.putInt(k, v)
            is String -> e.putString(k, v)
        }
        e.apply()
        usage = json("usage")
        learned = json("learned")
        return true
    }

    // Links
    var links: List<Link>
        get() = try {
            val a = JSONArray(prefs.getString("links", "[]"))
            (0 until a.length()).map { a.getJSONObject(it) }.map { Link(it.getString("id"), it.getString("name"), it.getString("url")) }
        } catch (e: Exception) {
            emptyList()
        }
        set(v) {
            val a = JSONArray()
            v.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("url", it.url)) }
            prefs.edit().putString("links", a.toString()).apply()
        }

    // Learning
    private var usage = json("usage")
    private var learned = json("learned")
    private fun json(k: String) = try { JSONObject(prefs.getString(k, "{}") ?: "{}") } catch (e: Exception) { JSONObject() }

    fun uses(key: String, now: Long = System.currentTimeMillis()): Double {
        val o = usage.optJSONObject(key) ?: return 0.0
        return Search.decay(o.optDouble("n", 0.0), now - o.optLong("t"))
    }

    fun mostUsed(): List<String> {
        val now = System.currentTimeMillis()
        return usage.keys().asSequence().toList().map { it to uses(it, now) }.filter { it.second > 0.05 }
            .sortedByDescending { it.second }.map { it.first }
    }

    /** Keys opened through Edgewise, with when. */
    fun opened(): Map<String, Long> = usage.keys().asSequence().associateWith { usage.optJSONObject(it)?.optLong("t") ?: 0L }

    /** How much to favour each item for these words, looked up once per search. */
    fun learned(q: String): (String) -> Double {
        val o = learned.optJSONObject(q) ?: return { 0.0 }
        var total = 0
        for (k in o.keys()) total += o.optInt(k)
        return { Search.learnedBoost(o.optInt(it), total) }
    }

    fun record(key: String, q: String) {
        val now = System.currentTimeMillis()
        usage.put(key, JSONObject().put("n", uses(key, now) + 1).put("t", now))
        if (q.isNotEmpty()) {
            if (learned.length() > 600) learned.keys().asSequence().take(200).toList().forEach { learned.remove(it) }
            val o = learned.optJSONObject(q) ?: JSONObject()
            learned.put(q, o.put(key, o.optInt(key) + 1))
        }
        prefs.edit().putString("usage", usage.toString()).putString("learned", learned.toString()).apply()
    }

    fun forgetHabits() {
        usage.keys().asSequence().toList().forEach { usage.remove(it) }
        learned.keys().asSequence().toList().forEach { learned.remove(it) }
        prefs.edit().remove("usage").remove("learned").remove("recent").apply()
    }
}

class Clip(val text: String, val at: Long, val pin: Boolean)
