package app.edgewise
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import sim.Sim
var problems = LinkedHashMap<String, String>()
var presses = 0
fun guard(where: String, f: () -> Unit) { try { f() } catch (e: Throwable) {
    var t: Throwable = e; while (t.cause != null) t = t.cause!!
    val at = t.stackTrace.filter { it.className.startsWith("app.edgewise") && !it.className.contains("Drive") }.take(3).joinToString(" < ") { "${it.fileName}:${it.lineNumber}" }
    problems.getOrPut("$t @ $at") { where } } }
fun pump() { var n = 0; var idle = 0; while (n < 4000 && idle < 25) { val r = Sim.queue.poll(); if (r == null) { Thread.sleep(8); idle++ } else { idle = 0; n++; guard("queued") { r.run() } } } }
fun quick() { var n = 0; while (n++ < 400) { val r = Sim.queue.poll() ?: break; guard("queued") { r.run() } } }
fun all(v: Any?, out: MutableList<View> = ArrayList()): List<View> { if (v is View) { out += v; if (v is ViewGroup) for (i in 0 until v.childCount) all(v.getChildAt(i), out) }; return out }
fun root(a: Any) = Sim.s(a)["root"]
fun create(a: Activity) { var c: Class<*>? = a.javaClass; while (c != null) { val m = c.declaredMethods.firstOrNull { it.name == "onCreate" && it.parameterTypes.size == 1 }; if (m != null) { m.isAccessible = true; m.invoke(a, null); return }; c = c.superclass } }
fun life(a: Activity, n: String) { var c: Class<*>? = a.javaClass; while (c != null) { val m = c.declaredMethods.firstOrNull { it.name == n && it.parameterTypes.size == 0 }; if (m != null) { m.isAccessible = true; m.invoke(a); return }; c = c.superclass } }
fun press(v: View, where: String) {
    val z = Sim.s(v); presses++
    (z["setOnClickListener"] as? View.OnClickListener)?.let { l -> guard("$where tap") { l.onClick(v) } }
    (z["setOnLongClickListener"] as? View.OnLongClickListener)?.let { l -> guard("$where hold") { l.onLongClick(v) } }
    (z["setOnCheckedChangeListener"] as? android.widget.CompoundButton.OnCheckedChangeListener)?.let { l -> guard("$where on") { l.onCheckedChanged(v as android.widget.CompoundButton, true); l.onCheckedChanged(v, false) ; l.onCheckedChanged(v, true) } }
    (z["setOnSeekBarChangeListener"] as? android.widget.SeekBar.OnSeekBarChangeListener)?.let { l -> guard("$where slide") { l.onProgressChanged(v as android.widget.SeekBar, 3, true); l.onStopTrackingTouch(v) } }
    (z["setOnTouchListener"] as? View.OnTouchListener)?.let { l -> guard("$where touch") { l.onTouch(v, Sim.fresh(android.view.MotionEvent::class.java) as android.view.MotionEvent) } }
}
/** Opens every dialog a press produced and presses everything in it, two levels deep. */
fun dialogs(where: String, depth: Int = 0) { val ds = ArrayList(Sim.dialogs); Sim.dialogs.clear(); for (d in ds) {
    val z = Sim.s(d); for (v in all(z["view"]).take(40)) { press(v, "$where dialog"); quick() }
    for (b in listOf("setPositiveButton", "setNeutralButton")) (z[b] as? android.content.DialogInterface.OnClickListener)?.let { l -> guard("$where dialog $b") { l.onClick(d as android.content.DialogInterface, -1) } }
    for (b in listOf("b-1")) (z[b] as? View)?.let { press(it, "$where dialog save") }
    guard("dismiss") { (d as android.app.Dialog).dismiss() }; quick() }
    if (depth < 2 && Sim.dialogs.isNotEmpty()) dialogs(where, depth + 1) else Sim.dialogs.clear() }
