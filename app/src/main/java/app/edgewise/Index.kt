package app.edgewise

import android.Manifest
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.UserHandle
import android.os.UserManager
import android.os.Environment
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.AttributeSet
import android.util.Log
import org.xmlpull.v1.XmlPullParser
import java.util.concurrent.Executors

enum class Kind(val bias: Double, val label: String) {
    APP(8.0, "Apps"), SHORTCUT(0.0, "App shortcuts"), TOOL(3.0, "Tools"), LIBRARY(1.0, "Spotify library"), CONTACT(3.0, "Contacts"), CONTACT_ACTION(-8.0, ""), EVENT(0.0, "Calendar events"), FILE(-6.0, "Files"),
    LINK(4.0, "Your own links"), BOOKMARK(-5.0, "Bookmarks"), NOTE(2.0, "Notes in Edgewise"), REMINDER(1.0, "Reminders in Edgewise"), SETTING(-3.0, "Phone settings"),
    CALL(0.0, ""), ANSWER(0.0, "")
}

/** One thing that can be launched. [icon] runs on a worker thread, [launch] on the main thread. */
class Item(
    val key: String,
    val title: String,
    val subtitle: String,
    val kind: Kind,
    val pkg: String? = null,
    val user: UserHandle? = null,
    val component: ComponentName? = null,
    keywords: String = "",
    val children: List<Item> = emptyList(),
    val icon: () -> Drawable?,
    val launch: (Context) -> Unit
) {
    val text = Search.Text(title, "$subtitle $keywords", later = kind == Kind.FILE || kind == Kind.BOOKMARK)
    /** When an event or reminder starts, for the "Next" list. */
    var at = 0L
    var until = 0L
    var phone: String? = null
    var phones: List<String> = emptyList()
    /** The buttons on a person's row. */
    var quick: List<Item>? = null
    /** A favourite person, or one of the common settings pages. */
    var starred = false
    /** Left out of search by a general rule, such as "favourites only". Still listed where you choose what shows. */
    var quiet = false
    var allDay = false
    /** A shortcut that types this into the panel and runs it. */
    var phrase: String? = null
    /** The picture on its small button, if it has one of its own. */
    var glyph = 0
    /** For missed calls: how many. */
    var count = 1
    /** Set for typed actions, which the panel carries out because they may need to ask something. */
    var command: Command? = null
}

/** Holds every searchable item in memory and keeps it fresh. */
class Index(private val app: App) {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val launcher = app.getSystemService(Context.LAUNCHER_APPS_SERVICE) as LauncherApps
    private val users = app.getSystemService(Context.USER_SERVICE) as UserManager
    private val pm = app.packageManager
    private val icons = Icons(app)
    fun glyph(id: Int) = icons.glyph(id)

    /** One source's items with a way to look them up, put together on the worker. [print] tells whether anything changed. */
    private class Part(val items: List<Item>, compare: Boolean) {
        val map = HashMap<String, Item>(items.size * 2).also { m -> for (i in items) { m[i.key] = i; for (c in i.children) m[c.key] = c } }
        val print = if (!compare) 0L else items.fold(7L) { h, i ->
            ((((h * 31 + i.key.hashCode()) * 31 + i.title.hashCode()) * 31 + i.subtitle.hashCode()) * 31 + i.text.all.hashCode()) * 31 + i.at + i.until * 7 + i.count + (if (i.quiet) 1 else 0) + (if (i.allDay) 2 else 0)
        }
    }

