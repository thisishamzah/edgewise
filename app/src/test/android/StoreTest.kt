package app.edgewise
import android.content.*
class FakePrefs : SharedPreferences {
    val m = LinkedHashMap<String, Any?>()
    override fun getAll(): MutableMap<String, *> = m
    override fun getString(k: String, d: String?) = m[k] as String? ?: d
    override fun getStringSet(k: String, d: MutableSet<String>?) = d
    override fun getInt(k: String, d: Int) = m[k] as Int? ?: d
    override fun getLong(k: String, d: Long) = m[k] as Long? ?: d
    override fun getFloat(k: String, d: Float) = d
    override fun getBoolean(k: String, d: Boolean) = m[k] as Boolean? ?: d
    override fun contains(k: String) = k in m
    override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener) {}
    override fun edit() = object : SharedPreferences.Editor {
        val p = LinkedHashMap<String, Any?>(); val gone = HashSet<String>(); var clr = false
        override fun putString(k: String, v: String?) = apply { p[k] = v }
        override fun putStringSet(k: String, v: MutableSet<String>?) = this
        override fun putInt(k: String, v: Int) = apply { p[k] = v }
        override fun putLong(k: String, v: Long) = apply { p[k] = v }
        override fun putFloat(k: String, v: Float) = this
        override fun putBoolean(k: String, v: Boolean) = apply { p[k] = v }
        override fun remove(k: String) = apply { gone += k }
        override fun clear() = apply { clr = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() { if (clr) m.clear(); m -= gone; m += p }
    }
}
class Ctx : ContextWrapper(null) { lateinit var p: FakePrefs; override fun getSharedPreferences(n: String, mode: Int): SharedPreferences = p }
fun store(): Store {
    val u = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
    val c = u.javaClass.getMethod("allocateInstance", Class::class.java).invoke(u, Ctx::class.java) as Ctx
    c.p = FakePrefs(); return Store(c)
}
fun must(n: String, ok: Boolean) { println((if (ok) "ok    " else "FAIL  ") + n) }
fun main() {
    val a = store()
    a.pins = listOf("app:x/y#0", "ca:k|call"); a.posR = 70; a.mode = "black"; a.notes = listOf(Note("1", "Buy \"milk\"\nénd")); a.links = listOf(Link("l", "bol", "https://b/%s"))
    a.aliases = mapOf("w" to "app:x/y#0"); a.engines = setOf("Google"); a.bookmarks = listOf("B" to "https://b"); a.recent = listOf("q"); a.hidden = setOf("h")
    val r = a.newReminder("Pay", 1797500000000L); val r2 = a.newReminder("Two", 5L); a.record("app:x/y#0", "sp"); a.record("app:x/y#0", "sp")
    a.setGesture("in", "item:app:x/y#0"); a.offFolders = setOf("Download/a/"); a.offTypes = setOf("FILE"); a.rates = mapOf("USD" to 1.25); a.ratesAt = 99L
    must("reminder ids differ", r.id != r2.id)
    val b = store(); b.pins = listOf("old"); b.keepRecent = false
    must("restore accepted", b.import(a.export()))
    must("all values equal", a.prefs.all.filterKeys { !it.startsWith("rates") } == b.prefs.all)
    must("typed reads", b.pins == a.pins && b.posR == 70 && b.mode == "black" && b.notes == a.notes && b.links == a.links && b.aliases == a.aliases && b.engines == a.engines &&
        b.bookmarks == a.bookmarks && b.recent == a.recent && b.hidden == a.hidden && b.reminders == a.reminders && b.gesture("in") == "item:app:x/y#0" && b.offFolders == a.offFolders && b.offTypes == a.offTypes)
    must("habits reloaded in memory", b.mostUsed() == listOf("app:x/y#0") && b.learned("sp", "app:x/y#0") > 0)
    must("new ids continue after restore", b.newReminder("n", 1).id !in listOf(r.id, r2.id))
    val before = LinkedHashMap(b.prefs.all)
    for (bad in listOf("", "hello", "{}", "[]", "{\"app\":\"other\",\"data\":{}}", "{\"app\":\"edgewise\"}")) must("rejects '$bad' untouched", !b.import(bad) && b.prefs.all == before)
    b.forgetHabits(); must("forget clears habits and recents, keeps pins", b.mostUsed().isEmpty() && b.recent.isEmpty() && b.pins == a.pins)
    must("rates kept out of backup", !a.export().contains("1.25") && a.rates["USD"] == 1.25 && a.ratesAt == 99L)
    // Data written by version 1.1
    val old = store(); old.prefs.edit().putInt("posPct", 30).putBoolean("black", true).putString("g_up", "FINDER").putString("g_in", "junk").putString("triggers", "{\"b\":\"k\"}").putString("reminders", "[{\"id\":3,\"text\":\"t\",\"at\":5}]").apply()
    must("1.1 settings carry over", old.posL == 30 && old.posR == 30 && old.mode == "black" && old.gesture("up") == "FINDER" && old.gesture("in") == "PANEL" && old.gesture("hold") == "NONE" && old.aliases == mapOf("b" to "k") && old.reminders == listOf(Reminder(3, "t", 5L)))
    must("DCIM skipped by default", old.offFolders == setOf("DCIM/")); old.offFolders = emptySet(); must("can search every folder", old.offFolders.isEmpty())
    val c = store(); c.setContactChoice("contact:a", "call", "call:612"); c.setContactChoice("contact:a", "tap", "message"); c.setContactChoice("contact:b", "tap", "call"); c.setContactChoice("contact:a", "call", "")
    must("per-person choices", c.contactChoice("contact:a", "tap") == "message" && c.contactChoice("contact:a", "call") == "" && c.contactChoice("contact:b", "tap") == "call" && c.contactChoice("contact:z", "tap") == "")
    must("engines default is null when unset", store().engines == null); b.engines = emptySet(); must("no engines stays none", b.engines == emptySet<String>())
}