fun exercise(make: () -> Activity, where: String, max: Int = 70) {
    var a = make(); var n = 0; var views = all(root(a)).filter { v -> Sim.s(v).keys.any { it.startsWith("setOn") && it.endsWith("Listener") && it != "setOnApplyWindowInsetsListener" } }
    val total = minOf(views.size, max)
    while (n < total) { views = all(root(a)).filter { v -> Sim.s(v).keys.any { it.startsWith("setOn") && it.endsWith("Listener") && it != "setOnApplyWindowInsetsListener" } }
        if (n >= views.size) break; press(views[n], "$where #$n"); quick(); dialogs("$where #$n"); n++ }
}
/** Waits until everything the index was asked to load has been loaded and handed over. */
fun settle(ix: Index) { val f = Index::class.java.getDeclaredField("worker"); f.isAccessible = true; (f.get(ix) as java.util.concurrent.ExecutorService).submit { }.get(); pump() }
fun main(args: Array<String>) {
    val day = 86_400_000L; val t0 = System.currentTimeMillis()
    fun utc(inDays: Int) = (t0 / day + inDays) * day
    fun ev(id: Long, t: String, at: Long, len: Long?, allDay: Int = 0, cal: Long = 1, every: Int = 0) { Sim.cal.add(arrayOf(id, t, at, if (len == null) null else at + len, allDay, "Room", cal, every)) }
    ev(1, "Standup", t0 - 100 * day + 3_600_000, null, every = 1); ev(2, "Dentist", t0 + 2 * day, 3_600_000); ev(3, "Conference", t0 + 20 * day, day); ev(4, "Wedding", t0 + 800 * day, day); ev(5, "Old trip", t0 - 900 * day, day); ev(6, "Last week", t0 - 7 * day, 3_600_000)
    ev(7, "Birthday Sara", utc(1), day, 1); ev(8, "King's Day", utc(130), day, 1, 2); ev(9, "Old course", t0 - 1500 * day, null); ev(10, " ", t0, 1000)
    Sim.calendarOn()
    val app = App(); Sim.app = app
    guard("App.onCreate") { app.onCreate() }; Thread.setDefaultUncaughtExceptionHandler { t, e -> println("UNCAUGHT on ${t.name}"); e.stackTrace.take(12).forEach { println("   $it") }; println(e); if (t.name == "main") System.exit(2) }; problems.forEach { println(it) }; pump()
    println("indexed: " + app.index.items.groupingBy { it.kind }.eachCount())
    val st = app.store
    fun panel(text: String? = null, go: Boolean = false, left: Boolean = false): PanelActivity { val p = PanelActivity(); val i = Intent().putExtra("left", left).putExtra("type", true); if (text != null) i.putExtra("text", text); if (go) i.putExtra("go", true); Sim.s(p)["intent"] = i; guard("panel '$text'") { create(p) }; quick(); return p }
    for (layout in listOf("full", "panel")) for (top in listOf(false, true)) for (keys in listOf(true, false)) { st.layout = layout; st.fieldTop = top; st.ownKeys = keys
        val p = panel(); val f = all(root(p)).filterIsInstance<android.widget.EditText>().first()
        for (q in listOf("a", "spo", "chat 1", "remind me to pay rent at 9pm", "remind me to call", "timer 10 min", "alarm 7", "note x", "0612345678", "112", "100 eur to pkr", "12*3", "10 km in miles", "#ff8800", "yt cats", "call v1-3", "message v1-3: hi", "whatsapp v1-3: hi", "navigate to x", "play y on spotify", "dentist friday 14:00", "wifi", "🙂", "İ friday 21:00", "add event a tomorrow 13:00-14:00", "www.x.nl", "")) guard("type '$q'") { f.setText(q); quick() }
        println("$layout top=$top keys=$keys views=${all(root(p)).size} keysShown=${all(root(p)).any { it is Keys }}")
    }
    st.fieldTop = false; st.ownKeys = true; st.layout = "full"
    st.pins = app.index.items.take(7).map { it.key }; st.recent = listOf("fil", "x"); for (i in app.index.items.take(12)) st.record(i.key, "a")
    for (t in listOf(null, "a", "v1-3", "0612345678", "remind me to pay rent at 9pm", "remind me to call", "note hello", "timer 5", "add event x tomorrow 10:00", "100 eur to pkr")) exercise({ panel(t) }, "panel '$t'", 60)
    for (t in listOf("remind me to pay rent at 9pm", "note hello", "timer 5", "alarm 7", "call v1-3", "0612345678", "remind me to call")) { guard("go '$t'") { panel(t, go = true) }; dialogs("go '$t'") }
    fun page(n: String, arg: String? = null, key: String? = null): PageActivity { val p = PageActivity(); val i = Intent().putExtra("page", n); if (arg != null) i.putExtra("arg", arg); if (key != null) i.putExtra("key", key); i.putExtra("find", "Length"); Sim.s(p)["intent"] = i; guard("page $n") { create(p); life(p, "onResume") }; quick(); return p }
    val contact = app.index.items.first { it.kind == Kind.CONTACT }.key
    val pages = listOf("bar" to null, "barlook" to null, "touch" to null, "gestures" to null, "layout" to null, "shows" to null, "field" to null, "icons" to null, "theme" to null, "search" to null, "folders" to null, "folders" to "v1-relative_path/", "apps" to null, "app" to "com.spotify.music", "app" to "com.x.app3", "aliases" to null, "engines" to null, "actions" to null, "money" to null,
        "kept" to null, "spotify" to null, "people" to null, "person" to contact, "files" to null, "phone" to null, "lens" to null, "calendar" to null, "calls" to null, "sizes" to null, "tools" to null, "choose" to "TOOL", "currencies" to null, "choose" to "EVENT", "choose" to "CONTACT", "choose" to "SETTING", "app" to "com.samsung.android.calendar", "app" to "com.samsung.android.app.contacts", "app" to "com.sec.android.app.myfiles", "app" to "com.samsung.android.dialer", "app" to "com.android.settings", "app" to "com.google.android.googlequicksearchbox", "choose" to "SHORTCUT", "choose" to "FILE", "choose" to "LIBRARY", "choose" to "APP", "new" to null, "new" to "com.x.app3", "perms" to null, "data" to null, "help" to null)
    for (round in 1..2) { if (round == 2) { Sim.deny.addAll(listOf("perm", "files", "overlay")); app.index.refresh(true); pump() }
        for ((n, a) in pages) exercise({ page(n, a) }, "page $n${if (a == null) "" else "/$a"}${if (round == 2) " without permissions" else ""}") }
    Sim.deny.clear(); st.links = listOf(Link("1", "Album", "https://open.spotify.com/album/1"), Link("2", "Find", "https://x.nl/?q=%s"), Link("3", "Tea", "do:timer 5 min tea"), Link("4", "Scr", "intent:#Intent;end")); st.notes = listOf(Note("n", "Note")); st.reminders = listOf(Reminder(1, "R", System.currentTimeMillis() + 9999999, "FREQ=DAILY")); st.aliases = mapOf("b" to st.pins[0]); st.offShortcuts = emptySet(); st.offTypes = emptySet(); st.hidden = emptySet(); app.index.refresh(true); pump()
    for ((n, a) in listOf("kept" to null, "aliases" to null, "engines" to null, "app" to "com.spotify.music")) exercise({ page(n, a) }, "page $n with data")
    fun main(): MainActivity { val m = MainActivity(); Sim.s(m)["intent"] = Intent(); guard("main") { create(m); life(m, "onResume") }; quick(); return m }
    exercise({ main() }, "main")
    for (q in listOf("a", "colour", "spotify", "zzzz", "")) guard("settings search '$q'") { val m = main(); all(root(m)).filterIsInstance<android.widget.EditText>().first().setText(q); quick(); println("settings search '$q': ${all(root(m)).count { Sim.s(it).containsKey("setOnClickListener") }} rows") }
    for (e in listOf("note" to "n", "reminder" to "1", "linkUrl" to "https://a.nl")) guard("main ${e.first}") { val m = MainActivity(); Sim.s(m)["intent"] = Intent().putExtra(e.first, e.second); create(m); life(m, "onResume"); dialogs("main ${e.first}") }
    for (w in listOf("widget", "camera", "photo")) guard("lens $w") { val l = LensActivity(); Sim.s(l)["intent"] = Intent().putExtra("way", w); create(l); pump() }
    guard("edge service") { st.edgeOn = true; st.left = true; st.right = true; val s = EdgeService(); s.onCreate(); s.onStartCommand(null, 0, 1); EdgeService.placing = true; EdgeService.placing = false; EdgeService.recolour(); EdgeService.sync(app); s.onDestroy() }
    guard("bar touches") {
        val acts = mapOf("tap" to "BACK", "in" to "HOME", "up" to "RECENTS", "down" to "NOTIFICATIONS", "hold" to "QUICK_SETTINGS", "tap2" to "SCREENSHOT", "press" to "LOCK")
        fun label(d: String) = EdgeAction.valueOf(acts.getValue(d)).label
        for (left in listOf(true, false)) { st.left = left; st.right = !left; st.hideLandscape = false
            val svc = EdgeService(); svc.onCreate(); Sim.windows.clear(); svc.onStartCommand(null, 0, 1); val bar = Sim.windows.last() as View
            var time = 10_000L
            fun send(a: Int, inward: Float, dy: Float, after: Long) { time += after; val e = Sim.fresh(android.view.MotionEvent::class.java) as android.view.MotionEvent; val z = Sim.s(e); z["getActionMasked"] = a; z["getX"] = if (left) inward else 900f - inward; z["getRawX"] = if (left) inward else 1080f - inward; z["getRawY"] = 1000f + dy; z["getEventTime"] = time; bar.onTouchEvent(e) }
            fun expect(what: String, want: String?, others: List<String> = emptyList(), f: () -> Unit) { for ((k, v) in acts) st.setGesture(k, if (k in others || k == want || others.isEmpty() && k in listOf("tap", "in", "up", "down")) v else "NONE")
                Sim.toasts.clear(); Sim.queue.clear(); time += 5000; f(); quick(); val got = Sim.toasts.map { it.substringAfter("to use ") }
                if (got == listOfNotNull(want?.let { label(it) })) println("bar ok    $what (${if (left) "left" else "right"})") else problems["bar $what left=$left: wanted ${want?.let { label(it) }}, got $got"] = "bar" }
            expect("tap", "tap") { send(0, 12f, 0f, 0); send(1, 12f, 0f, 80) }
            expect("tap with a small wobble", "tap") { send(0, 12f, 0f, 0); send(2, 20f, 6f, 30); send(1, 20f, 6f, 40) }
            expect("tap too far in", null) { send(0, 110f, 0f, 0); send(1, 110f, 0f, 80) }
            expect("swipe in", "in") { send(0, 12f, 0f, 0); for (i in 1..6) send(2, 12f + i * 25, 3f, 16); send(1, 170f, 3f, 16) }
            expect("swipe up", "up") { send(0, 12f, 0f, 0); for (i in 1..6) send(2, 12f + i * 15, i * -25f, 16); send(1, 100f, -150f, 16) }
            expect("swipe down", "down") { send(0, 12f, 0f, 0); for (i in 1..6) send(2, 12f + i * 15, i * 25f, 16); send(1, 100f, 150f, 16) }
            expect("short flick", "in") { send(0, 12f, 0f, 0); send(2, 60f, 2f, 16); send(1, 60f, 2f, 10) }
            expect("swipe taken over by the home screen", "in") { send(0, 12f, 0f, 0); send(2, 55f, 2f, 16); send(3, 55f, 2f, 10) }
            expect("touch taken over without moving", null) { send(0, 12f, 0f, 0); send(3, 12f, 0f, 30) }
            expect("swipe then cancelled fires once", "in") { send(0, 12f, 0f, 0); for (i in 1..6) send(2, 12f + i * 25, 3f, 16); send(3, 170f, 3f, 16) }
            expect("double tap", "tap2", listOf("tap", "tap2")) { send(0, 12f, 0f, 0); send(1, 12f, 0f, 60); send(0, 12f, 0f, 90); send(1, 12f, 0f, 60) }
            expect("single tap while double tap is set", "tap", listOf("tap", "tap2")) { send(0, 12f, 0f, 0); send(1, 12f, 0f, 60); quick() }
            expect("press and hold", "press", listOf("tap", "press")) { send(0, 12f, 0f, 0); quick(); send(1, 12f, 0f, 600) }
            expect("swipe and hold", "hold", listOf("in", "hold")) { send(0, 12f, 0f, 0); for (i in 1..6) send(2, 12f + i * 25, 3f, 16); quick(); send(1, 170f, 3f, 600) }
            expect("swipe without holding", "in", listOf("in", "hold")) { send(0, 12f, 0f, 0); for (i in 1..6) send(2, 12f + i * 25, 3f, 16); send(1, 170f, 3f, 20) }
            svc.onDestroy() }
        st.setGesture("tap", "PANEL"); st.setGesture("in", "PANEL")
    }
    if (System.getProperty("audit") == "old") guard("old audit") {
        settle(app.index); st.offTypes = setOf("ACTIONS"); st.links = listOf(Link("loop", "timer 5 min tea", "do:timer 5 min tea")); app.index.refreshLinks(); settle(app.index)
        val p = panel("timer 5 min tea"); try { PanelActivity::class.java.getDeclaredMethod("go").apply { isAccessible = true }.invoke(p); println("phrase: no crash") } catch (e: Throwable) { var t: Throwable = e; while (t.cause != null) t = t.cause!!; println("phrase crash: ${t.javaClass.simpleName}") }
        Sim.ops.clear(); panel(); settle(app.index); println("work for one panel opening: " + Sim.ops)
        Sim.ops.clear(); main(); settle(app.index); println("work for opening settings: " + Sim.ops)
        Sim.ops.clear(); repeat(5) { (Sim.launcherCallback as android.content.pm.LauncherApps.Callback).onPackageChanged("a", Sim.single(android.os.UserHandle::class.java) as android.os.UserHandle) }; settle(app.index); println("work for 5 app updates: " + Sim.ops)
        System.exit(0)
    }
    guard("copied, usual and trips") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("new ok $what") else problems["new $what: wanted $w got $got"] = "new" }
        fun titles(p: PanelActivity) = all(root(p)).mapNotNull { Sim.s(it)["cd"]?.toString() }
        fun texts(p: PanelActivity) = all(root(p)).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        st.offTypes = emptySet(); st.hidden = emptySet(); st.layout = "full"; st.fieldTop = false; st.pins = emptyList(); st.showPins = true; st.showNow = true; st.showTools = false; st.headings = true; st.noDoubles = false; st.keysWhen = "now"; st.airDp = 5; st.keyDp = 50; st.farDp = 0; st.nearDp = 0; st.oneHand = false; st.below = "recent"; st.cols = 4; st.clipMode = "auto"; st.recent = emptyList()
        st.prefs.edit().apply { for (s in listOf("usual", "pin", "recent")) for (k in listOf("Cols", "Rows", "Items")) remove(s + k) }.apply()
        fun copy(t: String) { Sim.clip = t; Sim.clipAt = System.currentTimeMillis() - 1000 - Sim.clipReads; Sim.clipSecret = false; Sim.clipLabel = "x"; Sim.clipReads = 0 }
        copy("Call 06-87654321 please"); var p = panel(); want("copied number", titles(p).any { it.startsWith("Call 06-87654321") }, true); want("read once", Sim.clipReads, 1); p = panel(); want("not read again", Sim.clipReads, 1); want("still offered", "Copied" in texts(p), true)
        press(all(root(p)).first { Sim.s(it)["cd"] == "Dismiss copied text" }, "dismiss"); want("dismissed", "Copied" in texts(p), false); want("stays dismissed", "Copied" in texts(panel()), false)
        copy("Coolsingel 40, 3011 AD Rotterdam"); p = panel(); Sim.opened.clear(); val b = all(root(p)).first { Sim.s(it)["cd"]?.toString()?.startsWith("Public transport to") == true }; (Sim.s(b)["setOnClickListener"] as View.OnClickListener).onClick(b)
        want("address by train", Sim.opened.toList(), listOf("https://www.google.com/maps/dir/?api=1&destination=Coolsingel 40, 3011 AD Rotterdam&travelmode=transit in com.google.android.apps.maps")); want("used once", "Copied" in texts(panel()), false)
        copy("hunter2!"); p = panel(); want("private text not shown", texts(p).any { "hunter2" in it }, false); want("but offered", "Use the text you copied" in texts(p), true)
        copy("0612345678"); Sim.clipSecret = true; p = panel(); want("password skipped", "Copied" in texts(p), false); want("password not even read", Sim.clipReads, 0)
        copy("0612345678"); Sim.clipAt -= 700_000; want("old copy skipped", "Copied" in texts(panel()), false); copy("12 EUR"); Sim.clipLabel = "Edgewise"; want("own copy skipped", "Copied" in texts(panel()), false)
        copy("0611111111"); st.clipMode = "tap"; p = panel(); want("asks first", Sim.clipReads to ("You copied something" in texts(p)), 0 to true); press(all(root(p)).first { Sim.s(it)["cd"]?.toString()?.startsWith("You copied something") == true }, "read"); want("then reads", texts(p).any { it.startsWith("Call 0611111111") }, true)
        copy("0622222222"); st.clipMode = "off"; p = panel(); want("off", Sim.clipReads to ("Copied" in texts(p)), 0 to false); st.clipMode = "auto"; Sim.clip = null
        fun trip(q: String): String? { val i = app.index.search(q).first(); Sim.opened.clear(); i.launch(app); return Sim.opened.lastOrNull() }
        want("train", trip("train to Utrecht"), "https://www.google.com/maps/dir/?api=1&destination=Utrecht&travelmode=transit in com.google.android.apps.maps"); want("bike with start", trip("bike from Delft to Leiden"), "https://www.google.com/maps/dir/?api=1&origin=Delft&destination=Leiden&travelmode=bicycling in com.google.android.apps.maps")
        // Three weeks in which app 5 is always opened at this hour, app 6 twelve hours from now, and app 7 all day.
        val hr = 3_600_000L; val t = System.currentTimeMillis()
        for (n in 1..13) { Sim.used.add(arrayOf("com.x.app5", t - n * day - 300_000)); Sim.used.add(arrayOf("com.x.app6", t - n * day - 12 * hr)); for (h in 0..20 step 2) Sim.used.add(arrayOf("com.x.app7", t - n * day - h * hr - 900_000)); Sim.used.add(arrayOf("com.not.launchable", t - n * day)) }
        for (n in 8..12) Sim.used.add(arrayOf("com.x.app$n", t - (20 - n) * 60_000L)); Sim.used.sortBy { it[1] as Long }
        app.index.forgetHabits(); settle(app.index); run { val f = Index::class.java.getDeclaredField("learning"); f.isAccessible = true; f.set(app.index, Habits()); Index::class.java.getDeclaredField("savedAt").apply { isAccessible = true }.setLong(app.index, 0L) }; app.index.refresh(); settle(app.index)
        val s = app.index.suggested(4, emptySet()).map { it.title }; println("suggested: $s"); want("what belongs to this hour comes first", s.firstOrNull(), "App 5"); want("not what belongs to tonight", "App 6" in s, false)
        st.noDoubles = true; p = panel(); want("row is there", "Usual for now" in texts(p), true)
        fun lines(q: PanelActivity) = (PanelActivity::class.java.getDeclaredField("content").apply { isAccessible = true }.get(q) as ViewGroup).let { c -> (0 until c.childCount).count { c.getChildAt(it).javaClass == View::class.java } }
        st.pins = listOf(app.index.apps[20].key); want("line under the usual row and under the pins", lines(panel()), 2); st.fieldTop = true; want("also with the field on top", lines(panel()), 2); st.fieldTop = false
        run {
            val content = { q: PanelActivity -> PanelActivity::class.java.getDeclaredField("content").apply { isAccessible = true }.get(q) as ViewGroup }
            fun cells(q: PanelActivity) = content(q).let { c -> (0 until c.childCount).map { c.getChildAt(it) }.filterIsInstance<android.widget.LinearLayout>().filter { r -> r.childCount > 0 && (0 until r.childCount).all { r.getChildAt(it).let { v -> v is android.widget.LinearLayout || v.javaClass == View::class.java } } }.map { r -> (0 until r.childCount).count { r.getChildAt(it) is ViewGroup } to r.childCount } }
            val sp = Space(panel(), st); println("fits: ${sp.cols} columns, ${sp.rows} rows"); want("more than one fits", sp.cols > 3 && sp.rows > 1, true)
            st.pins = app.index.apps.drop(12).take(11).map { it.key }; st.below = "none"; st.showNow = false
            st.setSize("pin", "Cols", 3); st.setSize("pin", "Rows", 2); st.setSize("pin", "Items", 0); var q = panel(); want("two rows of three pins", cells(q), listOf(3 to 3, 3 to 3)); want("says how many more", "5 more pinned. Tap to show." in texts(q), true)
            press(all(root(q)).first { it is android.widget.TextView && it.text.toString().startsWith("5 more") }, "more"); want("shows all pins", cells(q).sumOf { it.first }, 11)
            st.setSize("pin", "Items", 4); want("four pins", cells(panel()), listOf(3 to 3, 1 to 3)); st.setSize("pin", "Items", 0); st.setSize("pin", "Rows", 0); want("as many as needed", cells(panel()).sumOf { it.first }, 11)
            st.setSize("pin", "Cols", 40); want("never wider than the screen", cells(panel()).first().second, sp.cols)
            st.showPins = false; st.showNow = true; st.setSize("usual", "Cols", 2); st.setSize("usual", "Rows", 1); want("usual in two columns", cells(panel()).all { it.second == 2 } && cells(panel()).size == 1, true)
            st.showNow = false; st.below = "recent"; st.setSize("recent", "Cols", 3); st.setSize("recent", "Rows", 2); st.setSize("recent", "Items", 5); want("five recent in rows of three", cells(panel()), listOf(3 to 3, 2 to 3))
            st.prefs.edit().apply { for (s in listOf("usual", "pin", "recent")) for (k in listOf("Cols", "Rows", "Items")) remove(s + k) }.apply(); st.showPins = true; st.showNow = true; st.pins = listOf(app.index.apps[20].key)
        }
        st.showPins = false; want("one line without pins", lines(panel()), 1); st.showPins = true; st.showNow = false; want("no extra line when off", lines(panel()), 1); st.showNow = true; st.pins = emptyList(); val keys = PanelActivity::class.java.getDeclaredField("now").apply { isAccessible = true }.get(p) as List<*>; want("not doubled with the latest apps", keys.any { k -> app.index.recents(4).any { it.key == k } }, false)
        st.pins = listOf(app.index.suggested(1, emptySet()).first().key); p = panel(); st.noDoubles = true; want("pinned isn't suggested too", (PanelActivity::class.java.getDeclaredField("now").apply { isAccessible = true }.get(p) as List<*>).contains(st.pins[0]), false)
        val again = Habits.read(java.io.File(app.filesDir, "habits.txt").readText()); want("saved on the phone", again.size >= 3, true); val before = again.until; app.index.refresh(); settle(app.index); want("nothing counted twice", app.index.suggested(4, emptySet()).map { it.title }, s)
        st.showNow = false; want("switched off", "Usual for now" in texts(panel()), false); st.showNow = true; app.index.forgetHabits(); settle(app.index); app.index.refresh(); settle(app.index); want("forgotten stays forgotten", app.index.suggested(4, emptySet()).size, 0)
        Sim.used.clear(); st.cols = 5
    }
    guard("tools and space") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("tool ok $what") else problems["tool $what: wanted $w got $got"] = "tool" }
        fun texts(p: android.app.Activity) = all(root(p)).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        want("all tools can be found", app.index.tools.size, Toolbox.all.size); for (t in Toolbox.all) { val r = app.index.search(t.title).take(3).map { it.key }; want("search ${t.title}", "tool:${t.id}" in r, true) }
        want("typed dice", app.index.search("roll 2 dice").first().title, "Roll 2 dice with 6 sides"); for (t in Toolbox.all) { Sim.started.clear(); guard("tool ${t.id}") { app.index["tool:${t.id}"]!!.launch(app); quick(); dialogs(t.id) } }
        for (t in listOf("compass", "level", "ruler", "coin", "dice", "random", "stopwatch")) { exercise({ val x = ToolActivity(); Sim.s(x)["intent"] = Intent().putExtra("tool", t).putExtra("count", 2); guard("open $t") { create(x); life(x, "onResume"); quick() }; x }, "tool $t", 30) }
        val x = ToolActivity(); Sim.s(x)["intent"] = Intent().putExtra("tool", "dice").putExtra("count", 3); create(x); life(x, "onResume"); quick(); val sum = texts(x).first { it.toIntOrNull() != null }.toInt(); want("three dice add up", sum in 3..18 && texts(x).any { l -> l.split(" + ").let { it.size == 3 && it.sumOf { n -> n.toInt() } == sum } }, true)
        fun feel(tool: String, vararg v: Float) { val a = ToolActivity(); Sim.s(a)["intent"] = Intent().putExtra("tool", tool); create(a); life(a, "onResume"); val e = Sim.fresh(android.hardware.SensorEvent::class.java) as android.hardware.SensorEvent; val f = android.hardware.SensorEvent::class.java.getField("values"); sim.Sim.setFinal(e, f, v); repeat(40) { a.onSensorChanged(e) }; println("feel $tool: " + texts(a).filter { "\u00b0" in it }) ; guard("draw $tool") { for (w in all(root(a))) if (w.javaClass.name.startsWith("app.edgewise")) { val m = w.javaClass.getDeclaredMethod("onDraw", android.graphics.Canvas::class.java); m.isAccessible = true; m.invoke(w, Sim.fresh(android.graphics.Canvas::class.java)) } }; life(a, "onPause") }
        feel("level", 0.855f, 0f, 9.77f); feel("level", 0.5f, 9.8f, 0.1f); feel("compass", 0f, 0f, 0f)
        guard("recorder") { val r = RecordActivity(); Sim.s(r)["intent"] = Intent(); create(r); RecordActivity::class.java.getDeclaredMethod("onActivityResult", Int::class.java, Int::class.java, Intent::class.java).apply { isAccessible = true }.invoke(r, 1, -1, Intent())
            val s = RecordService(); s.onStartCommand(Intent().putExtra("code", -1).putExtra("data", Intent()), 0, 1); want("recording", RecordService.on, true); settle(app.index); want("tool says so", app.index["tool:record"]?.subtitle, "Recording. Tap to stop."); s.onStartCommand(Sim.act("stop"), 0, 2); want("stopped", RecordService.on, false); settle(app.index); want("tool is ready again", app.index["tool:record"]?.subtitle, "Tool")
            val z = RecordService(); z.onStartCommand(Intent().putExtra("code", -1), 0, 1); quick(); want("no permission data ends cleanly", RecordService.on, false) }
        st.layout = "full"; st.fieldTop = false; st.headings = false; st.showNow = false; st.showPins = true; st.below = "recent"; st.noDoubles = true; st.recent = emptyList(); Sim.clip = null
        val rec = app.index.recents(3); st.pins = rec.map { it.key } + app.index.apps[25].key
        fun shown(p: PanelActivity) = PanelActivity::class.java.getDeclaredMethod("visibleKeys").apply { isAccessible = true }.invoke(p) as List<String>
        want("nothing twice", shown(panel()).let { it.size == it.distinct().size }, true); st.noDoubles = false; want("twice when you want", shown(panel()).let { it.size > it.distinct().size }, true); st.noDoubles = true
        want("no headings", "Pinned" in texts(panel()), false); st.headings = true; want("headings", "Pinned" in texts(panel()), true); st.headings = false
        run {
            fun lp(v: View) = Sim.s(v)["lp"] as android.widget.LinearLayout.LayoutParams
            fun part(p: PanelActivity, n: String) = PanelActivity::class.java.getDeclaredField(n).apply { isAccessible = true }.get(p) as View
            fun icons(p: PanelActivity) = (part(p, "content") as ViewGroup).let { c -> (0 until c.childCount).map { c.getChildAt(it) }.first { it is android.widget.LinearLayout && it.childCount > 1 && it.getChildAt(0) is android.widget.LinearLayout } as ViewGroup }
            st.iconDp = 36; st.labels = false; st.setSize("pin", "Cols", 6); st.side = "swipe"; st.farDp = 80; st.nearDp = 0; st.oneHand = false
            fun wide(): Int { return PanelActivity::class.java.getDeclaredMethod("pitch", Int::class.java).apply { isAccessible = true }.invoke(panel(), 6) as Int }; val wide = wide(); st.farDp = 0; val full = wide(); println("icon places: $wide with padding, $full without"); want("padding brings icons together", wide < full, true); st.farDp = 80
            st.nearDp = 20; want("thumb side right", lp(icons(panel())).let { it.leftMargin to it.rightMargin }, 0 to 60); want("thumb side left", lp(icons(panel(left = true))).let { it.leftMargin to it.rightMargin }, 60 to 0)
            want("keyboard stays wide", lp(part(panel(), "searchRow")).leftMargin, 0); st.oneHand = true; want("keyboard follows", lp(part(panel(), "searchRow")).let { it.leftMargin to it.rightMargin }, 240 to 60); want("and mirrors", lp(part(panel(left = true), "keys")).let { it.leftMargin to it.rightMargin }, 60 to 240)
            st.oneHand = false; st.nearDp = 0; st.iconDp = 48
        }
        st.showTools = true; st.setSize("tool", "Cols", 4); want("tools row", shown(panel()).any { it.startsWith("tool:") }, true); st.showTools = false; want("no tools row", shown(panel()).any { it.startsWith("tool:") }, false)
        val before = Space(panel(), st).rows; st.keysWhen = "tap"; want("more rows without keyboard", Space(panel(), st).rows > before, true); println("rows: $before with keyboard, ${Space(panel(), st).rows} without"); st.keysWhen = "now"
    }
    guard("less work") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("work ok $what") else problems["work $what: wanted $w got $got"] = "work" }
        st.hidden = emptySet(); st.offTypes = setOf("ACTIONS"); st.links = listOf(Link("loop", "timer 5 min tea", "do:timer 5 min tea"), Link("odd", "nonsense", "do:blah")); app.index.refreshLinks(); settle(app.index)
        for (q in listOf("timer 5 min tea", "nonsense")) { val p = panel(q); PanelActivity::class.java.getDeclaredMethod("go").apply { isAccessible = true }.invoke(p); quick() }; println("work ok saved action no longer loops"); Sim.dialogs.clear(); st.offTypes = emptySet()
        app.index.refresh(); settle(app.index)
        Sim.ops.clear(); panel(); settle(app.index); println("work for one more panel opening: " + Sim.ops); want("contacts and files left alone", Sim.ops["query"], null)
        Sim.ops.clear(); main(); settle(app.index); println("work for opening settings: " + Sim.ops); want("settings reads nothing again", Sim.ops["query"], null)
        app.index.onChange = null; val cb = Sim.launcherCallback as android.content.pm.LauncherApps.Callback; val me = Sim.single(android.os.UserHandle::class.java) as android.os.UserHandle
        Sim.ops.clear(); repeat(5) { cb.onPackageChanged("a", me) }; settle(app.index); println("work for 5 app updates: " + Sim.ops); want("updates read no contacts", Sim.ops["query"], null)
        Sim.ops.clear(); panel(); settle(app.index); want("shortcuts read again after an update", Sim.ops["getShortcuts"], 1); want("contacts too", (Sim.ops["query"] ?: 0) > 0, true)
        want("told about changes", Sim.observers.size, 3); app.index.onChange = null
        Sim.ops.clear(); for (o in Sim.observers) (o as android.database.ContentObserver).onChange(true); settle(app.index); want("a change alone reads nothing", Sim.ops["query"], null)
        panel(); settle(app.index); want("but the next opening does", (Sim.ops["query"] ?: 0) >= 3, true)
        Sim.ops.clear(); Sim.generation++; st.prefs.edit().apply(); run { val f = Index::class.java.getDeclaredField("loadedAt"); f.isAccessible = true; (f.get(app.index) as HashMap<String, Long>)["files"] = -999999L }; app.index.refresh(); settle(app.index); want("new file is picked up", Sim.ops["query"], 1)
        Sim.ops.clear(); run { val f = Index::class.java.getDeclaredField("loadedAt"); f.isAccessible = true; (f.get(app.index) as HashMap<String, Long>)["files"] = -999999L }; app.index.refresh(); settle(app.index); want("no new file, no reading", Sim.ops["query"], null)
        Sim.deny.add("perm"); app.index.refresh(); settle(app.index); want("permission taken away", app.index.items.count { it.kind == Kind.CONTACT }, 0); Sim.deny.clear(); app.index.refresh(); settle(app.index); want("and given back", app.index.items.count { it.kind == Kind.CONTACT } > 0, true)
        want("find by key", app.index[app.index.items.last().key]?.key, app.index.items.last().key)
    }
    guard("settings search") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("find ok $what") else problems["find $what: wanted $w got $got"] = "find" }
        settle(app.index)
        fun rows(m: MainActivity) = all(root(m)).filter { it is android.widget.LinearLayout && Sim.s(it)["tag"] is String && it.hasOnClickListeners() }.map { r -> r to all(r).filterIsInstance<android.widget.TextView>().map { it.text.toString() } }
        val m = main(); val field = all(root(m)).filterIsInstance<android.widget.EditText>().first()
        field.setText("missed calls"); quick(); val found = rows(m).filter { it.second.first() == "Missed calls" }
        println("results for missed calls: " + found.map { it.second.drop(1) }); want("shows each place", found.size >= 2, true); want("each says where", found.map { it.second[1].lines().first() }.distinct().size, found.size)
        want("shows its value", found.all { r -> r.second.any { it == "On" || it == "Off" } }, true)
        field.setText("calendar"); quick(); want("pages can be found", rows(m).any { it.second.getOrNull(1) == "Settings page" }, true)
        field.setText("zzqx"); quick(); want("nothing for nonsense", rows(m).size, 0)
        field.setText("padding"); quick(); val hit = rows(m).first { it.second.first().startsWith("Padding away") }; println("padding: ${hit.second}")
        (Sim.s(hit.first)["setOnClickListener"] as View.OnClickListener).onClick(hit.first); quick()
        want("goes to its tab", (Sim.s(m)["intent"] as Intent).getStringExtra("page"), "icons"); want("search is cleared", field.text.toString(), "")
        val marked = all(root(m)).filter { Sim.s(it)["setForeground"] != null || Sim.s(it)["foreground"] != null }.map { Sim.s(it)["tag"] }; want("the right row is marked", marked, listOf("Padding away from your thumb"))
        fun marks(a: Activity) = all(root(a)).count { Sim.s(it)["setForeground"] != null && Sim.s(it)["tag"] == "Upcoming events" }
        field.setText("upcoming events"); quick(); val two = rows(m).filter { it.second.first() == "Upcoming events" }; want("same name in two places", two.size, 2); for (r in two) { Sim.lastStarted = null; field.setText("upcoming events"); quick()
            val again = rows(m).first { it.second == r.second }.first; (Sim.s(again)["setOnClickListener"] as View.OnClickListener).onClick(again); quick(); val j = Sim.lastStarted as Intent?
            if (j == null) want("same name, on its tab", marks(m), 1) else { val q = PageActivity(); Sim.s(q)["intent"] = j; create(q); life(q, "onResume"); quick(); want("same name, on its app's page", marks(q), 1) } }
    }
    guard("settings tabs") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("tabs ok $what") else problems["tabs $what: wanted $w got $got"] = "tabs" }
        val m = main(); fun at() = (Sim.s(m)["intent"] as Intent).getStringExtra("page")
        fun words() = all(root(m)).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        fun tap(v: View) { (Sim.s(v)["setOnClickListener"] as View.OnClickListener).onClick(v); quick() }
        fun main(t: Tab) = tap(all(root(m)).first { Sim.s(it)["cd"] == t.name && it is android.widget.LinearLayout })
        fun chip(name: String) = tap(all(root(m)).first { it is android.widget.TextView && it.text.toString().startsWith(name) && it.hasOnClickListeners() })
        want("starts at the bar", at(), "bar")
        for (t in tabs) { main(t); want("${t.name} opens its first page", at(), t.pages[0].first); for ((p, n) in t.pages) { chip(n); want("${t.name}, $n", at(), p); want("$n has something on it", words().size > t.pages.size + tabs.size + 1, true) }; main(t); want("again: back to the first", at(), t.pages[0].first) }
        main(tabs[1]); chip("Icons"); main(tabs[0]); main(tabs[1]); want("a tab remembers its page", at(), "icons")
    }
    guard("remove from the panel") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("remove ok $what") else problems["remove $what: wanted $w got $got"] = "remove" }
        settle(app.index); st.showEvents = true; st.showAllDay = true; st.aheadHours = 72; st.aheadMax = 20; st.dismissed = emptySet(); st.hidden = emptySet(); st.offCalendars = emptySet(); app.index.refreshEvents(); settle(app.index)
        fun titles(p: PanelActivity) = all(root(p)).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        fun row(p: PanelActivity, t: String) = all(root(p)).first { Sim.s(it)["cd"]?.toString()?.startsWith(t) == true && it is android.widget.LinearLayout }
        fun touch(v: View, a: Int, x: Float) { val e = Sim.fresh(android.view.MotionEvent::class.java) as android.view.MotionEvent; Sim.s(e)["getActionMasked"] = a; Sim.s(e)["getRawX"] = x; Sim.s(e)["getRawY"] = 500f; (Sim.s(v)["setOnTouchListener"] as View.OnTouchListener).onTouch(v, e) }
        val first = app.index.upcoming().map { it.title }; println("coming up: $first"); want("events on the panel", first.size >= 2, true)
        var p = panel(); val a = app.index.upcoming()[0]; press(all(root(p)).first { Sim.s(it)["cd"] == "Remove ${a.title}" }, "cross"); quick(); want("cross removes", a.key in app.index.upcoming().map { it.key }, false); want("only that one", app.index.upcoming().size, first.size - 1)
        p = panel(); val b = app.index.upcoming()[0]; val v = row(p, b.title); Sim.s(v)["width"] = 900
        touch(v, 0, 500f); touch(v, 2, 560f); touch(v, 1, 560f); quick(); want("short swipe stays", b.key in app.index.upcoming().map { it.key }, true)
        touch(v, 0, 500f); for (x in listOf(530f, 620f, 760f, 900f)) touch(v, 2, x); touch(v, 1, 900f); quick(); want("swipe removes", b.key in app.index.upcoming().map { it.key }, false)
        want("still in search", app.index.search(b.title).any { it.title == b.title }, true)
        Sim.started.clear(); p = panel(); val c = app.index.upcoming().firstOrNull(); if (c != null) { val w = row(p, c.title); touch(w, 0, 500f); touch(w, 1, 500f); (Sim.s(w)["setOnClickListener"] as View.OnClickListener).onClick(w); want("tap still opens", Sim.started.isNotEmpty(), true) }
        want("bring back", run { st.dismissed = emptySet(); app.index.upcoming().map { it.title } }, first)
        st.below = "recent"; st.showPins = true; st.noDoubles = false; val keep = st.pins; st.pins = app.index.recents(2).map { it.key }; val shown = PanelActivity::class.java.getDeclaredMethod("visibleKeys").apply { isAccessible = true }.invoke(panel()) as List<String>
        println("recent row: pins ${st.pins}, recents ${app.index.recents(4).map { it.key }}, below ${st.below} ${st.recent.size}, counts ${st.pins.map { k -> shown.count { it.startsWith(k) } }}"); want("pinned apps also in recent", st.pins.all { k -> shown.count { it.startsWith(k) } >= 2 }, true); st.pins = keep; st.aheadHours = 24; st.aheadMax = 3
    }
    guard("move pins") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("move ok $what") else problems["move $what: wanted $w got $got"] = "move" }
        settle(app.index); val keep = st.pins; st.showPins = true; st.headings = true; st.layout = "panel"; st.fieldTop = false; st.offTypes = emptySet(); st.hidden = emptySet()
        val apps = app.index.apps.distinctBy { it.title }.take(5); st.pins = apps.map { it.key }; val before = st.pins
        fun open(extra: Boolean): PanelActivity { val p = PanelActivity(); Sim.s(p)["intent"] = Intent().putExtra("left", false).putExtra("arrange", extra); guard("arrange panel") { create(p) }; quick(); return p }
        fun cell(p: PanelActivity, t: String) = all(root(p)).firstOrNull { Sim.s(it)["cd"] == "Move $t" }
        var p = open(false); want("normal panel has no movers", cell(p, apps[0].title), null)
        p = open(true); want("every pin can move", apps.all { cell(p, it.title) != null }, true)
        want("hint shown", all(root(p)).filterIsInstance<android.widget.TextView>().any { it.text.toString().startsWith("Drag a pin") }, true)
        press(cell(p, apps[0].title)!!, "pick"); quick(); want("picked", all(root(p)).filterIsInstance<android.widget.TextView>().any { it.text.toString() == "Now tap where it should go" }, true)
        (Sim.s(cell(p, apps[2].title)!!)["setOnClickListener"] as View.OnClickListener).onClick(cell(p, apps[2].title)); quick()
        want("tap then tap moves", st.pins, Search.movePin(before, apps[0].key, apps[2].key))
        val cols = PanelActivity::class.java.getDeclaredMethod("cols", String::class.java).apply { isAccessible = true }.invoke(p, "pin") as Int
        val w = PanelActivity::class.java.getDeclaredMethod("pitch", Int::class.javaPrimitiveType).apply { isAccessible = true }.invoke(p, cols) as Int
        val rows = Search.pinRows(st.pins.mapNotNull { app.index[it] }, cols, true); val a = rows[0][0]; val b = rows[0].getOrNull(1)
        if (a != null && b != null && w > 0) {
            val v = cell(p, a.title)!!
            fun touch(act: Int, x: Float, y: Float) { val e = Sim.fresh(android.view.MotionEvent::class.java) as android.view.MotionEvent; Sim.s(e)["getActionMasked"] = act; Sim.s(e)["getRawX"] = x; Sim.s(e)["getRawY"] = y; (Sim.s(v)["setOnTouchListener"] as View.OnTouchListener).onTouch(v, e) }
            val mid = st.pins
            touch(0, 500f, 500f); touch(2, 503f, 501f); touch(1, 503f, 501f); quick(); want("a wobble moves nothing", st.pins, mid)
            touch(0, 500f, 500f); touch(2, 500f + w / 2, 500f); touch(2, 500f + w, 500f); touch(1, 500f + w, 500f); quick()
            want("drag one place on", st.pins, Search.movePin(mid, a.key, b.key))
            p = open(true); val v2 = cell(p, a.title)!!; val after = st.pins
            fun touch2(act: Int, x: Float, y: Float) { val e = Sim.fresh(android.view.MotionEvent::class.java) as android.view.MotionEvent; Sim.s(e)["getActionMasked"] = act; Sim.s(e)["getRawX"] = x; Sim.s(e)["getRawY"] = y; (Sim.s(v2)["setOnTouchListener"] as View.OnTouchListener).onTouch(v2, e) }
            touch2(0, 500f, 500f); touch2(2, 500f, 500f + 40 * w); touch2(1, 500f, 500f + 40 * w); quick(); want("dropped off the grid stays", st.pins, after)
        } else println("move: drag skipped, cols $cols pitch $w")
        press(all(root(p)).first { Sim.s(it)["cd"] == "Done rearranging" }, "done"); quick(); want("done ends it", cell(p, apps[1].title), null)
        want("end of the list", Search.movePin(listOf("a", "b", "c"), "a", Search.END), listOf("b", "c", "a"))
        want("drop on empty spot", Search.dropOn(listOf(listOf("a", "b"), listOf("c", null)), 0, 0, 100f, 100f, 100, 100), Search.END)
        want("off the side", Search.dropOn(listOf(listOf("a", "b")), 0, 1, 100f, 0f, 100, 100), null)
        st.pins = keep
    }
    guard("clipboard") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("clipboard ok $what") else problems["clipboard $what: wanted $w got $got"] = "clipboard" }
        st.layout = "panel"; st.fieldTop = false; st.clipMode = "auto"; st.keepClips = true; st.clipShots = true; st.clipButton = true; st.clips = emptyList(); st.shotsGone = emptySet(); st.shotsPinned = emptyList(); st.shotsClearedAt = 0L
        fun copy(t: String, secret: Boolean = false, ago: Long = 1000) { Sim.clip = t; Sim.clipAt = System.currentTimeMillis() - ago - Sim.clipReads; Sim.clipSecret = secret; Sim.clipLabel = "x"; Sim.clipReads = 0 }
        fun open(clips: Boolean): PanelActivity { val p = PanelActivity(); Sim.s(p)["intent"] = Intent().putExtra("left", false).putExtra("clips", clips); guard("clip panel") { create(p) }; quick(); return p }
        fun texts(p: PanelActivity) = all(root(p)).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        copy("hello world"); open(false); want("kept", st.clips.map { it.text }, listOf("hello world")); want("read once", Sim.clipReads, 1)
        open(false); want("not read again", Sim.clipReads, 1); want("no double", st.clips.size, 1)
        copy("an old note", ago = 3_000_000); open(false); want("older copies kept too", st.clips.map { it.text }, listOf("an old note", "hello world"))
        copy("hunter2", secret = true); open(false); want("passwords never kept", st.clips.any { it.text == "hunter2" }, false)
        copy("hello world"); open(false); want("copying again moves it up", st.clips.map { it.text }, listOf("hello world", "an old note"))
        st.keepClips = false; copy("not kept"); open(false); want("switch off", st.clips.any { it.text == "not kept" }, false); st.keepClips = true
        copy("asked"); st.clipMode = "tap"; open(false); want("tap mode waits", st.clips.any { it.text == "asked" }, false)
        var p = open(true); want("opening the clipboard reads it", st.clips.first().text, "asked"); st.clipMode = "auto"
        want("heading", "Clipboard" in texts(p), true); val t = texts(p); want("newest next to the field", t.indexOf("asked") > t.indexOf("hello world"), true)
        want("screenshots listed", t.count { it == "Screenshot" }, 3)
        press(all(root(p)).first { Sim.s(it)["cd"] == "Remove from the clipboard" }, "remove shot"); quick(); want("screenshot removed from list", st.shotsGone.size, 1)
        p = open(true); want("stays removed", texts(p).count { it == "Screenshot" }, 2)
        press(all(root(p)).first { Sim.s(it)["cd"] == "Delete" }, "delete text"); quick(); want("delete one", st.clips.size, 2)
        st.clips = st.clips.mapIndexed { n, c -> Clip(c.text, c.at, n == 0) }; val pinned = st.clips[0].text
        p = open(true); want("pinned marked", texts(p).any { it.startsWith("Pinned") }, true)
        Sim.dialogs.clear(); press(all(root(p)).first { it is android.widget.LinearLayout && texts(p).isNotEmpty() && (it as android.widget.LinearLayout).childCount > 0 && ((it.getChildAt(0) as? android.widget.TextView)?.text?.toString() == "Clear all") }, "clear all"); quick()
        val d = Sim.dialogs.firstOrNull(); want("asks before clearing", d != null, true)
        if (d != null) { (Sim.s(d)["setPositiveButton"] as android.content.DialogInterface.OnClickListener).onClick(d as android.content.DialogInterface, -1); Sim.dialogs.clear(); quick() }
        want("clear keeps pinned", st.clips.map { it.text }, listOf(pinned)); want("clear hides screenshots", Clipboard.shots(app, st).size, 0)
        p = open(true); Sim.toasts.clear(); val fin = Sim.finishCount; press(all(root(p)).first { Sim.s(it)["cd"]?.toString()?.startsWith(pinned.take(20)) == true }, "copy"); quick()
        want("tap copies and closes", Sim.toasts.contains("Copied") && Sim.finishCount > fin, true)
        p = open(true); val f = all(root(p)).filterIsInstance<android.widget.EditText>().first(); st.clips = listOf(Clip("apple pie", 1L, false), Clip("banana", 2L, false)); f.setText("pie"); quick(); want("typing narrows", texts(p).contains("apple pie") to texts(p).contains("banana"), true to false)
        p = open(false); want("button on the panel", all(root(p)).any { Sim.s(it)["cd"] == "Clipboard" }, true)
        press(all(root(p)).first { Sim.s(it)["cd"] == "Clipboard" }, "button"); quick(); want("button opens it", texts(p).contains("Clipboard"), true)
        press(all(root(p)).first { Sim.s(it)["cd"] == "Close the clipboard" }, "close"); quick(); want("closes again", texts(p).contains("Clipboard"), false)
        st.clipButton = false; p = open(false); want("button can go", all(root(p)).any { Sim.s(it)["cd"] == "Clipboard" }, false); st.clipButton = true
        val tool = app.index["tool:clipboard"]; want("a tool you can pin", tool?.title, "Clipboard"); want("searchable", app.index.search("klembord").firstOrNull()?.key, "tool:clipboard")
        if (tool != null) { Sim.lastStarted = null; tool.launch(app); want("tool opens the clipboard", (Sim.lastStarted as? Intent)?.getBooleanExtra("clips", false), true) }
        Sim.deny.add("files"); p = open(true); want("asks for files access", texts(p).any { it.startsWith("Tap to allow all files") }, true); Sim.deny.remove("files")
        st.clips = emptyList(); Sim.clip = null
    }
    guard("missed calls and the search bar") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("bar ok $what") else problems["bar $what: wanted $w got $got"] = "bar" }
        val now = System.currentTimeMillis()
        Sim.calls = listOf(arrayOf<Any?>("+31633334444", "Cas", now - 5000, 2, 0), arrayOf<Any?>("+31633334444", "Cas", now - 10000, 3, 1),
            arrayOf<Any?>("+31611112222", null, now - 30000, 3, null), arrayOf<Any?>("+31612345678", "Anna", now - 60000, 3, 1), arrayOf<Any?>("+31687654321", "Bob", now - 120000, 3, 0))
        st.showMissed = true; st.dismissed = emptySet(); st.hidden = emptySet(); app.index.refreshCalls(); settle(app.index)
        want("seen and called back go", app.index.missed().map { it.title }, listOf("+31611112222", "Anna"))
        Badges.on = true; Badges.callNotice = false; want("gone with the notification", app.index.missed().size, 0); Badges.callNotice = true; Badges.on = false
        fun open(): PanelActivity { val p = PanelActivity(); Sim.s(p)["intent"] = Intent().putExtra("left", false).putExtra("type", true); guard("bar panel") { create(p) }; quick(); return p }
        fun texts(p: PanelActivity) = all(root(p)).filterIsInstance<android.widget.TextView>().map { it.text.toString() }
        fun btn(p: PanelActivity, cd: String) = all(root(p)).firstOrNull { Sim.s(it)["cd"] == cd }
        fun wide(e: View) = (Sim.s(e)["lp"] as android.widget.LinearLayout.LayoutParams).weight
        val keepPins = st.pins; if (st.pins.isEmpty()) st.pins = app.index.apps.take(3).map { it.key }
        st.headings = true; st.showPins = true; st.layout = "full"; st.offTypes = emptySet(); st.fieldShow = "always"
        st.fieldTop = true; st.alertsTop = true; var t = texts(open()); want("on top they come first", t.indexOf("Missed calls") in 0 until t.indexOf("Pinned"), true)
        st.alertsTop = false; t = texts(open()); want("or next to the apps", t.indexOf("Missed calls") > t.indexOf("Pinned"), true)
        st.fieldTop = false; st.alertsTop = true; t = texts(open()); want("top down", t.indexOf("+31611112222") < t.indexOf("Anna") && t.indexOf("Missed calls") < t.indexOf("Pinned"), true)
        for (size in listOf("small", "medium", "large")) for (inside in listOf(true, false)) { st.fieldSize = size; st.iconsInside = inside; open() }
        st.iconsInside = true; var p = open(); val f = all(root(p)).filterIsInstance<android.widget.EditText>().first()
        val bar = all(root(p)).filterIsInstance<ViewGroup>().first { g -> (0 until g.childCount).any { g.getChildAt(it) === f } }
        want("buttons in the bar", (0 until bar.childCount).any { bar.getChildAt(it) === btn(p, "All apps") }, true)
        st.iconsInside = false; p = open(); val f2 = all(root(p)).filterIsInstance<android.widget.EditText>().first()
        val bar2 = all(root(p)).filterIsInstance<ViewGroup>().first { g -> (0 until g.childCount).any { g.getChildAt(it) === f2 } }
        want("or beside it", (0 until bar2.childCount).any { bar2.getChildAt(it) === btn(p, "All apps") }, false); st.iconsInside = true
        want("field takes the room", wide(all(root(p)).filterIsInstance<android.widget.EditText>().first()), 1f)
        st.fieldShow = "typing"; p = open(); var e = all(root(p)).filterIsInstance<android.widget.EditText>().first()
        want("field out of sight", wide(e) == 0f && btn(p, "Show the search field") != null, true)
        e.setText("wh"); quick()
        want("typing shows it", wide(e), 1f)
        e.setText(""); quick(); want("empty hides it again", wide(e), 0f)
        press(btn(p, "Show the search field")!!, "search icon"); quick(); want("search icon opens it", wide(e), 1f); st.fieldShow = "always"
        st.appsButton = false; st.gearButton = false; st.lens = false; st.clipButton = false; p = open()
        want("buttons can go", listOf("All apps", "Settings", "Google Lens", "Clipboard").map { btn(p, it) != null }, listOf(false, false, false, false))
        st.appsButton = true; st.gearButton = true; st.lens = true; st.clipButton = true; st.layout = "panel"; st.pins = keepPins; Sim.calls = null; app.index.refreshCalls(); settle(app.index)
    }
    guard("bar through accessibility") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("trusted ok $what") else problems["trusted $what: wanted $w got $got"] = "trusted" }
        st.edgeOn = true; st.left = true; st.right = false; st.trustedBar = true; st.hideLandscape = false
        fun type(v: Any) = (v.javaClass.getDeclaredField("lp").apply { isAccessible = true }.get(v) as android.view.WindowManager.LayoutParams).type
        val live = ReachService::class.java.getDeclaredField("live").apply { isAccessible = true }
        var svc = EdgeService(); svc.onCreate(); Sim.windows.clear(); svc.onStartCommand(null, 0, 1)
        want("own window without accessibility", type(Sim.windows.last()), android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY); svc.onDestroy()
        live.set(null, ReachService())
        svc = EdgeService(); svc.onCreate(); Sim.windows.clear(); svc.onStartCommand(null, 0, 1)
        want("trusted window with it", type(Sim.windows.last()), android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)
        st.trustedBar = false; Sim.windows.clear(); svc.onStartCommand(null, 0, 1); want("can be switched off", type(Sim.windows.last()), android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY); st.trustedBar = true
        Sim.windows.clear(); svc.onStartCommand(null, 0, 1); want("status says how", EdgeService.status, "Drawn through Edgewise gestures")
        Sim.windows.clear(); EdgeService::class.java.getDeclaredMethod("fallBack", String::class.java, Throwable::class.java).apply { isAccessible = true }.invoke(svc, "test", null)
        want("falls back to its own window", type(Sim.windows.last()), android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        want("and says why", EdgeService.status.contains("didn't work (test)"), true)
        Sim.windows.clear(); svc.onStartCommand(null, 0, 1); want("stays on its own window", type(Sim.windows.last()), android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
        Sim.windows.clear(); svc.onStartCommand(Intent().setAction(EdgeService.PAUSE), 0, 1); want("hide for a minute", Sim.windows.size, 0)
        svc.onDestroy(); live.set(null, null)
    }
    guard("the bar comes back") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("back ok $what") else problems["back $what: wanted $w got $got"] = "back" }
        fun shown() = Sim.windows.count { Sim.s(it).containsKey("attached") }
        fun some(times: Int = 6) { var n = 0; while (n++ < times) { val r = Sim.queue.poll() ?: break; guard("queued") { r.run() } } }
        val live = ReachService::class.java.getDeclaredField("live").apply { isAccessible = true }
        val edge = EdgeService::class.java.getDeclaredField("live").apply { isAccessible = true }
        fun reach(name: String, s: ReachService) { val m = ReachService::class.java.declaredMethods.first { it.name == name }; m.isAccessible = true; if (m.parameterTypes.isEmpty()) m.invoke(s) else m.invoke(s, null) }
        st.edgeOn = true; st.left = false; st.right = true; st.trustedBar = true; st.hideLandscape = true; Sim.awake = true; Sim.queue.clear(); Sim.windows.clear()
        // Android restarts the service in the background and refuses to let it go to the foreground before its window shows.
        Sim.deny.add("front"); val f0 = Sim.fronts; live.set(null, ReachService())
        var svc = EdgeService()
        want("a restart that Android restricts doesn't crash", try { svc.onCreate(); svc.onStartCommand(null, 0, 1); "fine" } catch (e: Throwable) { "crash" }, "fine")
        want("the bar shows meanwhile", shown(), 1)
        Sim.deny.remove("front"); some(); want("it goes to the foreground after that", Sim.fronts > f0, true); want("still one bar", shown(), 1)
        // The window goes away without a word.
        live.set(null, null); Sim.queue.clear(); svc.onStartCommand(null, 0, 1); Sim.windows.filter { Sim.s(it).containsKey("attached") }.forEach { Sim.s(it).remove("attached") }
        want("gone", shown(), 0); some(); want("a lost window is put back", shown(), 1)
        want("accessibility window is off unless chosen", Store(app).let { s -> val had = s.trustedBar; Sim.prefs.remove("barThroughReach"); val d = s.trustedBar; s.trustedBar = had; d }, false)
        // Android removes the accessibility window silently: still "attached", never drawn again.
        val gone = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>()); var broken = false
        Sim.relayout = java.util.function.Consumer { v -> if (v !in gone && !broken) v.javaClass.getDeclaredField("drew").apply { isAccessible = true }.setBoolean(v, true) }
        fun last() = Sim.windows.last { Sim.s(it).containsKey("attached") }
        fun type() = (last().javaClass.getDeclaredField("lp").apply { isAccessible = true }.get(last()) as android.view.WindowManager.LayoutParams).type
        live.set(null, ReachService()); Sim.queue.clear(); svc.onStartCommand(null, 0, 1); val first = last(); some(12)
        want("a drawn accessibility bar is left alone", last() === first, true)
        gone.add(first); some(12); want("a silently removed bar is drawn anew", last() !== first && shown() == 1, true); want("still through accessibility", type(), 2032)
        val inCar = last(); val dl = Sim.displayListener as android.hardware.display.DisplayManager.DisplayListener; dl.onDisplayAdded(5); some(12)
        want("a car screen draws the bar anew", last() !== inCar && shown() == 1, true); val parked = last(); dl.onDisplayRemoved(5); some(12); want("and again when it goes", last() !== parked && shown() == 1, true); want("written down", st.barMended.contains("another screen disconnected"), true)
        dl.onDisplayAdded(0); want("the phone's own screen doesn't count", st.barMended.lines().first().contains("disconnected"), true)
        broken = true; some(16); want("if that doesn't last, its own window", type(), 2038); want("one bar", shown(), 1); broken = false; svc.onDestroy()
        svc = EdgeService(); svc.onCreate(); svc.onStartCommand(null, 0, 1); want("after a restart through accessibility again", type(), 2032)
        svc.onStartCommand(Intent().setAction(EdgeService.AGAIN), 0, 1); want("bring the bar back uses its own window", type(), 2038); want("just one", shown(), 1); want("says what it was", st.barMended.contains("It was: Drawn through"), true)
        Sim.relayout = null; live.set(null, null)
        // Turned back from landscape, but the phone never told the service.
        Sim.screen = intArrayOf(2340, 1080); svc.onStartCommand(null, 0, 1); want("hidden in landscape", shown(), 0)
        Sim.screen = intArrayOf(1080, 2340); some(); want("back in portrait without being told", shown(), 1)
        Sim.queue.clear(); svc.onStartCommand(Intent().setAction(EdgeService.PAUSE), 0, 1); want("stays hidden for a minute", shown(), 0)
        val past = EdgeService.past(app); println("past: $past"); want("says why it stopped", past.any { "crashed" in it } && past.any { "free memory (low)" in it } && past.any { "bar drawn again" in it }, true)
        svc.onDestroy(); want("off means off", shown(), 0)
        // The bar's service is dead and Android brings back only the accessibility service.
        edge.set(null, null); Sim.services.clear(); val r = ReachService(); reach("onServiceConnected", r); some(); want("the accessibility service starts the bar", Sim.services.size, 1)
        Sim.services.clear(); Sim.deny.add("front"); EdgeService.sync(app); want("a refused start is tried the other way", Sim.services.toList(), listOf("startService")); Sim.deny.remove("front")
        st.edgeOn = false; Sim.services.clear(); reach("onServiceConnected", r); some(); want("not when the bar is off", Sim.services.size, 0); st.edgeOn = true
        val r2 = ReachService(); reach("onServiceConnected", r2); reach("onUnbind", r); want("an old connection ending doesn't drop the new one", ReachService.on, true)
        live.set(null, null); Sim.awake = false; Sim.screen = intArrayOf(0, 0); st.hideLandscape = false; Sim.queue.clear()
    }
    guard("calendar ranges") {
        val t1 = System.currentTimeMillis(); settle(app.index); println("waited ${System.currentTimeMillis() - t1} ms for earlier loading")
        st.setGesture("in", "PANEL"); st.offTypes = emptySet(); st.offCalendars = emptySet(); st.hidden = emptySet(); st.showEvents = true; st.showReminders = false; st.showAllDay = true; st.aheadHours = 24; st.aheadMax = 20
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("calendar ok $what") else problems["calendar $what: wanted $w got $got"] = "calendar" }
        fun load(days: Int, hours: Int) { st.eventDays = days; st.aheadHours = hours; app.index.refreshEvents(); settle(app.index) }
        fun search() = app.index.items.filter { it.kind == Kind.EVENT && !it.quiet }.map { it.title }.toSet()
        load(3, 24); want("next 3 days", search(), setOf("Standup", "Dentist", "Birthday Sara")); want("panel next day", app.index.upcoming().map { it.title }.sorted(), listOf("Birthday Sara", "Standup"))
        load(3, 72); want("panel 3 days lists each repeat", app.index.upcoming().count { it.title == "Standup" }, 3)
        load(31, 24); want("next month", search(), setOf("Standup", "Dentist", "Birthday Sara", "Conference"))
        load(Agenda.FUTURE, 24); want("all future", search(), setOf("Standup", "Dentist", "Birthday Sara", "Conference", "Wedding", "King's Day"))
        load(Agenda.ALL, 24); want("all", search(), setOf("Standup", "Dentist", "Birthday Sara", "Conference", "Wedding", "King's Day", "Old trip", "Last week", "Old course"))
        want("search finds a past one", app.index.search("old trip").firstOrNull()?.title, "Old trip")
        load(3, -1); want("search stays at 3 days", search(), setOf("Standup", "Dentist", "Birthday Sara")); st.aheadMax = 200; want("panel all future", app.index.upcoming().map { it.title }.toSet(), setOf("Standup", "Dentist", "Birthday Sara", "Conference"))
        st.aheadMax = 20; st.showAllDay = false; want("without all-day", app.index.upcoming().any { it.title == "Birthday Sara" }, false); st.showAllDay = true
        st.aheadMax = 2; want("at most 2", app.index.upcoming().size, 2)
        st.offCalendars = setOf("2"); load(Agenda.FUTURE, 24); want("calendar switched off", "King's Day" in search(), false); st.offCalendars = emptySet()
        st.showEvents = false; load(Agenda.FUTURE, 24); want("panel off", app.index.upcoming().size, 0); want("search still on", "Dentist" in search(), true); st.showEvents = true
        st.aheadMax = 3; load(Agenda.FUTURE, 24)
    }
    guard("currencies") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("money ok $what") else problems["money $what: wanted $w got $got"] = "money" }
        st.prefs.edit().remove("currencies").putString("homeCurrency", "EUR").putString("otherCurrency", "PKR").apply(); want("old choice kept", st.currencies, listOf("EUR", "PKR"))
        st.rates = mapOf("EUR" to 1.0, "USD" to 1.25, "PKR" to 320.0, "BDT" to 130.0); st.ratesAt = System.currentTimeMillis(); st.currencies = listOf("EUR", "PKR", "BDT", "USD"); app.index.touch()
        fun got(q: String) = app.index.search(q).filter { it.key.startsWith("money") }.map { it.title }
        want("all of mine", got("100 usd"), listOf("80.00 EUR", "25,600.00 PKR", "10,400.00 BDT")); want("just one", got("100 usd to pkr"), listOf("25,600.00 PKR")); want("two asked", got("100 usd to pkr and eur"), listOf("25,600.00 PKR", "80.00 EUR")); want("my rare one", got("130 bdt").first(), "1.00 EUR")
        st.currencies = listOf("EUR"); app.index.touch(); want("only its own", got("20 eur"), emptyList<String>())
        val f = { page("currencies") }; st.currencies = listOf("EUR", "USD"); val p = f(); val sw = all(root(p)).filterIsInstance<android.widget.Switch>().first { Sim.s(it)["cd"].toString().startsWith("PKR") }
        (Sim.s(sw)["setOnCheckedChangeListener"] as android.widget.CompoundButton.OnCheckedChangeListener).onCheckedChanged(sw, true); want("switch adds", st.currencies, listOf("EUR", "USD", "PKR"))
    }
    guard("settings live with their app") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("home ok $what") else problems["home $what: wanted $w got $got"] = "home" }
        for ((f, t) in listOf("calendar" to "Calendar", "people" to "Contacts", "files" to "My Files", "calls" to "Phone", "phone" to "Settings", "lens" to "App 1", "spotify" to "Spotify")) want(f, app.index.homeOf(f)?.title, t)
        want("files opens the app page", PageActivity.open(app, "files").getStringExtra("page"), "app"); want("bar stays", PageActivity.open(app, "bar").getStringExtra("page"), "bar"); want("choose stays", PageActivity.open(app, "choose", "FILE").getStringExtra("page"), "choose")
        fun tags(p: PageActivity) = all(root(p)).mapNotNull { Sim.s(it)["tag"] as? String }
        for ((pkg, t) in listOf("com.samsung.android.calendar" to "Which events", "com.samsung.android.app.contacts" to "Who shows up", "com.sec.android.app.myfiles" to "Folders", "com.samsung.android.dialer" to "Missed calls", "com.android.settings" to "Which pages", "com.google.android.googlequicksearchbox" to "Show the Lens button")) want("$pkg page", t in tags(page("app", pkg)), true)
        want("other apps unchanged", tags(page("app", "com.x.app3")).any { it in listOf("Which events", "Folders", "Who shows up") }, false)
        val m = main(); all(root(m)).filterIsInstance<android.widget.EditText>().first().setText("how far ahead"); quick(); want("settings search finds it", "How far ahead" in all(root(m)).mapNotNull { Sim.s(it)["tag"] as? String }, true)
        Sim.homes = false; app.index.refresh(true); settle(app.index); want("no files app", PageActivity.open(app, "files").getStringExtra("page"), "files"); exercise({ page("apps") }, "apps without homes", 25); Sim.homes = true; app.index.refresh(true); settle(app.index)
    }
    guard("lens button") {
        fun want(what: String, got: Any?, w: Any?) { if (got == w) println("lens ok $what") else problems["lens $what: wanted $w got $got"] = "lens" }
        println("lens ways: " + Lens.ways(app).map { it.id })
        st.prefs.edit().putString("lensRoute", "photo").putBoolean("lensDirect", true).apply(); st.lensTap = "lens"; st.lensHold = "settings" // another route chosen in an earlier version
        val name = "com.google.x.DirectLensYoutubeActivity"
        fun by(p: PanelActivity, label: String) = all(root(p)).first { Sim.s(it)["cd"] == label }
        fun tap(label: String): Intent? { val p = panel(); Sim.lastStarted = null; val b = by(p, label); (Sim.s(b)["setOnClickListener"] as View.OnClickListener).onClick(b); return Sim.lastStarted as Intent? }
        want("always the direct screen first", Lens.ways(app).first().id, "screen:$name")
        want("tap opens the direct screen", tap("Google Lens")?.component?.className, name)
        run { val p = panel(); Sim.lastStarted = null; val b = by(p, "Google Lens"); (Sim.s(b)["setOnLongClickListener"] as View.OnLongClickListener).onLongClick(b); want("hold opens its settings", (Sim.lastStarted as Intent).getStringExtra("page"), "lens") }
        st.lensTap = "snap"; want("photo first", tap("Photo, then Lens")?.getStringExtra("way"), "camera")
        st.lensTap = "pick"; want("picture first", tap("Picture, then Lens")?.getStringExtra("way"), "photo")
        st.lensTap = "cam"; want("camera app", tap("Camera")?.action, "android.media.action.STILL_IMAGE_CAMERA")
        st.lensTap = "ask"; Sim.dialogs.clear(); tap("Ask each time"); want("asks", Sim.dialogs.size, 1); dialogs("lens ask")
        for (c in Lens.choices) { st.lensTap = c.id; exercise({ page("lens") }, "lens page with ${c.id}") }
        st.lensTap = "gone"; want("unknown choice is Lens", Lens.label(st.lensTap), "Google Lens"); st.lensTap = "lens"; st.lensHold = "settings"
    }
    for (a in EdgeAction.values()) guard("edge action $a") { app.act(a.name, true); quick() }
    guard("edge item") { app.act("item:" + st.pins[0], false) }; guard("edge gone") { app.act("item:none", false) }
    for (i in app.index.items.groupBy { it.kind }.flatMap { it.value.take(4) } + app.index.answers0("0612345678")) { guard("icon ${i.key}") { i.icon() }; guard("launch ${i.key}") { app.run(i, app, "q") }; for (c in i.children) { guard("icon ${c.key}") { c.icon() }; guard("launch ${c.key}") { app.run(c, app) } } }
    for (c in listOf(AssistSessionService().let { s -> { s.onNewSession(null); Unit } }, { SearchTile().onClick() }, { BootReceiver().onReceive(app, Intent()) }, { ReminderReceiver().onReceive(app, Intent("fire").putExtra("id", 1)) }, { ReminderReceiver().onReceive(app, Intent("later").putExtra("id", 1).putExtra("text", "x")) }, { SearchWidget().onUpdate(app, Sim.fresh(android.appwidget.AppWidgetManager::class.java) as android.appwidget.AppWidgetManager, intArrayOf(1)) })) guard("component") { c() }
    for (i in listOf(Intent("android.intent.action.SEND").putExtra("android.intent.extra.TEXT", "Listen https://open.spotify.com/album/1"), Intent("android.intent.action.PROCESS_TEXT"), Intent("android.intent.action.ASSIST"))) guard("inbox") { val x = InboxActivity(); Sim.s(x)["intent"] = i; create(x) }
    guard("spotify return") { val x = SpotifyReturn(); Sim.s(x)["intent"] = Intent(); create(x) }
    guard("badges") { val b = BadgeService(); b.onListenerConnected(); quick(); b.onListenerDisconnected(); quick() }
    pump()
    println("$presses presses, ${Sim.started.size} screens or apps opened, ${problems.size} different problems")
    for ((k, v) in problems) println("PROBLEM [$v] $k")
    for (l in Sim.logs.distinctBy { it.replace(Regex("\\d+"), "") }.take(25)) println("log: $l")
    System.exit(0)
}
fun Index.answers0(q: String) = search(q)