    private val parts = HashMap<String, Part>() // main thread only
    private var joined: List<Item>? = null
    val items: List<Item> get() = joined ?: parts.values.flatMap { it.items }.also { joined = it }
    private fun part(name: String): List<Item> = parts[name]?.items ?: emptyList()
    /** Every app on the phone, without going through the thousands of other items. */
    val apps: List<Item> get() = part("apps")
    var onChange: (() -> Unit)? = null
    private val loadedAt = HashMap<String, Long>()
    private val stale = HashSet<String>()
    private val watched = HashSet<String>()
    private var access = emptyList<Boolean>()
    private val soon = Runnable { refresh() }
    private val appsSoon = Runnable { load("apps") { apps() } }
    private var cached: Pair<String, List<Item>>? = null
    // Held in a field because SharedPreferences only keeps a weak reference.
    private val onPrefs = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> cached = null }

    init {
        app.store.prefs.registerOnSharedPreferenceChangeListener(onPrefs)
        launcher.registerCallback(object : LauncherApps.Callback() {
            override fun onPackageRemoved(p: String, u: UserHandle) = packages()
            override fun onPackageAdded(p: String, u: UserHandle) = packages()
            override fun onPackageChanged(p: String, u: UserHandle) = packages()
            override fun onPackagesAvailable(p: Array<String>, u: UserHandle, r: Boolean) = packages()
            override fun onPackagesUnavailable(p: Array<String>, u: UserHandle, r: Boolean) = packages()
            /** Called when an app changes its shortcuts. The old library this is built with doesn't list it, hence no "override". */
            @Suppress("unused", "UNUSED_PARAMETER") fun onShortcutsChanged(p: String, s: List<android.content.pm.ShortcutInfo>, u: UserHandle) = changed("shortcuts")
        }, main)
    }

    operator fun get(key: String): Item? { for (p in parts.values) p.map[key]?.let { return it }; return null }

    /** Something changed on the phone. It is read again when the panel opens, or right away if it is open now. */
    private fun changed(vararg what: String) {
        stale += what
        if (onChange != null) { main.removeCallbacks(soon); main.postDelayed(soon, 500) }
    }

    /** An app came, went or was updated. Updates arrive in bursts, often at night, so only the list of apps follows by itself, once they stop. */
    private fun packages() {
        IconLoader.clear()
        changed("apps", "settings", "links", "shortcuts", "contacts")
        main.removeCallbacks(appsSoon)
        main.postDelayed(appsSoon, 5000)
    }

    /** Asks to be told about changes, so contacts, calendar and calls aren't read again for nothing. */
    private fun watch(what: String, uri: Uri?, permission: String) {
        if (what in watched || uri == null || app.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return
        try {
            app.contentResolver.registerContentObserver(uri, true, object : android.database.ContentObserver(main) {
                override fun onChange(self: Boolean) = changed(what)
            })
            watched += what
        } catch (e: Exception) {
            Log.w("Edgewise", "Can't follow changes to $what", e)
        }
    }

    val deepShortcuts: Boolean
        get() = try { launcher.hasShortcutHostPermission() } catch (e: Exception) { false }

    /** Reads what may have changed since last time, and everything when [full] or when a permission was switched on or off. */
    fun refresh(full: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        val can = listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALENDAR, Manifest.permission.READ_CALL_LOG).map { app.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED } +
            Environment.isExternalStorageManager() + deepShortcuts + usageAllowed()
        val all = full || can != access
        access = can
        watch("contacts", ContactsContract.AUTHORITY_URI, Manifest.permission.READ_CONTACTS)
        watch("events", CalendarContract.CONTENT_URI, Manifest.permission.READ_CALENDAR)
        watch("calls", CallLog.CONTENT_URI, Manifest.permission.READ_CALL_LOG)
        fun due(what: String, minutes: Int): Boolean {
            val last = loadedAt[what]
            return (all || what in stale || last == null || now - last > minutes * 60_000L).also { if (it) { stale -= what; loadedAt[what] = now } }
        }
        if (due("apps", 360)) load("apps") { apps() }
        if (due("settings", 360)) load("settings") { settings() }
        if (due("contacts", if ("contacts" in watched) 360 else 10)) load("contacts") { contacts() }
        if (due("links", 360)) load("links") { links() + bookmarks() }
        if (due("files", 1)) load("files") { if (!filesChanged(all)) null else try { files() } catch (e: Exception) { filesAt = null; throw e } }
        if (due("spotify", 360)) refreshSpotify()
        if (due("tools", 360)) refreshTools()
        if (due("usage", 60)) loadUsage()
        Spotify.syncIfOld(app)
        // These also depend on the time of day, such as "Tomorrow" turning into "Today".
        if (due("events", 10)) load("events") { events() }
        if (due("calls", 10)) load("calls") { missedCalls() }
        if (due("notes", 10)) refreshNotes()
        loadOpened()
        if (app.store.online && System.currentTimeMillis() - app.store.ratesAt > 12 * 3_600_000L) Net.rates(app)
        if (due("shortcuts", if (deepShortcuts) 2 else 360)) load("shortcuts") { if (deepShortcuts) deepShortcuts() else staticShortcuts() }
    }

    /** Android counts every change to the files on the phone, so an unchanged count saves reading thousands of them. Worker only. */
    private fun filesChanged(force: Boolean): Boolean {
        val now = try { MediaStore.getVersion(app, "external_primary") + "/" + MediaStore.getGeneration(app, "external_primary") } catch (e: Exception) { null }
        val same = now != null && now == filesAt
        filesAt = now
        return force || !same
    }
    private var filesAt: String? = null

    fun refreshLinks() = load("links") { links() + bookmarks() }
    fun refreshSpotify() = load("spotify") { spotify() }
    fun refreshEvents() = load("events") { events() }
    fun refreshTools() = load("tools") {
        Toolbox.all.map { t ->
            Item("tool:${t.id}", t.title, if (t.id == "record" && RecordService.on) "Recording. Tap to stop." else "Tool", Kind.TOOL, keywords = t.words, icon = { icons.glyph(t.icon) }, launch = { Toolbox.run(t.id, it) })
        }
    }
    val tools: List<Item> get() = part("tools")
    fun refreshCalls() = load("calls") { missedCalls() }
    fun refreshNotes() = load("notes") { notes() + reminders() }

    /** Parts where what you see says everything about an item. If that is the same as before, the old list stays and nothing is redrawn. */
    private val comparable = setOf("events", "calls", "notes", "shortcuts") // not apps: after an update the old entry points to files that are gone

    private fun load(name: String, source: () -> List<Item>?) {
        worker.execute {
            val result = try { source()?.let { Part(it, name in comparable) } } catch (e: Exception) { Log.w("Edgewise", "Loading $name failed", e); null }
            if (result != null) main.post {
                val old = parts[name]
                if (old != null && name in comparable && (name != "shortcuts" || deepShortcuts) && old.print == result.print && old.items.size == result.items.size) return@post
                parts[name] = result
                if (name == "calls") { missedCount = result.items.sumOf { it.count }; dialer = Badges.dialer(app) }
                if (name == "files") narrowed = null
                joined = null
                cached = null
                onChange?.invoke()
            }
        }
    }

    var missedCount = 0
        private set
    var dialer: String? = null
        private set

    /** Time spent in each app over two weeks, from 0 to 1. Empty without usage access. */
    private var phoneUse: Map<String, Double> = emptyMap()

    fun usageAllowed(): Boolean = (app.getSystemService(Context.APP_OPS_SERVICE) as android.app.AppOpsManager)
        .checkOpNoThrow("android:get_usage_stats", Process.myUid(), app.packageName) == android.app.AppOpsManager.MODE_ALLOWED

    /** When each app last came to the front, however it was opened. Empty without usage access. */
    private var opened: Map<String, Long> = emptyMap()

    // ---- Habits ----------------------------------------------------------------------------------

    private val habitsFile get() = java.io.File(app.filesDir, "habits.txt")
    private var learning: Habits? = null // worker only
    private var lastSeen: Pair<String, Long>? = null // worker only: what is in front, and since when
    private var savedAt = 0L
    @Volatile private var ignored: Set<String> = emptySet()
    /** A copy for the main thread. */
    private var habits = Habits()
    private var boosts: Pair<Long, Map<String, Double>>? = null

    private fun learner(): Habits = learning ?: (try { Habits.read(habitsFile.readText()) } catch (e: java.io.IOException) { Habits() }).also { learning = it }

    private fun publish(force: Boolean) {
        val h = learner()
        h.fade(System.currentTimeMillis())
        val now = SystemClock.elapsedRealtime()
        if (force || savedAt == 0L || now - savedAt > 600_000) try { habitsFile.writeText(h.write()); savedAt = now } catch (e: java.io.IOException) { Log.w("Edgewise", "Habits not saved", e) }
        val c = h.copy()
        main.post { habits = c; boosts = null }
    }

    /** Remembers when something was opened from Edgewise. With usage access, openings of whole apps are already seen by the phone. */
    fun learn(i: Item) {
        if (i.kind == Kind.CALL || i.kind == Kind.EVENT || i.kind == Kind.REMINDER || i.kind == Kind.FILE) return
        worker.execute {
            if (i.kind != Kind.APP || !usageAllowed()) {
                val now = System.currentTimeMillis()
                learner().add(if (i.kind == Kind.APP && i.pkg != null) "p:${i.pkg}" else i.key, now, lastSeen?.takeIf { now - it.second < 600_000 }?.first)
                publish(true)
            }
        }
    }

    fun forgetHabits() = worker.execute {
        learning = Habits(until = System.currentTimeMillis())
        lastSeen = null
        publish(true)
    }

    private fun itemFor(key: String): Item? = if (key.startsWith("p:")) key.drop(2).let { p -> apps.firstOrNull { it.pkg == p && isMe(it.user ?: Process.myUserHandle()) } } else this[key]

    private fun likely(): List<Item> {
        val now = System.currentTimeMillis()
        val last = opened.entries.filter { it.key !in ignored && now - it.value < 600_000 }.maxByOrNull { it.value }?.key
        val off = app.store.hidden
        return habits.predict(now, last?.let { "p:$it" }).asSequence().filter { it != "p:$last" }.mapNotNull { itemFor(it) }.filter { it.key !in off && !it.quiet }.take(100).toList()
    }

    /** What you usually open around this time, best first. */
    fun suggested(n: Int, skip: Set<String>): List<Item> = if (!app.store.showNow) emptyList() else likely().filter { it.key !in skip }.take(n)

    /** A small push in search for what you probably want now. Worked out again every minute at most. */
    private fun boost(): Map<String, Double> {
        val minute = System.currentTimeMillis() / 60_000
        boosts?.takeIf { it.first == minute }?.let { return it.second }
        val m = if (app.store.usageRank) likely().take(8).mapIndexed { n, i -> i.key to 8.0 - n }.toMap() else emptyMap()
        boosts = minute to m
        return m
    }

    private var openedSoFar: Map<String, Long> = emptyMap() // worker only, like the next one
    private var openedUntil = 0L

    private fun loadOpened() = worker.execute {
        val found = HashMap<String, Long>(openedSoFar)
        try {
            if (!usageAllowed()) { found.clear(); openedUntil = 0L }
            else {
                val now = System.currentTimeMillis()
                val h = learner()
                if (ignored.isEmpty()) ignored = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0).map { it.activityInfo.packageName }.toSet() + app.packageName
                // The first time, start with everything the phone still remembers.
                val from = if (h.until == 0L) now - 14 * 86_400_000L else maxOf(minOf(openedUntil - 60_000, h.until), now - 3 * 86_400_000L)
                val log = (app.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager).queryEvents(from, now) // only what is new since last time
                val e = android.app.usage.UsageEvents.Event()
                while (log.hasNextEvent()) {
                    log.getNextEvent(e)
                    if (e.eventType != 1) continue // 1: a screen of this app came to the front
                    val p = e.packageName
                    val t = e.timeStamp
                    found[p] = t
                    if (p in ignored || p !in launchable) continue
                    val before = lastSeen
                    // Moving between screens of one app is one opening.
                    if (t > h.until && (before == null || before.first != "p:$p" || t - before.second > 1_800_000)) h.add("p:$p", t, before?.takeIf { t - it.second < 600_000 }?.first)
                    if (before == null || t >= before.second) lastSeen = "p:$p" to t
                }
                found.values.removeAll { it < now - 3 * 86_400_000L }
                openedUntil = now
                h.until = now
                publish(false)
            }
        } catch (e: Exception) {
            Log.w("Edgewise", "Recent apps not readable", e)
        }
        openedSoFar = found
        main.post { if (found != opened) { opened = found; touch() } }
    }

    /** Newest first: apps opened anywhere on the phone, and shortcuts or people opened from Edgewise. */
    fun recents(n: Int): List<Item> {
        val off = app.store.hidden
        val at = HashMap<Item, Long>()
        val mine = apps.filter { isMe(it.user ?: Process.myUserHandle()) }.groupBy { it.pkg }
        for ((p, t) in opened) mine[p]?.firstOrNull()?.let { at[it] = t }
        for ((k, t) in app.store.opened()) this[k]?.let { i ->
            if (i.kind != Kind.CALL && i.kind != Kind.EVENT && i.kind != Kind.REMINDER) at[i] = maxOf(at[i] ?: 0L, t)
        }
        return at.entries.filter { it.key.key !in off }.sortedByDescending { it.value }.take(n).map { it.key }
    }

    private fun loadUsage() = worker.execute {
        val found = HashMap<String, Double>()
        try {
            if (app.store.usageRank && usageAllowed()) {
                val now = System.currentTimeMillis()
                val m = app.getSystemService(Context.USAGE_STATS_SERVICE) as android.app.usage.UsageStatsManager
                for ((p, s) in m.queryAndAggregateUsageStats(now - 14 * 86_400_000L, now)) if (s.totalTimeInForeground > 30_000) found[p] = kotlin.math.ln(1.0 + s.totalTimeInForeground / 60_000.0)
                val top = found.values.maxOrNull() ?: 1.0
                for (k in found.keys.toList()) found[k] = found.getValue(k) / top
            }
        } catch (e: Exception) {
            Log.w("Edgewise", "Usage not readable", e)
        }
        main.post { if (found != phoneUse) { phoneUse = found; touch() } }
    }

    private fun spotify(): List<Item> {
        if (!isInstalled(Spotify.PKG)) return emptyList()
        return Spotify.saved(app).map { e ->
            Item("sp:${e.uri}", e.name, "Spotify", Kind.LIBRARY, Spotify.PKG, Process.myUserHandle(), keywords = "${e.kind} ${e.by}",
                icon = { icons.cover(e.image) { pm.getApplicationIcon(Spotify.PKG) } }, launch = { it.startActivity(view(e.uri).setPackage(Spotify.PKG).fresh()) })
        }
    }

    /** Something outside the index changed what a search shows, such as new currency rates. */
    fun touch() { cached = null; onChange?.invoke() }

    // ---- Sources -----------------------------------------------------------------------------

    private fun profiles(): List<UserHandle> = try { launcher.profiles } catch (e: Exception) { listOf(Process.myUserHandle()) }
    private fun serial(u: UserHandle) = users.getSerialNumberForUser(u)
    private fun isMe(u: UserHandle) = u == Process.myUserHandle()

    @Volatile private var launchable: Set<String> = emptySet()

    private fun apps(): List<Item> {
        val out = ArrayList<Item>()
        val mine = HashSet<String>()
        for (u in profiles()) {
            val list = try { launcher.getActivityList(null, u) } catch (e: Exception) { continue }
            for (a in list) {
                val cn = a.componentName
                if (cn.packageName == app.packageName) continue
                if (isMe(u)) mine += cn.packageName
                out += Item(
                    "app:${cn.flattenToShortString()}#${serial(u)}", a.label.toString(), if (isMe(u)) "" else "Other profile",
                    Kind.APP, cn.packageName, u, cn, aliases[cn.packageName] ?: "",
                    icon = { a.getBadgedIcon(0) },
                    launch = { launcher.startMainActivity(cn, u, null, null) }
                )
            }
        }
        launchable = mine
        return out
    }

    private fun appLabel(pkg: String): String = try {
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: PackageManager.NameNotFoundException) {
        pkg
    }

    /** Full access: includes personal shortcuts such as recent chats and playlists. Needs the assistant role. */
    private fun deepShortcuts(): List<Item> {
        val out = ArrayList<Item>()
        val labels = HashMap<String, String>()
        val density = app.resources.displayMetrics.densityDpi
        val flags = LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
            LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED
        for (u in profiles()) {
            fun ask(f: Int) = try {
                launcher.getShortcuts(LauncherApps.ShortcutQuery().setQueryFlags(f), u)
            } catch (e: Exception) { // locked profile, or the role was just taken away
                Log.w("Edgewise", "Shortcuts not readable", e)
                null
            }
            // Cached ones are the recent conversations that chat apps hand to the system.
            val list = ask(flags or LauncherApps.ShortcutQuery.FLAG_MATCH_CACHED) ?: ask(flags) ?: continue
            for (s in list) {
                if (!s.isEnabled || s.`package` == app.packageName) continue
                val label = (s.shortLabel ?: s.longLabel ?: continue).toString()
                val pkg = s.`package`
                val id = s.id
                out += Item(
                    "sc:$pkg/$id#${serial(u)}", label, labels.getOrPut(pkg) { appLabel(pkg) }, Kind.SHORTCUT, pkg, u,
                    keywords = s.longLabel?.toString() ?: "",
                    icon = { launcher.getShortcutIconDrawable(s, density) ?: pm.getApplicationIcon(pkg) },
                    launch = { launcher.startShortcut(pkg, id, null, null, u) }
                )
            }
        }
        return out.distinctBy { it.key }
    }

    /** Without the role, read the fixed shortcuts that apps declare in their own package. */
    private fun staticShortcuts(): List<Item> {
        val out = ArrayList<Item>()
        val me = Process.myUserHandle()
        val ns = "http://schemas.android.com/apk/res/android"
        for (a in launcher.getActivityList(null, me)) {
            val pkg = a.componentName.packageName
            if (pkg == app.packageName) continue
            try {
                val info = pm.getActivityInfo(a.componentName, PackageManager.GET_META_DATA)
                val xml = info.loadXmlMetaData(pm, "android.app.shortcuts") ?: continue
                val res = pm.getResourcesForApplication(pkg)
                val appName = a.label.toString()
                var id = ""
                var label = 0
                var iconId = 0
                var enabled = false
                var intent: Intent? = null
                while (true) {
                    val ev = xml.next()
                    if (ev == XmlPullParser.END_DOCUMENT) break
                    if (ev == XmlPullParser.START_TAG && xml.name == "shortcut") {
                        id = xml.getAttributeValue(ns, "shortcutId") ?: ""
                        label = xml.getAttributeResourceValue(ns, "shortcutShortLabel", 0)
                        iconId = xml.getAttributeResourceValue(ns, "icon", 0)
                        enabled = xml.getAttributeBooleanValue(ns, "enabled", true)
                        intent = null
                    } else if (ev == XmlPullParser.START_TAG && xml.name == "intent" && id.isNotEmpty()) {
                        intent = Intent.parseIntent(res, xml, xml as AttributeSet)
                    } else if (ev == XmlPullParser.END_TAG && xml.name == "shortcut") {
                        val go = intent
                        if (enabled && id.isNotEmpty() && label != 0 && go != null && canStart(go)) {
                            val icon = iconId
                            go.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                            out += Item(
                                "sc:$pkg/$id#${serial(me)}", res.getString(label), appName, Kind.SHORTCUT, pkg, me,
                                icon = { (if (icon != 0) res.getDrawable(icon, null) else null) ?: pm.getApplicationIcon(pkg) },
                                launch = { it.startActivity(go) }
                            )
                        }
                        id = ""
                    }
                }
                xml.close()
            } catch (e: Exception) {
                Log.d("Edgewise", "No readable shortcuts in $pkg: $e")
            }
        }
        return out.distinctBy { it.key }
    }

    private fun canStart(i: Intent): Boolean {
        val a = pm.resolveActivity(i, 0)?.activityInfo ?: return false
        return a.exported && (a.permission == null || app.checkSelfPermission(a.permission) == PackageManager.PERMISSION_GRANTED)
    }

    private class Person(val id: Long, val lookup: String, val name: String, val photo: String?, val starred: Boolean) {
        var phone: String? = null
        var phonePrimary = false
        var mail: String? = null
        val phones = LinkedHashMap<String, String>() // digits -> as written; the same number is often stored twice
        val apps = LinkedHashMap<String, Long>()
    }

    private fun contacts(): List<Item> {
        if (app.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val phoneType = ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE
        val mailType = ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE
        val types = listOf(phoneType, mailType) + chatTypes.keys
        val people = LinkedHashMap<String, Person>()
        app.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf("_id", "contact_id", "lookup", "display_name", "mimetype", "data1", "is_super_primary", "photo_thumb_uri", "starred"),
            "mimetype IN (${types.joinToString(",") { "?" }})", types.toTypedArray(), "display_name"
        )?.use { c ->
            while (c.moveToNext()) {
                val lookup = c.getString(2) ?: continue
                val name = c.getString(3) ?: continue
                val p = people.getOrPut(lookup) { Person(c.getLong(1), lookup, name, c.getString(7), c.getInt(8) != 0) }
                val type = c.getString(4)
                if (type == phoneType) {
                    val primary = c.getInt(6) != 0
                    val number = c.getString(5) ?: continue
                    p.phones.getOrPut(number.filter { it.isDigit() }.takeLast(9)) { number }
                    if (p.phone == null || (primary && !p.phonePrimary)) { p.phone = number; p.phonePrimary = primary }
                } else if (type == mailType) { if (p.mail == null) p.mail = c.getString(5) }
                else if (type !in p.apps) p.apps[type] = c.getLong(0)
            }
        }
        val installed = chatTypes.values.map { it.second }.distinct().filter { isInstalled(it) }.toSet()
        return people.values.map { p -> person(p, installed) }
    }

    private fun person(p: Person, installed: Set<String>): Item {
        val photo = { icons.contact(p.name, p.photo) }
        val kids = ArrayList<Item>()
        fun kid(id: String, title: String, what: String, badge: () -> Drawable?, pkg: String?, go: (Context) -> Unit) {
            kids += Item("ca:${p.lookup}|$id", title, what, Kind.CONTACT_ACTION, pkg,
                icon = { icons.badged(photo(), badge()) }, launch = go)
        }
        p.phone?.let { number ->
            kid("call", p.name, "Call", { icons.glyph(R.drawable.ic_call) }, null) { call(it, number) }
            kid("sms", p.name, "Text message", { icons.glyph(R.drawable.ic_sms) }, null) {
                sms(it, number, "")
            }
        }
        for ((type, dataId) in p.apps) {
            val (what, pkg) = chatTypes[type] ?: continue
            if (pkg !in installed) continue
            kid(type, p.name, what, { pm.getApplicationIcon(pkg) }, pkg) {
                it.startActivity(Intent(Intent.ACTION_VIEW).setPackage(pkg).fresh()
                    .setDataAndType(ContentUris.withAppendedId(ContactsContract.Data.CONTENT_URI, dataId), type))
            }
        }
        p.mail?.let { m ->
            kid("mail", p.name, "Email", { icons.glyph(R.drawable.ic_mail) }, null) { it.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", m, null)).fresh()) }
        }
        // Further numbers only show in the long-press menu.
        for ((digits, number) in p.phones) if (digits != p.phone?.filter { it.isDigit() }?.takeLast(9))
        {
            kid("call:$digits", p.name, "Call $number", { icons.glyph(R.drawable.ic_call) }, null) { call(it, number) }
            kid("sms:$digits", p.name, "Text $number", { icons.glyph(R.drawable.ic_sms) }, null) { sms(it, number, "") }
        }
        val key = "contact:${p.lookup}"
        val st = app.store
        fun chosen(what: String, general: String, last: String) = listOf(st.contactChoice(key, what), general, last).firstNotNullOfOrNull { id -> kids.firstOrNull { it.key.endsWith("|$id") } }
        val caller = chosen("call", st.contactCall, "call")
        val writer = chosen("message", st.contactMessage, "sms") ?: kids.firstOrNull { isMessage(it) }
        val also = kids.firstOrNull { it.pkg != null && it !== caller && it !== writer && isMessage(it) } ?: kids.firstOrNull { it.key.endsWith("|mail") && it !== writer }
        val card = { c: Context -> c.startActivity(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.getLookupUri(p.id, p.lookup)).fresh()) }
        val tap = when (st.contactChoice(key, "tap").ifEmpty { st.contactTap }) { "call" -> caller?.launch; "message" -> writer?.launch; else -> null } ?: card
        return Item(key, p.name, "Contact", Kind.CONTACT, children = kids, icon = photo, launch = tap).also {
            it.phone = p.phone
            it.phones = p.phones.values.toList()
            it.quick = listOfNotNull(caller, writer, also)
            it.starred = p.starred
            it.quiet = !byRule(it) && key !in st.picked
        }
    }

    /** Chat and call apps on this phone that contacts can be reached with. */
    fun chatOptions(): List<Pair<String, String>> = chatTypes.filter { isInstalled(it.value.second) }.map { it.key to it.value.first }

    /** Whether the general rule for its kind lets this item show. */
    fun byRule(i: Item) = when (i.kind) {
        Kind.CONTACT -> when (app.store.contactMode) { "all" -> true; "starred" -> i.starred; else -> false }
        Kind.SETTING -> app.store.settingScope == "all" || i.starred
        else -> true
    }
    fun refreshSettings() = load("settings") { settings() }
    fun isCall(i: Item) = i.key.substringAfterLast('|').let { it == "call" || it.startsWith("call:") || it.contains("voip") }
    fun isMessage(i: Item) = !isCall(i)
    fun refreshContacts() = load("contacts") { contacts() }
    fun refreshFiles() = load("files") { files() }

    /** The well-known pages first, then every other page that the phone's settings apps let others open. */
    private fun settings(): List<Item> {
        val known = knownSettings().onEach { it.starred = true }
        val picked = app.store.picked
        val seen = known.map { Search.norm(it.title) }.toMutableSet()
        val out = ArrayList(known)
        for (pkg in listOf("com.android.settings", "com.samsung.accessibility", "com.samsung.android.lool", "com.samsung.android.sm_cn", "com.samsung.android.net.wifi.wifiguider")) {
            val acts = try { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities } catch (e: Exception) { null } ?: continue
            val own = Search.norm(appLabel(pkg))
            for (a in acts) {
                if (!a.exported || !a.enabled || a.permission != null && app.checkSelfPermission(a.permission) != PackageManager.PERMISSION_GRANTED) continue
                val title = a.loadLabel(pm).toString().trim()
                val n = Search.norm(title)
                if (n.length < 3 || n == own || title.contains("com.") || !seen.add(n)) continue
                val i = Intent(Intent.ACTION_MAIN).setClassName(pkg, a.name).fresh()
                out += Item("set:$pkg/${a.name}", title, "Settings", Kind.SETTING, keywords = a.name.substringAfterLast('.').substringAfterLast('$').removeSuffix("Activity").replace(Regex("(\\p{Ll})(\\p{Lu})"), "$1 $2"),
                    icon = { pm.getApplicationIcon(pkg) }, launch = { it.startActivity(i) })
                    .also { it.quiet = !byRule(it) && it.key !in picked }
            }
        }
        return out
    }

    private fun knownSettings(): List<Item> = settingPages.mapNotNull { (title, action, words) ->
        val i = Intent(action).fresh()
        if (!canStart(i)) null
        else Item("set:$action", title, "Settings", Kind.SETTING, keywords = words,
            icon = { pm.getApplicationIcon("com.android.settings") }, launch = { it.startActivity(i) })
    }

    private fun links(): List<Item> {
        val browsers = handlers("https://example.com/")
        return app.store.links.filter { !it.isSearch }.map { l ->
            if (l.url.startsWith("do:")) return@map Item("link:${l.id}", l.name, "Typed action", Kind.LINK, icon = { icons.link(l) },
                launch = { it.startActivity(PanelActivity.intent(it, true, false).putExtra("text", l.url.drop(3)).putExtra("go", true)) }).also { it.phrase = l.url.drop(3) }
            if (l.url.startsWith("intent:")) {
                val pkg = intentOf(l.url)?.let { it.component?.packageName ?: it.`package` ?: pm.resolveActivity(it, 0)?.activityInfo?.packageName }
                return@map Item("link:${l.id}", l.name, if (pkg != null && isInstalled(pkg)) appLabel(pkg) else "Shortcut", Kind.LINK, pkg,
                    icon = { icons.saved(l.id) ?: if (pkg != null) pm.getApplicationIcon(pkg) else icons.link(l) }, launch = { open(it, l.url) })
            }
            // A saved album or playlist belongs to the app that opens its address.
            val owner = (handlers(l.url) - browsers).firstOrNull()
            val what = Regex("open\\.spotify\\.com/(?:intl-\\w+/)?(album|playlist|artist|track|show|episode)/").find(l.url)?.groupValues?.get(1)?.replaceFirstChar { it.uppercase() }
            Item("link:${l.id}", l.name, if (owner != null) listOfNotNull(what, appLabel(owner)).joinToString(" in ") else hostOf(l.url), Kind.LINK, owner,
                icon = { if (owner != null) pm.getApplicationIcon(owner) else siteIcon(l.url, l.name) },
                launch = { c -> try { if (owner == null) open(c, l.url) else c.startActivity(view(l.url).setPackage(owner).fresh()) } catch (e: android.content.ActivityNotFoundException) { open(c, l.url) } })
        }
    }

    private fun intentOf(url: String): Intent? = try { Intent.parseUri(url, Intent.URI_INTENT_SCHEME).apply { selector = null } } catch (e: java.net.URISyntaxException) { null }

    private fun handlers(url: String): Set<String> = pm.queryIntentActivities(view(url).addCategory(Intent.CATEGORY_BROWSABLE), PackageManager.MATCH_ALL)
        .map { it.activityInfo.packageName }.filter { it != app.packageName }.toSet()

    /** Calls missed in the last day that you haven't returned or had since. */
    private fun missedCalls(): List<Item> {
        if (!app.store.showMissed || app.checkSelfPermission(Manifest.permission.READ_CALL_LOG) != PackageManager.PERMISSION_GRANTED) return emptyList()
        class Missed(val number: String, val name: String?, val at: Long) { var n = 1; var open = true }
        val seen = LinkedHashMap<String, Missed?>()
        app.contentResolver.query(CallLog.Calls.CONTENT_URI, arrayOf("number", "name", "date", "type", "new"), "date > ?",
            arrayOf("${System.currentTimeMillis() - 86_400_000L}"), "date DESC")?.use { c ->
            while (c.moveToNext()) {
                val number = c.getString(0)?.takeIf { s -> s.any { it.isDigit() } } ?: continue
                val id = number.filter { it.isDigit() }.takeLast(9)
                // "new" turns 0 once the call is seen in the Phone app; a missing value counts as unseen.
                val missed = c.getInt(3) == CallLog.Calls.MISSED_TYPE && (c.isNull(4) || c.getInt(4) != 0)
                if (id !in seen) seen[id] = if (missed) Missed(number, c.getString(1)?.takeIf { it.isNotBlank() }, c.getLong(2)) else null
                else seen[id]?.let { if (missed && it.open) it.n++ else it.open = false }
            }
        }
        return seen.values.filterNotNull().map { m ->
            val title = m.name ?: m.number
            val sms = Item("call:${m.number}@${m.at}|sms", title, "Text message", Kind.CALL, icon = { icons.glyph(R.drawable.ic_sms) }, launch = { sms(it, m.number, "") })
            val back = Item("call:${m.number}@${m.at}|call", title, "Call back", Kind.CALL, icon = { icons.glyph(R.drawable.ic_call) }, launch = { call(it, m.number) })
            Item("call:${m.number}@${m.at}", title, Tools.moment(m.at, false) + if (m.n > 1) ", ${m.n} times" else "", Kind.CALL, children = listOf(back, sms),
                icon = { icons.contact(title, null) }, launch = { call(it, m.number) }).also { it.count = m.n }
        }
    }

    /** With notification access, a missed call goes once its notification is gone, wherever it was cleared. */
    fun missed(): List<Item> { if (!Badges.callNotice) return emptyList(); val off = app.store.hidden + app.store.dismissed; return part("calls").filter { it.key !in off }.take(3) }

    private fun bookmarks(): List<Item> = app.store.bookmarks.map { (name, url) ->
        Item("bm:$url", name, hostOf(url), Kind.BOOKMARK, icon = { icons.glyph(R.drawable.ic_bookmark) }, launch = { open(it, url) })
    }

    private fun files(): List<Item> {
        if (!Environment.isExternalStorageManager()) return emptyList()
        val out = ArrayList<Item>()
        val off = app.store.offFolders
        val found = HashMap<String, Int>()
        val offKinds = app.store.offFileKinds
        val dots = app.store.dotFiles
        val oldest = if (app.store.fileDays == 0) 0L else System.currentTimeMillis() / 1000 - app.store.fileDays * 86_400L
        val base = MediaStore.Files.getContentUri("external")
        app.contentResolver.query(base, arrayOf("_id", "_display_name", "mime_type", "relative_path", "date_modified"),
            "mime_type IS NOT NULL", null, "date_modified DESC")?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val folder = c.getString(3) ?: ""
                if (!dots && (name.startsWith(".") || folder.startsWith(".") || folder.contains("/."))) continue
                found[folder] = (found[folder] ?: 0) + 1
                if (out.size >= 15000 || off.any { folder.startsWith(it) }) continue
                val uri = ContentUris.withAppendedId(base, c.getLong(0))
                val type = c.getString(2)
                val changed = c.getLong(4)
                if (changed < oldest || fileKind(type) in offKinds) continue
                out += Item("file:${c.getLong(0)}", name, folder.trimEnd('/').ifEmpty { "Phone storage" }, Kind.FILE,
                    icon = { icons.glyph(fileIcon(type)) }, launch = {
                        it.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).fresh().addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    })
            }
        }
        main.post { folders = found }
        return out
    }

    val fileKinds = listOf("Documents", "Images", "Videos", "Audio", "Archives", "App installers", "Other files")
    private val archives = Regex("zip|rar|7z|tar|compressed")
    private val documents = Regex("pdf|word|excel|powerpoint|officedocument|opendocument|epub|rtf|json|xml")
    private fun fileKind(mime: String) = when {
        mime.startsWith("image/") -> "Images"
        mime.startsWith("video/") -> "Videos"
        mime.startsWith("audio/") -> "Audio"
        mime == "application/vnd.android.package-archive" -> "App installers"
        archives.containsMatchIn(mime) -> "Archives"
        mime.startsWith("text/") || documents.containsMatchIn(mime) -> "Documents"
        else -> "Other files"
    }
    private fun fileIcon(mime: String) = when (fileKind(mime)) { "Images" -> R.drawable.ic_image; "Videos", "Audio" -> R.drawable.ic_play; "Archives" -> R.drawable.ic_grid; else -> R.drawable.ic_file }

    /** Every folder that holds files, with how many. Includes the ones left out of search. */
    var folders: Map<String, Int> = emptyMap()
        private set

    /** The folders directly inside [parent] ("" for the top), with the number of files in and below each. */
    fun foldersIn(parent: String): Map<String, Int> {
        val out = java.util.TreeMap<String, Int>(String.CASE_INSENSITIVE_ORDER)
        for ((path, n) in folders) if (path.startsWith(parent) && path.length > parent.length) {
            val child = parent + path.substring(parent.length).substringBefore('/') + "/"
            out[child] = (out[child] ?: 0) + n
        }
        return out
    }

    private fun events(): List<Item> {
        if (app.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val st = app.store
        val now = java.util.Calendar.getInstance()
        val days = st.eventDays
        val year = 365 * 86_400_000L
        val today = Agenda.midnight(now, 0)
        // Repeating events are worked out by the calendar for one period; a year either way is plenty. Single events beyond it are read separately.
        val from = if (days == Agenda.ALL) today - year else today - 86_400_000L
        val searchEnd = if (days < 0) Long.MAX_VALUE else Agenda.midnight(now, days + 1)
        val wanted = if (st.showEvents) maxOf(searchEnd, Agenda.panelEnd(now.timeInMillis, st.aheadHours)) else searchEnd
        val to = minOf(wanted, today + year)
        val off = st.offCalendars
        val found = ArrayList<Happening>()
        fun read(uri: Uri, id: String, start: String, end: String, where: String, order: String, skip: Set<Long>) {
            app.contentResolver.query(uri, arrayOf(id, "title", start, end, "allDay", "eventLocation", "calendar_id"), where, null, order)?.use { c ->
                var n = 0
                while (c.moveToNext() && n < 3000) {
                    val title = c.getString(1)?.trim()
                    if (title.isNullOrEmpty() || c.getLong(0) in skip || c.getLong(6).toString() in off) continue
                    val allDay = c.getInt(4) != 0
                    val raw = c.getLong(2)
                    val until = if (c.isNull(3)) raw else c.getLong(3)
                    found += Happening(c.getLong(0), title, if (allDay) Agenda.local(raw) else raw, if (allDay) Agenda.local(until) else until, allDay, c.getString(5)?.trim()?.lines()?.first() ?: "", raw, until)
                    n++
                }
            }
        }
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon()
        ContentUris.appendId(uri, from)
        ContentUris.appendId(uri, to)
        read(uri.build(), "event_id", "begin", "end", "visible = 1", "begin", emptySet())
        if (wanted > to || days == Agenda.ALL) {
            val rest = "deleted = 0 AND visible = 1 AND (eventStatus IS NULL OR eventStatus != 2)"
            read(CalendarContract.Events.CONTENT_URI, "_id", "dtstart", "dtend", if (days == Agenda.ALL) rest else "$rest AND dtstart >= $to", if (days == Agenda.ALL) "dtstart DESC" else "dtstart", found.map { it.id }.toSet())
        }
        return Agenda.arrange(found, now, days, if (st.showEvents) st.aheadHours else 0).map { (h, inSearch) ->
            Item("event:${h.id}@${h.raw}", h.title, Tools.moment(h.raw, h.allDay) + if (h.place.isEmpty()) "" else ", ${h.place}", Kind.EVENT,
                icon = { icons.glyph(R.drawable.ic_event) }, launch = {
                    it.startActivity(Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, h.id)).fresh()
                        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, h.raw).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, h.rawEnd))
                }).also { it.quiet = !inSearch; it.allDay = h.allDay; it.at = h.begin; it.until = h.end }
        }
    }

    private fun notes(): List<Item> = app.store.notes.map { n ->
        Item("note:${n.id}", n.text.lines().first().take(80), "Note", Kind.NOTE, keywords = n.text,
            icon = { icons.glyph(R.drawable.ic_note) }, launch = { it.startActivity(MainActivity.show(it, "note", n.id)) })
    }

    private fun reminders(): List<Item> = app.store.reminders.sortedBy { it.at }.map { r ->
        Item("rem:${r.id}", r.text, "Reminder, " + Tools.moment(r.at, false), Kind.REMINDER,
            icon = { icons.glyph(R.drawable.ic_alarm) }, launch = { it.startActivity(MainActivity.show(it, "reminder", r.id.toString())) })
            .apply { at = r.at; until = r.at + 3_600_000 }
    }

    /** Events and reminders that are coming up, as far ahead as the user chose. */
    fun upcoming(): List<Item> {
        val now = System.currentTimeMillis()
        val s = app.store
        val off = s.hidden + s.dismissed
        return (part("events") + part("notes")).filter { it.at > 0 && it.until > now && it.at < Agenda.panelEnd(now, s.aheadHours) && it.key !in off &&
            if (it.kind == Kind.EVENT) s.showEvents && (s.showAllDay || !it.allDay) else s.showReminders }.sortedBy { it.at }.take(s.aheadMax)
    }

    // ---- Built from the query ------------------------------------------------------------------

    private fun copyable(key: String, title: String, detail: String, icon: () -> Drawable) = Item(key, title, detail, Kind.ANSWER, icon = icon, launch = {
        val cb = it.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        cb.setPrimaryClip(android.content.ClipData.newPlainText(OWN_CLIP, title))
    })

    private fun command(c: Command): List<Item> {
        val alarm = { icons.glyph(R.drawable.ic_alarm) }
        val cal = { icons.glyph(R.drawable.ic_event) }
        fun again(r: String) = if (r.isEmpty()) "" else ", " + Actions.repeatText(r)
        fun act(key: String, title: String, detail: String, icon: () -> Drawable, done: Command = c) =
            listOf(Item("do:$key", title, detail, Kind.ANSWER, icon = icon, launch = {}).also { it.command = done })
        return when (c) {
            is Command.Timer -> act("timer", "Start timer: " + span(c.seconds), c.label.ifEmpty { "Clock" }, alarm)
            is Command.Alarm -> act("alarm", "Set alarm: %02d:%02d".format(c.hour, c.minute), listOf(c.label, Actions.daysText(c.days)).filter { it.isNotEmpty() }.joinToString(", ").ifEmpty { "Clock" }, alarm)
            is Command.Remind -> act("remind", "Remind me: ${c.text}", if (c.at == null) "Choose a time" else Tools.moment(c.at, false) + again(c.repeat), alarm)
            is Command.Event -> act("event", "Add event: ${c.text}", (if (c.allDay) Tools.day(c.at) + ", all day" else Tools.moment(c.at, false) + ", " + span(c.minutes * 60)) + again(c.repeat), cal)
            is Command.Note -> act("note", "Save note: ${c.text}", app.store.destNote.let { d -> if (d.isEmpty()) "Choose a notes app" else Dests.label(app, d) }, { icons.glyph(R.drawable.ic_note) })
            is Command.Travel -> listOf(travel(c))
            is Command.Navigate -> listOf(Item("do:navigate", "Navigate to ${c.place}", "Maps", Kind.ANSWER, icon = { mapsIcon() }, launch = {
                val i = view("google.navigation:q=" + Uri.encode(c.place)).fresh()
                try { it.startActivity(i) } catch (e: android.content.ActivityNotFoundException) { it.startActivity(view("geo:0,0?q=" + Uri.encode(c.place)).fresh()) }
            }).also { it.quick = listOf(small("transit", c.place, "Public transport to", R.drawable.ic_train) { x -> directions(x, "", c.place, "transit") }) })
            is Command.Play -> {
                val pkg = when (c.on) { "spotify" -> "com.spotify.music"; "youtube" -> "com.google.android.youtube"; "youtube music" -> "com.google.android.apps.youtube.music"; else -> null }
                listOf(Item("do:play", "Play ${c.query}", if (pkg != null && isInstalled(pkg)) appLabel(pkg) else "Music app", Kind.ANSWER, icon = { if (pkg != null && isInstalled(pkg)) pm.getApplicationIcon(pkg) else icons.glyph(R.drawable.ic_play) }, launch = {
                    val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*").putExtra("query", c.query).fresh()
                    if (pkg != null && isInstalled(pkg)) i.setPackage(pkg)
                    it.startActivity(i)
                }))
            }
            is Command.Person -> people(c)
        }
    }

    private fun mapsIcon(): Drawable = if (isInstalled(MAPS)) pm.getApplicationIcon(MAPS) else icons.glyph(R.drawable.ic_place)

    /** A round button next to a result. */
    private fun small(id: String, title: String, what: String, picture: Int, go: (Context) -> Unit) = Item("small|$id", title, what, Kind.ANSWER, icon = { icons.glyph(picture) }, launch = go).also { it.glyph = picture }

    /** Google Maps with the trip filled in. Without a start it begins where you are. */
    private fun directions(c: Context, from: String, to: String, by: String) {
        val i = view("https://www.google.com/maps/dir/?api=1" + (if (from.isEmpty()) "" else "&origin=" + Uri.encode(from)) + "&destination=" + Uri.encode(to) + "&travelmode=" + by).fresh()
        try { c.startActivity(Intent(i).setPackage(MAPS)) } catch (e: android.content.ActivityNotFoundException) { c.startActivity(i) }
    }

    private fun travel(c: Command.Travel): Item {
        val how = when (c.by) { "transit" -> "Public transport"; "bicycling" -> "Cycle"; else -> "Walk" }
        return Item("do:travel", how + (if (c.from.isEmpty()) "" else " from ${c.from}") + " to ${c.to}", "Google Maps" + if (c.at == null) "" else ". Set ${Tools.moment(c.at, false)} there, Maps doesn't take it over", Kind.ANSWER,
            icon = { mapsIcon() }, launch = { directions(it, c.from, c.to, c.by) })
    }

    /** Stands in for copied text that hasn't been read yet. */
    fun clipQuestion() = listOf(Item("clip|read", "You copied something", "Tap to see what you can do with it", Kind.ANSWER, icon = { icons.glyph(R.drawable.ic_file) }, launch = {}))

    /** What you can do with the text you just copied. Nothing is kept or sent anywhere. */
    fun copied(text: String, address: Float): List<Item> {
        val s = app.store
        val found = safely { Copied.find(text, java.util.Calendar.getInstance(), s.rates.keys, s.currencies, address) } ?: emptyList()
        val out = ArrayList<Item>()
        for (f in found) when (f.what) {
            Copied.What.PHONE -> Dial.parse(f.text)?.let { n -> out += part("contacts").firstOrNull { p -> p.phones.any { Dial.matches(n.digits, it) } } ?: dial(n) }
            Copied.What.LINK -> out += Item("clip:${f.text}", "Open ${hostOf(f.text).removePrefix("www.")}", f.text, Kind.ANSWER, icon = { siteIcon(f.text, hostOf(f.text), online = false) }, launch = { open(it, f.text) })
                .also { it.quick = listOf(small("keep", f.text, "Save link", R.drawable.ic_bookmark) { c -> c.startActivity(MainActivity.show(c, "linkUrl", f.text)) }) }
            Copied.What.MAIL -> out += Item("clip:${f.text}", "Email ${f.text}", "Email", Kind.ANSWER, icon = { icons.glyph(R.drawable.ic_mail) }, launch = { it.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", f.text, null)).fresh()) })
            Copied.What.PLACE -> out += command(Command.Navigate(f.text))
            Copied.What.AMOUNT -> out += money(f.text).take(3)
            Copied.What.EVENT -> safely { Phrases.parse(f.text, java.util.Calendar.getInstance()) }?.let { out += command(it) }
        }
        // Anything else may be private, so it isn't shown, only offered.
        if (out.isEmpty()) out += Item("clip|paste", "Use the text you copied", "Tap to search for it", Kind.ANSWER, icon = { icons.glyph(R.drawable.ic_search) }, launch = {})
            .also { it.quick = listOf(small("note", "copied text", "Save as note:", R.drawable.ic_note) {}.also { n -> n.command = Command.Note(text.trim().take(5000)) }) }
        return out.distinctBy { it.key }.take(4)
    }

    private fun people(c: Command.Person): List<Item> {
        val q = Search.norm(c.name)
        val child = when (c.verb) { "message" -> ""; "call" -> "|call"; "text" -> "|sms"; "whatsapp" -> "|vnd.android.cursor.item/vnd.com.whatsapp.profile"
            "signal" -> "|vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact"; else -> "|vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile" }
        return items.filter { it.kind == Kind.CONTACT }.map { it to Search.score(q, it.text) }.filter { it.second >= 60 }
            .sortedByDescending { it.second + Search.usageBoost(app.store.uses(it.first.key)) }.take(2).mapNotNull { (p, _) ->
                // "call" and "message" follow what was chosen for this person.
                val k = (when (c.verb) { "call" -> p.quick?.firstOrNull { isCall(it) }; "message" -> p.quick?.firstOrNull { isMessage(it) }; else -> p.children.firstOrNull { it.key.endsWith(child) } }) ?: return@mapNotNull null
                val text = k.key.contains("|sms")
                val whatsapp = k.key.endsWith("com.whatsapp.profile")
                val number = p.phone
                if (c.message.isEmpty() || number == null || !text && !whatsapp) k
                else Item(k.key + "|msg", "${p.title}: ${c.message}", k.subtitle, Kind.ANSWER, icon = k.icon, launch = {
                    if (text) sms(it, number, c.message)
                    else it.startActivity(whatsapp(number, c.message))
                })
            }
    }

    private fun whatsapp(number: String, text: String): Intent {
        val country = (app.getSystemService(Context.TELEPHONY_SERVICE) as android.telephony.TelephonyManager).simCountryIso.ifEmpty { "nl" }.uppercase()
        val full = android.telephony.PhoneNumberUtils.formatNumberToE164(number, country) ?: number
        return view("https://wa.me/" + full.filter { d -> d.isDigit() } + if (text.isEmpty()) "" else "?text=" + Uri.encode(text)).setPackage("com.whatsapp").fresh()
    }

    /** A typed number: call it, or use the buttons to text it, message it or save it. */
    private fun dial(n: Dial.Number): Item {
        fun small(id: String, what: String, icon: Int, go: (Context) -> Unit) = Item("dial|$id", n.shown, what, Kind.ANSWER, icon = { icons.glyph(icon) }, launch = go)
        val kids = arrayListOf(small("sms", "Text message", R.drawable.ic_sms) { sms(it, n.digits, "") })
        if (n.digits.length >= 8 && isInstalled("com.whatsapp")) kids += Item("dial|wa", n.shown, "WhatsApp", Kind.ANSWER, "com.whatsapp", icon = { pm.getApplicationIcon("com.whatsapp") }, launch = { it.startActivity(whatsapp(n.digits, "")) })
        kids += small("save", "Save contact", R.drawable.ic_add) {
            it.startActivity(Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, n.digits).fresh())
        }
        return Item("dial", "Call ${n.shown}", "Phone", Kind.ANSWER, icon = { icons.glyph(R.drawable.ic_call) }, launch = { call(it, n.digits) }).also { it.quick = kids }
    }

    /** The amount in every currency that was asked for, or in all of the user's own. */
    private fun money(raw: String): List<Item> {
        val s = app.store
        val rates = s.rates
        val mine = s.currencies
        val ask = Money.parse(raw, rates.keys, mine) ?: return emptyList()
        val to = ask.to.ifEmpty { mine } - ask.from
        if (to.isEmpty()) return emptyList()
        val icon = { icons.glyph(R.drawable.ic_money) }
        if (rates.isEmpty()) return listOf(Item("money", "${Money.show(ask.amount, ask.from)} in ${to.joinToString(", ")}",
            if (s.online) "Getting rates. This needs a connection the first time." else "Turn on live rates in settings", Kind.ANSWER, icon = icon, launch = { Net.rates(app) }))
        val rate = Money.show(ask.amount, ask.from) + ", rate of " + Tools.day(s.ratesAt).let { if (it.endsWith("day")) it.lowercase() else it }
        return to.mapNotNull { code -> Money.convert(ask, code, rates)?.let { copyable("money:$code", Money.show(it, code), rate, icon) } }
    }

    private fun span(s: Int) = listOf(s / 3600 to "h", s / 60 % 60 to "min", s % 60 to "s").filter { it.first > 0 }.joinToString(" ") { "${it.first} ${it.second}" }

    /** "yt cats": an engine's trigger word followed by what to search for. */
    private fun engineCall(raw: String): Item? {
        val word = raw.trimStart().substringBefore(' ').lowercase()
        val rest = raw.trimStart().substringAfter(' ', "").trim()
        if (rest.isEmpty()) return null
        val key = app.store.aliases[word]
        val e = allEngines(rest).firstOrNull { if (key != null) it.key == key else builtInWord(it) == word } ?: return null
        return Item(e.key, "Search ${e.title}: $rest", "", Kind.ANSWER, icon = e.icon, launch = e.launch)
    }

    fun builtInWord(engine: Item): String? = engineList.firstOrNull { "engine:${it.name}" == engine.key }?.word

    /** An odd sentence should cost one answer, never the whole app. */
    private fun <T> safely(f: () -> T?): T? = try { f() } catch (e: Exception) { Log.w("Edgewise", "Couldn't read that sentence", e); null }

    /** Answers that should come first, and guesses that should only follow a good match. */
    private fun answers(raw: String): Pair<List<Item>, List<Item>> {
        val out = ArrayList<Item>()
        val maybe = ArrayList<Item>()
        val off = app.store.offTypes
        engineCall(raw)?.let { out += it }
        if ("ACTIONS" !in off) safely { Phrases.parse(raw, java.util.Calendar.getInstance()) }?.let { c -> (if (c.sure) out else maybe) += command(c) }
        if (Kind.TOOL.name !in off) Chance.parse(raw)?.let { c ->
            val t = Toolbox.all.first { it.id == c.tool }
            out += Item("chance", when (c.tool) { "coin" -> "Flip a coin"; "dice" -> if (c.count == 1) "Roll a ${c.high}-sided die" else "Roll ${c.count} dice with ${c.high} sides"; else -> "Random number from ${c.low} to ${c.high}" }, "Tool", Kind.ANSWER,
                icon = { icons.glyph(t.icon) }, launch = { it.startActivity(Toolbox.open(it, c.tool).putExtra("count", c.count).putExtra("low", c.low).putExtra("high", c.high)) })
        }
        val tool = if ("TOOLS" in off) null else safely { Tools.answer(raw) }
        val cash = if (tool != null || "CURRENCY" in off) emptyList() else safely { money(raw) } ?: emptyList()
        out += cash
        if ("TOOLS" in off) Unit
        else if (tool != null) out += copyable("tool", tool.title, tool.detail) { if (tool.color != null) icons.swatch(tool.color) else icons.glyph(R.drawable.ic_calc) }
        else if (cash.isEmpty()) Calc.eval(raw)?.let { r -> out += copyable("calc", r, "Tap to copy") { icons.glyph(R.drawable.ic_calc) } }
        safely { Dial.parse(raw) }?.let { n -> if (n.sure) out += dial(n) else maybe += dial(n) }
        if (site.matches(raw.trim())) out += Item("url", "Open ${raw.trim()}", "Website", Kind.ANSWER,
            icon = { icons.glyph(R.drawable.ic_link) }, launch = { open(it, raw.trim()) })
        return out to maybe
    }

    /** "Search this in…" chips, limited to the engines switched on in settings. */
    fun engines(raw: String): List<Item> {
        val on = app.store.engines ?: defaultEngines
        return allEngines(raw).filter { it.key.removePrefix("engine:") in on || engineList.none { e -> "engine:${e.name}" == it.key } }
    }

    /** One item per engine, for the settings list. */
    fun engineItems(): List<Item> = allEngines("")
    fun engineNames(): List<String> = engineList.filter { it.pkg == null || isInstalled(it.pkg) }.map { it.name }
    fun defaultEngines(): Set<String> = defaultEngines

    /** The icon of the app that opens this site, or else the site's own icon, or else its first letter. Worker thread only. Fetching an icon tells Google the site's name, so that is only for sites the user added. */
    private fun siteIcon(url: String, name: String, online: Boolean = true): Drawable {
        val host = Uri.parse(url.replace("%s", "")).host ?: return icons.link(Link("", name, url))
        val owner = (handlers("https://$host/") + handlers(url.replace("%s", "a")) - handlers("https://example.com/")).firstOrNull()
        if (owner != null) return pm.getApplicationIcon(owner)
        if (!online) return icons.link(Link("", name, url))
        return icons.cover("https://www.google.com/s2/favicons?sz=128&domain=$host") { null } ?: icons.link(Link("", name, url)).also { it.level = IconLoader.TEMPORARY }
    }

    private fun allEngines(raw: String): List<Item> {
        val q = raw.trim()
        val mine = app.store.links.filter { it.isSearch }.map { l ->
            Item("engine:${l.id}", l.name, "", Kind.LINK, icon = { siteIcon(l.url, l.name) }, launch = { open(it, l.url.replace("%s", Uri.encode(q))) })
        }
        val built = engineList.filter { it.pkg == null || isInstalled(it.pkg) }.map { e ->
            Item("engine:${e.name}", e.name, "", Kind.LINK,
                icon = { if (e.pkg != null) pm.getApplicationIcon(e.pkg) else if (e.url.startsWith("https://www.google.com/") && isInstalled(Lens.GOOGLE)) pm.getApplicationIcon(Lens.GOOGLE) else siteIcon(e.url, e.name) },
                launch = { it.startActivity(e.intent(q).fresh()) })
        }
        return built.take(1) + mine + built.drop(1)
    }

    fun search(raw: String): List<Item> {
        cached?.let { if (it.first == raw) return it.second }
        val limit = if (app.store.layout == "full") 40 else 8
        var r = find(raw, limit)
        if (r.isEmpty()) Regex("(?i)^\\s*(?:open|launch|start)\\s+(.+)$").find(raw)?.let { r = find(it.groupValues[1], limit) }
        return r.also { cached = raw to it }
    }

    private var narrowed: Pair<String, List<Item>>? = null

    /** A saved typed action, also when typed actions are switched off in search. */
    fun action(phrase: String): Item? = safely { Phrases.parse(phrase, java.util.Calendar.getInstance()) }?.let { command(it).firstOrNull() }

    private fun find(raw: String, limit: Int): List<Item> {
        val q = Search.norm(raw)
        val (first, maybe) = answers(raw)
        if (q.isEmpty()) return first + maybe
        val words = Search.Query(q)
        val aliases = app.store.aliases
        val typed = raw.trim().lowercase()
        val triggered = aliases[typed]?.let { this[it] }
        val learned = app.store.learned(q)
        val now = boost()
        val aliased = HashMap<String, Double>()
        for ((w, k) in aliases) if (w.startsWith(typed)) aliased[k] = 78.0
        val off = app.store.offTypes
        val offPkgs = app.store.offShortcuts
        val hidden = app.store.hidden
        val multi = q.contains(' ')
        val hits = ArrayList<Pair<Item, Double>>()
        val number = safely { Dial.parse(raw) }?.digits
        fun consider(i: Item) {
            if (i.quiet || i.kind == Kind.CALL || i.kind.name in off || i.kind == Kind.CONTACT_ACTION && "CONTACT" in off || i.kind == Kind.SHORTCUT && i.pkg in offPkgs) return
            val s = if (i.kind == Kind.FILE || i.kind == Kind.BOOKMARK) { if (q.length < 3) 0.0 else Search.quick(words, i.text) } else maxOf(Search.score(words, i.text), aliased[i.key] ?: 0.0, if (number != null && i.phones.any { Dial.matches(number, it) }) 72.0 else 0.0)
            if (s <= 0 || i.key in hidden) return
            hits += i to s + i.kind.bias + (if (i.kind == Kind.APP) 12 * (phoneUse[i.pkg] ?: 0.0) else 0.0) + Search.usageBoost(app.store.uses(i.key)) + learned(i.key) + (now[i.key] ?: 0.0)
        }
        for ((name, p) in parts) if (name != "files") for (i in p.items) {
            consider(i)
            if (multi && !i.quiet) i.children.forEach { consider(it) }
        }
        // Each letter you add can only rule files out, so go on from the files that matched so far.
        if (q.length >= 3 && Kind.FILE.name !in off) {
            val from = narrowed?.takeIf { q.startsWith(it.first) }?.second ?: part("files")
            val left = from.filter { Search.quick(words, it.text) > 0 }
            narrowed = q to left
            left.forEach { consider(it) }
        }
        val best = hits.sortedWith(compareByDescending<Pair<Item, Double>> { it.second }.thenBy { it.first.title.length })
        val ranked = best.map { it.first }
        return (listOfNotNull(triggered) + first + ranked.take(1) + maybe + ranked.drop(1)).distinctBy { it.key }.take(maxOf(limit, first.size + 3))
    }

    /** Shown before there is any history to go on. */
    fun starters(): List<Item> {
        if (phoneUse.size > 3) return phoneUse.entries.sortedByDescending { it.value }.take(16).mapNotNull { (p, _) -> apps.firstOrNull { it.pkg == p } }
        val probes = listOf(
            Intent(Intent.ACTION_DIAL), Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")), Intent("android.media.action.STILL_IMAGE_CAMERA"),
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0")),
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")), Intent(Settings.ACTION_SETTINGS)
        )
        val pkgs = probes.mapNotNull { pm.resolveActivity(it, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName } + "com.whatsapp"
        return pkgs.distinct().mapNotNull { p -> apps.firstOrNull { it.pkg == p } }
    }

    /** The apps on whose settings page a feature's settings live. */
    private fun homes(feature: String): List<String> {
        fun opens(i: Intent) = pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        return when (feature) {
            "calendar" -> listOf(opens(Intent(Intent.ACTION_VIEW, Uri.parse("content://com.android.calendar/time/" + System.currentTimeMillis()))), "com.samsung.android.calendar", "com.google.android.calendar")
            "people" -> listOf(opens(Intent(Intent.ACTION_VIEW, ContactsContract.Contacts.CONTENT_URI)), "com.samsung.android.app.contacts", "com.google.android.contacts")
            "files" -> listOf("com.sec.android.app.myfiles", "com.google.android.apps.nbu.files", "com.google.android.documentsui", "com.android.documentsui")
            "lens" -> listOf(Lens.GOOGLE)
            "calls" -> listOf(Badges.dialer(app), opens(Intent(Intent.ACTION_DIAL)))
            "phone" -> listOf(opens(Intent(Settings.ACTION_SETTINGS)), "com.android.settings")
            "spotify" -> listOf(Spotify.PKG)
            else -> emptyList()
        }.filterNotNull().distinct()
    }

    /** The app whose page holds this feature's settings, or null if the phone has none. */
    fun homeOf(feature: String): Item? = homes(feature).mapNotNull { p -> apps.firstOrNull { it.pkg == p && isMe(it.user ?: Process.myUserHandle()) } }.firstOrNull()

    fun featuresOf(pkg: String?): List<String> = features.filter { it != "spotify" && pkg in homes(it) }

    fun shortcutsOf(i: Item): List<Item> =
        if (i.children.isNotEmpty()) i.children
        else if (i.kind != Kind.APP) emptyList()
        else items.filter { it.pkg == i.pkg && (it.kind == Kind.SHORTCUT && it.user == i.user || it.kind == Kind.LINK && isMe(i.user ?: Process.myUserHandle())) }

    /** Screens inside an app that it allows others to open. */
    fun screens(pkg: String): List<Pair<String, Intent>> {
        val acts = try { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities } catch (e: Exception) { null } ?: return emptyList()
        val own = appLabel(pkg)
        return acts.filter { it.exported && it.enabled && it.permission == null && it.targetActivity == null }.map { a ->
            val plain = a.name.substringAfterLast('.').replace(Regex("(Activity|Screen|Alias)$"), "").replace(Regex("(\\p{Ll})(\\p{Lu})"), "$1 $2").replace('_', ' ').trim().ifEmpty { a.name }
            val label = a.loadLabel(pm).toString()
            (if (label == own || label.isBlank()) plain else "$label ($plain)") to Intent(Intent.ACTION_MAIN).setClassName(pkg, a.name)
        }.distinctBy { it.first }.sortedBy { it.first.lowercase() }
    }

    /** Pickers that apps offer for making a home screen shortcut. */
    fun makers(pkg: String? = null): List<Triple<String, String, ComponentName>> = pm.queryIntentActivities(Intent(Intent.ACTION_CREATE_SHORTCUT), 0).map { it.activityInfo }
        .filter { it.exported && it.packageName != app.packageName && (pkg == null || it.packageName == pkg) && (it.permission == null || app.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED) }
        .map { Triple(it.loadLabel(pm).toString(), appLabel(it.packageName), ComponentName(it.packageName, it.name)) }.sortedBy { it.first.lowercase() }

    /** For checking what was found: total live shortcuts and the number of apps they come from. */
    fun shortcutTotals(): Pair<Int, Int> = items.filter { it.kind == Kind.SHORTCUT }.let { l -> l.size to l.distinctBy { it.pkg }.size }

    /** The built-in search that runs inside this app, if there is one. */
    fun engineOf(pkg: String?): String? = engineList.firstOrNull { it.pkg != null && it.pkg == pkg }?.name

    fun appInfo(i: Item) {
        val cn = i.component ?: return
        launcher.startAppDetailsActivity(cn, i.user ?: Process.myUserHandle(), null, null)
    }

    private fun sms(ctx: Context, number: String, text: String) =
        ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", text).fresh())

    private fun call(ctx: Context, number: String) {
        val direct = ctx.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        ctx.startActivity(Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).fresh())
    }

    private fun open(ctx: Context, url: String) {
        if (url.startsWith("intent:")) {
            // An address can name any screen, so never let one reach the private parts of this app or of others.
            val i = intentOf(url) ?: throw IllegalArgumentException("bad address")
            val target = pm.resolveActivity(i, 0)?.activityInfo
            if (target == null || !target.exported || target.packageName == app.packageName) throw SecurityException("not allowed")
            i.flags = Intent.FLAG_ACTIVITY_NEW_TASK
            ctx.startActivity(i)
            return
        }
        val full = if (url.contains(':') && !site.matches(url)) url else "https://$url"
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(full)).fresh())
    }

    private fun isInstalled(pkg: String) = try { pm.getApplicationInfo(pkg, 0).enabled } catch (e: PackageManager.NameNotFoundException) { false }

    /** Finder has no public entry point, so look for an exported search screen in Samsung's own packages. */
    fun finderIntent(): Intent? {
        for (pkg in listOf("com.samsung.android.app.galaxyfinder", "com.sec.android.app.launcher")) {
            val acts = try { pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES).activities } catch (e: Exception) { null } ?: continue
            val hit = acts.filter { it.exported && it.enabled && it.permission == null }
                .firstOrNull { val n = it.name.substringAfterLast('.').lowercase(); n.contains("search") || n.contains("finder") } ?: continue
            return Intent(Intent.ACTION_MAIN).setClassName(pkg, hit.name).fresh()
        }
        return null
    }

    private class Engine(val name: String, val word: String, val pkg: String?, val url: String = "", val intent: (String) -> Intent)

    companion object {
        /** Features with settings of their own, kept with the app they belong to. */
        /** Marks text that Edgewise copied itself, so it isn't offered back. */
        const val OWN_CLIP = "Edgewise"
        val features = listOf("calendar", "people", "files", "lens", "calls", "phone", "spotify")

        fun Intent.fresh(): Intent = addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        fun hostOf(url: String): String = Uri.parse(url).host ?: url.substringBefore(':')

        private const val MAPS = "com.google.android.apps.maps"
        private val site = Regex("(https?://)?[\\w-]+(\\.[\\w-]+)*\\.[a-zA-Z]{2,}(:\\d+)?(/\\S*)?")

        private fun view(u: String) = Intent(Intent.ACTION_VIEW, Uri.parse(u))
        private val engineList = listOf(
            Engine("Google", "g", null, "https://www.google.com/") { view("https://www.google.com/search?q=" + Uri.encode(it)) },
            Engine("Maps", "mp", "com.google.android.apps.maps") { view("geo:0,0?q=" + Uri.encode(it)).setPackage("com.google.android.apps.maps") },
            Engine("YouTube", "yt", "com.google.android.youtube") {
                Intent(Intent.ACTION_SEARCH).setPackage("com.google.android.youtube").putExtra("query", it)
            },
            Engine("Spotify", "sp", "com.spotify.music") { view("spotify:search:" + Uri.encode(it)).setPackage("com.spotify.music") },
            Engine("Play Store", "ps", "com.android.vending") { view("market://search?q=" + Uri.encode(it)).setPackage("com.android.vending") },
            web("Claude", "cl", "https://claude.ai/new?q="), web("ChatGPT", "gpt", "https://chatgpt.com/?q="), web("Perplexity", "px", "https://www.perplexity.ai/search?q="),
            web("Wikipedia", "wk", "https://en.wikipedia.org/w/index.php?search="), web("Translate", "tr", "https://translate.google.com/?sl=auto&tl=en&op=translate&text="),
            web("Images", "im", "https://www.google.com/search?udm=2&q="), web("DuckDuckGo", "ddg", "https://duckduckgo.com/?q="), web("Bing", "bi", "https://www.bing.com/search?q="),
            web("Reddit", "rd", "https://www.reddit.com/search/?q="), web("GitHub", "gh", "https://github.com/search?q="), web("X", "tw", "https://x.com/search?q="),
            web("Amazon", "az", "https://www.amazon.nl/s?k="), web("bol", "bol", "https://www.bol.com/nl/nl/s/?searchtext="), web("Marktplaats", "mkt", "https://www.marktplaats.nl/q/")
        )
        private fun web(name: String, word: String, url: String) = Engine(name, word, null, url) { view(url + Uri.encode(it)) }
        private val defaultEngines = setOf("Google", "Maps", "YouTube", "Spotify", "Play Store", "Claude", "Wikipedia")

        private val chatTypes = linkedMapOf(
            "vnd.android.cursor.item/vnd.com.whatsapp.profile" to ("WhatsApp" to "com.whatsapp"),
            "vnd.android.cursor.item/vnd.com.whatsapp.voip.call" to ("WhatsApp call" to "com.whatsapp"),
            "vnd.android.cursor.item/vnd.com.whatsapp.w4b.profile" to ("WhatsApp Business" to "com.whatsapp.w4b"),
            "vnd.android.cursor.item/vnd.org.thoughtcrime.securesms.contact" to ("Signal" to "org.thoughtcrime.securesms"),
            "vnd.android.cursor.item/vnd.org.telegram.messenger.android.profile" to ("Telegram" to "org.telegram.messenger")
        )

        private val aliases = mapOf(
            "com.android.vending" to "store apps", "com.google.android.gm" to "mail email", "com.whatsapp" to "wa chat",
            "com.sec.android.app.camera" to "photo video", "com.sec.android.gallery3d" to "photos pictures",
            "com.samsung.android.dialer" to "call telephone", "com.google.android.apps.maps" to "navigation route"
        )

        private val settingPages = listOf(
            Triple("Wi-Fi", Settings.ACTION_WIFI_SETTINGS, "wifi wireless network internet"),
            Triple("Bluetooth", Settings.ACTION_BLUETOOTH_SETTINGS, "headphones pair"),
            Triple("Mobile networks", Settings.ACTION_NETWORK_OPERATOR_SETTINGS, "sim 5g carrier"),
            Triple("Data roaming", Settings.ACTION_DATA_ROAMING_SETTINGS, "abroad travel mobile"),
            Triple("Hotspot and tethering", "android.settings.TETHER_SETTINGS", "share internet"),
            Triple("Data usage", "android.settings.DATA_USAGE_SETTINGS", "mobile gb"),
            Triple("VPN", "android.settings.VPN_SETTINGS", "tunnel"),
            Triple("Aeroplane mode", Settings.ACTION_AIRPLANE_MODE_SETTINGS, "airplane flight"),
            Triple("NFC and contactless payments", Settings.ACTION_NFC_SETTINGS, "wallet pay"),
            Triple("Display", Settings.ACTION_DISPLAY_SETTINGS, "brightness dark mode screen refresh"),
            Triple("Sounds and vibration", Settings.ACTION_SOUND_SETTINGS, "volume ringtone"),
            Triple("Do not disturb", "android.settings.ZEN_MODE_SETTINGS", "dnd silent quiet"),
            Triple("Battery", Intent.ACTION_POWER_USAGE_SUMMARY, "power usage"),
            Triple("Power saving", Settings.ACTION_BATTERY_SAVER_SETTINGS, "battery saver"),
            Triple("Storage", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, "space memory"),
            Triple("Location", Settings.ACTION_LOCATION_SOURCE_SETTINGS, "gps"),
            Triple("Apps", Settings.ACTION_MANAGE_ALL_APPLICATIONS_SETTINGS, "uninstall manage"),
            Triple("Default apps", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", "browser launcher assistant"),
            Triple("Notification access", Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS, "listener"),
            Triple("Accessibility", Settings.ACTION_ACCESSIBILITY_SETTINGS, "talkback magnifier"),
            Triple("Language", Settings.ACTION_LOCALE_SETTINGS, "locale taal"),
            Triple("Keyboard", Settings.ACTION_INPUT_METHOD_SETTINGS, "input typing"),
            Triple("Date and time", Settings.ACTION_DATE_SETTINGS, "clock time zone"),
            Triple("Security", Settings.ACTION_SECURITY_SETTINGS, "fingerprint face lock"),
            Triple("Privacy", Settings.ACTION_PRIVACY_SETTINGS, "permissions"),
            Triple("Accounts", Settings.ACTION_SYNC_SETTINGS, "sync google"),
            Triple("Printing", Settings.ACTION_PRINT_SETTINGS, "printer"),
            Triple("Cast", Settings.ACTION_CAST_SETTINGS, "smart view screen mirror tv"),
            Triple("Developer options", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, "usb debugging adb"),
            Triple("About phone", Settings.ACTION_DEVICE_INFO_SETTINGS, "version model imei"),
            Triple("Wallpaper", Intent.ACTION_SET_WALLPAPER, "background style")
        )
    }
}
