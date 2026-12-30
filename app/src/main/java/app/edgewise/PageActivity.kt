package app.edgewise

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import android.widget.LinearLayout

/** One of the main tabs in settings, with the pages on it: name of the page, and what its own tab says. */
class Tab(val name: String, val icon: Int, val pages: List<Pair<String, String>>)

val tabs = listOf(
    Tab("Edge bar", R.drawable.ic_bar, listOf("bar" to "Place", "barlook" to "Look", "gestures" to "Gestures", "touch" to "Touch")),
    Tab("Panel", R.drawable.ic_panel, listOf("layout" to "Layout", "shows" to "Content", "field" to "Search bar", "icons" to "Icons", "sizes" to "Rows")),
    Tab("Search", R.drawable.ic_search, listOf("search" to "Results", "apps" to "Apps", "engines" to "Engines", "aliases" to "Aliases")),
    Tab("Actions", R.drawable.ic_bolt, listOf("actions" to "Typed", "lens" to "Lens", "tools" to "Tools", "money" to "Currency", "kept" to "Saved")),
    Tab("General", R.drawable.ic_gear, listOf("theme" to "Theme", "perms" to "Permissions", "data" to "Backup", "help" to "Examples"))
)

/** Every settings page. The intent says which one. [MainActivity] shows most of them on tabs; the rest open by themselves. */
open class PageActivity : Screen() {
    /** Which page is being drawn. Settings search changes it while it looks through them all. */
    private var other: String? = null
    private val name get() = other ?: intent.getStringExtra("page") ?: ""
    override val pageName get() = name
    private val arg get() = intent.getStringExtra("arg") ?: ""
    protected var filter = ""
    protected val idx get() = edgewise.index

    protected fun titleOf(page: String) = when (page) {
        "bar" -> "Edge bar"; "barlook" -> "Bar look"; "touch" -> "Touch"; "gestures" -> "Gestures"; "layout" -> "Panel layout"; "shows" -> "What the panel shows"; "field" -> "Search bar"; "icons" -> "Icons and space"; "theme" -> "Theme"; "search" -> "What search shows"; "folders" -> if (arg.isEmpty()) "File folders" else arg.trimEnd('/')
        "spotify" -> "Spotify"; "people" -> "Contacts"; "person" -> idx[arg]?.title ?: "Contact"; "files" -> "Files"; "phone" -> "Phone settings"; "lens" -> "Lens button"; "choose" -> Kind.valueOf(arg).label; "new" -> "Create a shortcut"
        "apps" -> "Apps and shortcuts"; "app" -> appItem()?.title ?: "App"; "aliases" -> "Aliases"; "engines" -> "Search engines"; "actions" -> "Typed actions"; "money" -> "Currency"; "currencies" -> "Choose currencies"; "calendar" -> "Calendar"; "calls" -> "Missed calls"; "sizes" -> "Rows and columns"; "tools" -> "Tools"
        "kept" -> "Kept in Edgewise"; "perms" -> "Permissions"; "data" -> "Backup and privacy"; else -> "What you can type"
    }
    override val heading get() = titleOf(name)

    /** Every setting on the pages that always look the same. */
    protected fun everySetting(): List<Found> {
        val out = ArrayList<Found>()
        collecting = out
        for (p in listOf("bar", "barlook", "gestures", "touch", "layout", "shows", "field", "icons", "sizes", "tools", "theme", "search", "engines", "actions", "money", "calendar", "people", "files", "phone", "lens", "calls", "perms", "new", "data", "help")) { other = p; section = ""; try { page() } catch (e: Exception) { }; out += Found(titleOf(p), "Settings page", p, "", "page") }
        other = null
        collecting = null
        for ((t, d, p) in listOf(Triple("Apps and shortcuts", "Choose shortcuts per app", "apps"), Triple("Aliases", "Short words that open something", "aliases"), Triple("Spotify", "Connect your library: playlists, albums, artists, podcasts", "spotify"),
            Triple("File folders", "Choose where to look for files", "folders"), Triple("Links, notes, reminders and bookmarks", "Kept in Edgewise", "kept"))) out += Found(t, d, p)
        return out.distinctBy { it.title + "|" + it.page + "|" + it.section }
    }

    override fun draw() = page()

    private fun page() = when (name) {
        "bar" -> bar(); "barlook" -> barLook(); "touch" -> touch(); "gestures" -> gestures(); "layout" -> layout(); "shows" -> shows(); "field" -> field(); "icons" -> icons(); "theme" -> theme(); "search" -> search(); "folders" -> folders(); "apps" -> apps(); "app" -> app()
        "aliases" -> aliases(); "engines" -> engines(); "actions" -> actions(); "money" -> money(); "currencies" -> currencies(); "calendar" -> calendar(); "calls" -> calls(); "sizes" -> sizes(); "tools" -> tools(); "kept" -> kept(); "spotify" -> spotify(); "people" -> people(); "person" -> person(); "files" -> files(); "phone" -> phone(); "lens" -> lens(); "choose" -> choose(); "new" -> create(); "perms" -> perms(); "data" -> data(); else -> help()
    }

    override fun onResume() {
        super.onResume()
        if (name == "perms") idx.refresh()
        // Signing in finishes in the background just after the browser returns here.
        if (name == "spotify") for (wait in listOf(1500L, 4000L, 9000L)) body.postDelayed({ if (!isDestroyed && hasWindowFocus()) redraw() }, wait)
    }

    override fun onPause() {
        super.onPause()
        EdgeService.placing = false
    }

    private fun sync() = EdgeService.sync(this)

    // ---- Edge and panel ------------------------------------------------------------------------

    private fun bar() {
        val overlay = Settings.canDrawOverlays(this)
        group()
        toggle("Edge bar", if (overlay) "Swipe in from the side of the screen" else "Needs permission to appear on top of other apps", store.edgeOn && overlay, R.drawable.ic_bar) { on ->
            store.edgeOn = on
            if (on && !overlay) go(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me())) else sync()
        }
        if (store.edgeOn && overlay) note("Right now: ${EdgeService.status}")
        group("Where")
        choice("Side", null, listOf("right" to "Right", "left" to "Left", "both" to "Both"), if (store.left && store.right) "both" else if (store.left) "left" else "right") {
            store.left = it != "right"; store.right = it != "left"; sync()
        }
        toggle("Drag it into place", "Drag the highlighted bar up or down. Swipes are paused meanwhile.", EdgeService.placing) { EdgeService.placing = it; if (!it) redraw() }
        if (store.right) slider("Right bar height on screen", 0, 100, store.posR, "%") { store.posR = it; sync() }
        if (store.left) slider("Left bar height on screen", 0, 100, store.posL, "%") { store.posL = it; sync() }
        slider("Distance from the edge", 0, 12, store.gapDp, "") { store.gapDp = it; sync() }
        toggle("Hide in landscape", "For games and video", store.hideLandscape) { store.hideLandscape = it; sync() }
        if (store.edgeOn && overlay) {
            val past = EdgeService.past(this)
            if (past.isNotEmpty()) {
                group("If the bar disappears")
                row("Share what happened", "When Edgewise last stopped, and why", R.drawable.ic_help, "Share") {
                    val said = "Edgewise ${packageManager.getPackageInfo(packageName, 0).versionName}, Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}\nRight now: ${EdgeService.status}\nBar: ${EdgeService.where()}\nScreens: ${(getSystemService(DISPLAY_SERVICE) as android.hardware.display.DisplayManager).displays?.size}. Through accessibility: ${if (store.trustedBar) "on" else "off"}\n" + past.joinToString("\n")
                    go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, said), null))
                }
                note(past.take(3).joinToString("\n"))
            }
        }
        note("If Samsung's own Edge panel overlaps, move one of them. Samsung's is in Settings, Display, Edge panels.")
    }

    private fun barLook() {
        group()
        val swatch = Colours.bar(look, store.barColor)
        pictured("Colour", "Colour wheel, with suggestions from your wallpaper", Colours.name(store.barColor), { look.box(swatch, 20) }) {
            look.pick(this, "Bar colour", listOf("Theme colour" to "Follows your theme", "Choose a colour" to "Wheel and suggestions"), if (store.barColor == "accent") 0 else 1, null) { n ->
                if (n == 0) { store.barColor = "accent"; sync(); redraw() } else {
                    val before = store.barColor
                    Colours.pick(this, look, "Bar colour", swatch, { c -> if (store.barColor != Colours.hex(c)) { store.barColor = Colours.hex(c); EdgeService.recolour() } }) { c ->
                        store.barColor = if (c == null) before else Colours.hex(c); sync(); redraw()
                    }
                }
            }
        }
        slider("Visibility", 0, 100, store.opacityPct, "%") { store.opacityPct = it; sync() }
        slider("Length", 60, 200, store.heightDp, "") { store.heightDp = it; sync() }
        slider("Thickness", 2, 14, store.barDp, "") { store.barDp = it; sync() }
        note("Android lets an app claim at most 200 of an edge, which is why the bar can't be longer.")
    }

    private fun touch() {
        group("Swipes and taps")
        slider("Swipe distance", 14, 80, store.swipeDp, "") { store.swipeDp = it }
        slider("Touch width", 10, 40, store.touchDp, "") { store.touchDp = it; sync() }
        toggle("Vibrate", null, store.haptics) { store.haptics = it }
        note("A shorter distance reacts sooner. A longer one makes the up and down swipes easier to tell apart.")
        group("Getting along with other apps")
        toggle("Priority over the back swipe", "Swipes along the bar open Edgewise. Back keeps working above and below it.", store.overBack) { store.overBack = it; sync() }
        toggle("Let permission questions through", if (ReachService.on) "So Allow buttons in Chrome and other apps work while the bar is on. On some phones the bar then disappears for a few seconds now and then."
            else "So Allow buttons in Chrome and other apps work while the bar is on. On some phones the bar then disappears now and then. Needs Edgewise gestures under Accessibility.", store.trustedBar) {
            store.trustedBar = it; sync()
            if (it && !ReachService.on) startActivity(open(this, "perms").putExtra("find", "Accessibility"))
        }
        note("If taps near the edge get blocked, turn priority off or make the bar shorter. Hide for a minute, in the Edge bar notification, takes the bar away for a moment.")
    }

    private fun gestures() {
        group()
        for ((dir, title) in edgeGestures) row(title, null, 0, describe(store.gesture(dir))) { pickGesture(dir, title) }
        note("Tap works on the part right at the edge, so touches further in don't open Edgewise by accident. If Double tap is in use, a single tap waits a moment to see whether a second one follows.")
    }

    private fun describe(g: String) = if (g.startsWith("item:")) idx[g.removePrefix("item:")]?.title ?: "Missing item" else EdgeAction.valueOf(g).label

    private fun pickGesture(dir: String, title: String) {
        val acts = EdgeAction.values().filter { (it != EdgeAction.FINDER || idx.finderIntent() != null) }
        val now = store.gesture(dir)
        val options = acts.map { it.label to (if (it.reach && !ReachService.on) "Needs the accessibility permission" else "") } + ("Open an app, shortcut or tool" to "")
        look.pick(this, title, options, if (now.startsWith("item:")) acts.size else acts.indexOfFirst { it.name == now }, null) { n ->
            if (n < acts.size) {
                store.setGesture(dir, acts[n].name)
                if (acts[n].reach && !ReachService.on) page("perms")
                redraw()
            } else {
                val pins = store.pins.mapNotNull { idx[it] } + idx.tools.filter { it.key !in store.pins }
                val all = pins + idx.apps.filter { it !in pins }.sortedBy { Search.norm(it.title) }
                look.pick(this, title, all.map { it.title to (if (it.kind == Kind.TOOL) "Tool" else if (it in pins) "Pinned" else "") }, -1, "To choose a shortcut inside an app, pin it first.", { n -> all[n].icon() }) { store.setGesture(dir, "item:" + all[it].key); redraw() }
            }
        }
    }

    private fun layout() {
        val full = store.layout == "full"
        group()
        choice("Opens as", null, listOf("full" to "Full screen", "panel" to "Panel at the edge"), store.layout) { store.layout = it }
        if (full) slider("Darkness", 50, 97, store.fullPct, "%") { store.fullPct = it }
        else {
            choice("Side", null, listOf("swipe" to "Where I swipe", "right" to "Right", "left" to "Left", "center" to "Centre"), store.side) { store.side = it }
            slider(if (store.fieldTop) "Distance from the top" else "Distance from the bottom", 0, 60, store.liftPct, "%") { store.liftPct = it }
            slider("Width", 60, 100, store.widthPct, "%") { store.widthPct = it }
            slider("Greatest height", 40, 100, store.maxPct, "%") { store.maxPct = it }
            note("You can also drag the panel by the small line at its edge.")
        }
        if (full) {
            group("Keyboard")
            toggle("Built-in keyboard", "Opens instantly. Off uses your phone's keyboard.", store.ownKeys) { store.ownKeys = it; redraw() }
            choice("When it shows", "Opening it later leaves more room for icons", listOf("now" to "At once", "tap" to "When I tap the search field"), store.keysWhen) { store.keysWhen = it }
            if (store.ownKeys) slider("Height of the keys", 38, 56, store.keyDp, "") { store.keyDp = it }
        }
    }

    private fun shows() {
        group("Apps")
        toggle("Pinned", null, store.showPins) { store.showPins = it }
        if (store.pins.size > 1) row("Rearrange pinned", "Drag them into a new order on the panel") { startActivity(PanelActivity.intent(this, false, store.side == "left").putExtra("arrange", true)) }
        toggle("Usual for now", if (idx.usageAllowed()) "What you usually open at this hour" else "Learns from what you open here. Turn on usage access to learn from your whole phone.", store.showNow) {
            store.showNow = it
            if (it && !idx.usageAllowed()) startActivity(open(this, "perms").putExtra("find", "Usage access"))
        }
        choice("Below your pins", null, listOf("recent" to "Recently opened", "often" to "Often used", "none" to "Nothing"), store.below) { store.below = it }
        toggle("Show everything once", "Leaves pinned and usual apps out of the recent ones", store.noDoubles) { store.noDoubles = it }
        toggle("Notification counts on icons", if (Badges.allowed(this)) null else "Missed calls show already. Other apps need notification access.", store.badges) {
            store.badges = it
            if (it && !Badges.allowed(this)) page("perms")
        }
        group("Coming up")
        missedCalls()
        upcomingEvents()
        toggle("Reminders", "The ones kept in Edgewise", store.showReminders) { store.showReminders = it }
        row("How far ahead", "In the calendar settings", 0, ahead.firstOrNull { it.first == store.aheadHours }?.second ?: "") { startActivity(open(this, "calendar").putExtra("find", "How far ahead")) }
        choice("Missed calls and events", null, listOf(true to "At the top", false to "Next to the apps"), store.alertsTop) { store.alertsTop = it }
        group("Clipboard")
        choice("Copied text", "Offers to call, navigate, convert or save what you just copied. Text marked as a password is skipped.",
            listOf("auto" to "Show by itself", "tap" to "Ask first", "off" to "Off"), store.clipMode) { store.clipMode = it }
        toggle("Keep copied text", "Up to 50 items, saved when you open the panel. Never in backups.", store.keepClips) { store.keepClips = it }
        toggle("Screenshots in the clipboard", "From the last two days. Needs all files access.", store.clipShots) {
            store.clipShots = it
            if (it && !Environment.isExternalStorageManager()) startActivity(open(this, "perms").putExtra("find", "All files access"))
        }
    }

    private fun field() {
        group()
        choice("Size", null, listOf("small" to "Small", "medium" to "Medium", "large" to "Large"), store.fieldSize) { store.fieldSize = it }
        choice("Place", "The best match sits next to it", listOf(false to "Bottom", true to "Top"), store.fieldTop) { store.fieldTop = it }
        choice("Search field", "Hidden: it appears as soon as you type", listOf("always" to "Always shown", "typing" to "Hidden until you type"), store.fieldShow) { store.fieldShow = it }
        toggle("Recent searches", "What you typed before, next to the search field. Press and hold one to remove it.", store.keepRecent) { store.keepRecent = it; if (!it) store.recent = emptyList() }
        group("Buttons")
        choice("Where they sit", null, listOf(true to "In the search bar", false to "Beside it"), store.iconsInside) { store.iconsInside = it }
        toggle("Lens", null, store.lens, Lens.icon(store.lensTap)) { store.lens = it }
        toggle("Clipboard", null, store.clipButton, R.drawable.ic_clipboard) { store.clipButton = it }
        toggle("All apps", null, store.appsButton, R.drawable.ic_grid) { store.appsButton = it }
        toggle("Settings", "Without it, open settings from the Edgewise app icon", store.gearButton, R.drawable.ic_gear) { store.gearButton = it }
        row("What the Lens button does", null, 0, Lens.label(store.lensTap)) { page("lens") }
    }

    private fun icons() {
        group("Icons")
        slider("Icon size", 36, 64, store.iconDp, "") { store.iconDp = it }
        toggle("Names under icons", null, store.labels) { store.labels = it }
        toggle("Section names", "Such as Pinned and Usual for now", store.headings) { store.headings = it }
        group("Space")
        slider("Space between rows", 0, 16, store.airDp, "") { store.airDp = it }
        if (store.layout == "full") {
            slider("Padding away from your thumb", 0, 200, store.farDp, "") { store.farDp = it }
            slider("Padding on your thumb's side", 0, 80, store.nearDp, "") { store.nearDp = it }
            toggle("Also for the keyboard and All apps", "Gives them and the search field the same padding", store.oneHand) { store.oneHand = it }
        }
    }

    private val ahead = listOf(6 to "6 hours", 12 to "12 hours", 24 to "1 day", 48 to "2 days", 72 to "3 days", 168 to "1 week", 336 to "2 weeks", 744 to "1 month", -1 to "All future events")

    private fun missedCalls() = toggle("Missed calls", "From the last day, until you call back or see them in the Phone app. With notification access, also once the notification is gone.", store.showMissed && has(Manifest.permission.READ_CALL_LOG)) { on ->
        store.showMissed = on
        if (on && !has(Manifest.permission.READ_CALL_LOG)) requestPermissions(arrayOf(Manifest.permission.READ_CALL_LOG), 1) else idx.refreshCalls()
    }

    private fun upcomingEvents() = toggle("Upcoming events", "From your calendar", store.showEvents && has(Manifest.permission.READ_CALENDAR)) { on ->
        store.showEvents = on
        if (on && !has(Manifest.permission.READ_CALENDAR)) requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 1) else idx.refreshEvents()
    }

    private fun tools() {
        note("Type a tool's name, pin it, or find them all at the top of All apps. You can also choose one for a bar gesture.")
        group()
        toggle("Tools in the panel", "A row of their own. Set its size under Panel, Rows.", store.showTools) { store.showTools = it }
        row("Choose tools", "Hide the ones you don't use") { page("choose", "TOOL") }
        group("Screen recorder")
        toggle("Record the microphone", "Off records without sound. Android doesn't let Edgewise record the sound of calls, and some apps hide their picture.", store.recordSound) { store.recordSound = it }
        note("Recordings are saved in Movies, Edgewise. Stop from the notification, or tap Screen recorder again. Screenshot, Lock screen and Power menu need the accessibility permission" + if (ReachService.on) ", which is on." else ".")
        if (!ReachService.on && collecting == null) button("Open permissions") { startActivity(open(this, "perms").putExtra("find", "Accessibility")) }
        for (t in Toolbox.all) collecting?.add(Found(t.title, "Tool", "tools"))
    }

    private fun sizes() {
        val fits = Space(this, store)
        note("${fits.cols} columns and ${fits.rows} rows fit on this phone with the icon size and keyboard you have now. Smaller icons, less padding or no names make room for more.")
        fun part(s: String, title: String, what: String) {
            group(title)
            val cols = minOf(store.cols(s), fits.cols)
            val rows = minOf(store.rows(s), fits.rows)
            choice("$what columns", null, (1..fits.cols).map { it to "$it" }, cols) { store.setSize(s, "Cols", it) }
            choice("$what rows", null, (if (s == "pin") listOf(0 to "As many as needed") else emptyList()) + (1..fits.rows).map { it to "$it" }, rows) { store.setSize(s, "Rows", it) }
            val most = cols * if (rows == 0) fits.rows else rows
            val items = store.items(s)
            choice("$what items", null, listOf(0 to if (rows == 0) "All" else "Fill the rows ($most)") + (1 until most).map { it to "$it" }, if (items >= most) 0 else items) { store.setSize(s, "Items", it) }
        }
        part("usual", "Usual for now" + if (store.showNow) "" else ", switched off", "Usual")
        part("pin", "Pinned" + if (store.showPins) "" else ", switched off", "Pinned")
        if (store.showTools) part("tool", "Tools", "Tool")
        part("recent", when (store.below) { "often" -> "Often used"; "none" -> "Recently opened, switched off"; else -> "Recently opened" }, "Recent")
        val pins = store.pins.count { idx[it] != null }
        val c = minOf(store.cols("pin"), fits.cols)
        val pinRows = if (!store.showPins) 0 else (minOf(pins, Fit.count(c, minOf(store.rows("pin"), fits.rows), store.items("pin"))) + c - 1) / c
        val total = (if (store.showTools) minOf(store.rows("tool"), fits.rows) else 0) + pinRows + (if (store.showNow) minOf(store.rows("usual"), fits.rows) else 0) + (if (store.below == "none") 0 else minOf(store.rows("recent"), fits.rows))
        note(if (total > fits.rows) "Together up to $total rows, so you need to scroll for some of them." else "Together up to $total of ${fits.rows} rows, so everything fits without scrolling. Missed calls and events take extra room.")
        group("All apps")
        choice("All apps columns", null, (minOf(3, fits.namedCols)..fits.namedCols).map { it to "$it" }, minOf(store.gridCols, fits.namedCols)) { store.gridCols = it }
    }

    protected fun tryPanel() = startActivity(PanelActivity.intent(this, false, store.left && !store.right))

    private fun theme() {
        fun apply() { IconLoader.clear(); sync(); recreate() }
        group()
        choice("Mode", null, listOf("system" to "Same as phone", "light" to "Light", "dark" to "Dark", "black" to "Pure black"), store.mode) { store.mode = it; apply() }
        val names = Look.accents.keys.map { it to if (it == "system") "From wallpaper" else it.replaceFirstChar { c -> c.uppercase() } } + ("own" to "Choose your own")
        choice("Colour", null, names, if (store.accent.startsWith("#")) "own" else store.accent) {
            if (it != "own") { store.accent = it; apply() }
            else Colours.pick(this, look, "Theme colour", look.accent, {}) { c -> if (c != null) { store.accent = Colours.hex(c); apply() } }
        }
        group("Panel")
        slider("Corner roundness", 0, 40, store.radius, "") { store.radius = it }
        slider("Opacity", 50, 100, store.opaquePct, "%") { store.opaquePct = it }
        slider("Dim the screen behind", 0, 80, store.dimPct, "%") { store.dimPct = it }
        toggle("Blur the screen behind", "Off in power saving mode", store.blur) { store.blur = it }
    }

    // ---- Search --------------------------------------------------------------------------------

    private fun flip(set: Set<String>, k: String, on: Boolean) = if (on) set + k else set - k

    private fun search() {
        group("Results")
        for (k in Kind.values().filter { it.label.isNotEmpty() }) {
            val n = idx.items.count { it.kind == k && !(k == Kind.EVENT && it.quiet) }
            val r = frame(0, k.label, if (n == 0) null else "$n found. Tap to choose which ones show.")
            if (n > 0) r.setOnClickListener { if (k == Kind.CONTACT) page("people") else if (k == Kind.EVENT) page("calendar") else if (k == Kind.FILE) page("files") else if (k == Kind.SETTING) page("phone") else page("choose", k.name) }
            place(addSwitch(r, k.label, k.name !in store.offTypes) { store.offTypes = flip(store.offTypes, k.name, !it) })
        }
        group("Answers")
        for ((k, t, d) in listOf(Triple("ACTIONS", "Typed actions", "Reminders, events, notes, timers, calls"), Triple("TOOLS", "Sums, units and dates", null), Triple("CURRENCY", "Currency", null)))
            toggle(t, d, k !in store.offTypes) { store.offTypes = flip(store.offTypes, k, !it) }
        val hidden = store.hidden
        if (hidden.isNotEmpty()) group("Hidden")
        if (hidden.isNotEmpty()) row("Hidden items", if (hidden.size == 1) "1 item" else "${hidden.size} items", 0, "Show again") {
            val keys = hidden.toList()
            look.pick(this, "Show again", listOf("All of them" to "") + keys.map { (idx[it]?.title ?: "Removed item") to (idx[it]?.subtitle ?: "") }, -1, null, { n -> if (n == 0) null else idx[keys[n - 1]]?.icon?.invoke() }) { n ->
                store.hidden = if (n == 0) emptySet() else hidden - keys[n - 1]; redraw()
            }
        }
    }

    private fun folders() {
        if (!Environment.isExternalStorageManager()) {
            note("File search needs all files access.")
            button("Turn on") { allFiles() }
            return
        }
        val here = idx.foldersIn(arg)
        if (here.isEmpty()) return note("No files found here yet.")
        note("Turn off a folder to leave it out of search. Tap a folder's name to see what's inside.")
        group()
        val off = store.offFolders
        for ((path, n) in here) {
            val covered = off.any { path.startsWith(it) && path != it }
            val deeper = idx.foldersIn(path).isNotEmpty()
            val r = frame(R.drawable.ic_file, path.removePrefix(arg).trimEnd('/'), (if (n == 1) "1 file" else "$n files") + if (covered) ", off with the folder above" else "")
            if (deeper) r.setOnClickListener { page("folders", path) }
            if (!covered) addSwitch(r, path, path !in off) { store.offFolders = flip(store.offFolders, path, !it); idx.refreshFiles() }
            place(r)
        }
    }

    private fun apps() {
        if (!idx.deepShortcuts) {
            group()
            row("See every shortcut", "Now you get the fixed shortcuts each app declares. Chats, playlists and other personal ones need Edgewise to be your default digital assistant.", R.drawable.ic_shield, "Set up") { assistant() }
        }
        else {
            val (n, from) = idx.shortcutTotals()
            group()
            row("Live shortcuts are on", "$n found from $from apps. Some apps offer none, or only after you've used them for a while.", R.drawable.ic_shield)
        }
        group()
        row("Create your own shortcut", "A screen inside an app, a link, or a typed action", R.drawable.ic_add) { page("new") }
        group("Apps with settings of their own")
        for (f in Index.features) {
            val about = when (f) {
                "calendar" -> "Which events show, and how far ahead"; "people" -> "Who shows up, and how to call or message each person"; "files" -> "Which folders, kinds and files show up"
                "lens" -> "What the Lens button does"; "calls" -> "Whether they show on the panel"; "phone" -> "Which settings pages show up"; else -> "Playlists, albums, artists and podcasts"
            }
            val a = idx.homeOf(f)
            if (a != null) item(a, about) { startActivity(open(this, "app", a.pkg).putExtra("key", a.key)) } else if (f != "spotify") row(titleOf(f), about) { page(f) }
        }
        closeGroup()
        filterField("Find an app", filter) { filter = it; appList() }
    }

    private fun appList() {
        val count = idx.items.filter { it.kind == Kind.SHORTCUT }.groupingBy { it.pkg to it.user }.eachCount()
        val q = Search.norm(filter)
        val list = idx.apps.distinctBy { it.pkg to it.user }
            .filter { q.isEmpty() || Search.score(q, it.text) > 0 }.sortedBy { Search.norm(it.title) }
        val (with, without) = list.partition { (count[it.pkg to it.user] ?: 0) > 0 }
        val aliases = store.aliases.entries.groupBy({ it.value }, { it.key })
        fun line(i: Item) {
            val n = count[i.pkg to i.user] ?: 0
            val about = listOfNotNull(if (n == 0) null else if (i.pkg in store.offShortcuts) "Shortcuts off" else if (n == 1) "1 shortcut" else "$n shortcuts",
                aliases[i.key]?.joinToString(", ", "Alias: "), if (i.key in store.hidden) "Hidden" else null, i.subtitle.ifEmpty { null })
            item(i, about.joinToString(". ").ifEmpty { null }) { startActivity(open(this, "app", i.pkg).putExtra("key", i.key)) }
        }
        if (with.isNotEmpty()) { group("With shortcuts"); with.forEach { line(it) } }
        if (without.isNotEmpty()) { group("Without shortcuts"); without.forEach { line(it) } }
        if (list.isEmpty()) note("No app matches \"$filter\".")
    }

    private fun appItem(): Item? = intent.getStringExtra("key")?.let { idx[it] } ?: idx.apps.firstOrNull { it.pkg == arg }

    private fun app() {
        val a = appItem() ?: return note("This app is no longer installed.")
        group()
        toggle("Show in search", null, a.key !in store.hidden) { store.hidden = flip(store.hidden, a.key, !it) }
        toggle("Pin to the panel", null, a.key in store.pins) { store.pins = if (it) store.pins + a.key else store.pins - a.key; edgewise.publishPins() }
        val engine = idx.engineOf(a.pkg)
        if (engine != null) toggle("Offer to search inside ${a.title}", "Adds it to the row under your results", engine in (store.engines ?: idx.defaultEngines())) {
            store.engines = flip(store.engines ?: idx.defaultEngines(), engine, it)
        }
        if (a.user == null || a.user == android.os.Process.myUserHandle()) for (f in idx.featuresOf(a.pkg)) when (f) {
            "calendar" -> calendar(); "people" -> people(); "files" -> files(); "lens" -> lens(); "calls" -> calls(); "phone" -> phone()
        }
        group("Aliases")
        for (w in store.aliases.filter { it.value == a.key }.keys.sorted()) row(w, null, 0, "Edit") { editAlias(a.key, a.title, w) }
        row("Add an alias", "A short word that puts ${a.title} first") { editAlias(a.key, a.title, null) }

        if (a.pkg == Spotify.PKG) {
            group("Library")
            val n = idx.items.count { it.kind == Kind.LIBRARY }
            if (n > 0) row("$n playlists, albums, artists and podcasts", "Choose which ones search shows") { page("choose", "LIBRARY") }
            row(if (Spotify.connected(this)) "Spotify is connected" else "Connect Spotify", if (Spotify.connected(this)) "Update or disconnect" else "Brings in your playlists, albums, artists and podcasts") { page("spotify") }
        }
        val own = idx.items.filter { it.kind == Kind.LINK && it.pkg == a.pkg }
        group("Your own shortcuts")
        for (l in own) row(l.title, l.subtitle, 0, "Edit") { store.links.firstOrNull { "link:${it.id}" == l.key }?.let { editLink(it, it.name, it.url) } }
        row("Create a shortcut", "To a screen or page in ${a.title}", R.drawable.ic_add) { page("new", a.pkg) }

        val list = idx.items.filter { it.kind == Kind.SHORTCUT && it.pkg == a.pkg && it.user == a.user }.sortedBy { Search.norm(it.title) }
        if (list.isEmpty()) return note("${a.title} doesn't offer any shortcuts" + if (idx.deepShortcuts) "." else " that Edgewise can see yet.")
        group("Shortcuts")
        val on = a.pkg !in store.offShortcuts
        toggle("Show this app's shortcuts", null, on) { store.offShortcuts = flip(store.offShortcuts, a.pkg!!, !it); redraw() }
        if (on) for (s in list) {
            val r = item(s, store.aliases.filter { it.value == s.key }.keys.joinToString(", ").let { if (it.isEmpty()) null else "Alias: $it" }) { shortcutMenu(s) }
            addSwitch(r, s.title, s.key !in store.hidden) { store.hidden = flip(store.hidden, s.key, !it) }
        }
    }

    // ---- Own shortcuts and Spotify ---------------------------------------------------------------

    /** With an app as argument only that app's options show; otherwise the app is chosen first. */
    private fun create() {
        val a = if (arg.isEmpty()) null else idx.apps.firstOrNull { it.pkg == arg }
        val name = a?.title ?: "an app"
        group()
        row("A screen inside $name", "Go straight to one of the screens it lets others open", R.drawable.ic_panel) { withApp(a) { screen(it) } }
        val makers = idx.makers(a?.pkg)
        if (makers.isNotEmpty()) row(if (a == null) "From an app's own shortcut list" else "From ${a.title}'s own shortcut list", "The choices it offers for your home screen", R.drawable.ic_grid) {
            look.pick(this, "Choose a kind", makers.map { it.first to it.second }, -1, null, { n -> packageManager.getActivityIcon(makers[n].third) }) { n ->
                making = makers[n].third.packageName
                try { startActivityForResult(Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(makers[n].third), MADE) } catch (e: Exception) { say("${makers[n].second} doesn't allow this") }
            }
        }
        row("A page or link", (if (a == null) "In the app, tap Share, then choose Edgewise" else "In ${a.title}, tap Share, then choose Edgewise") + ". Or paste a link here.", R.drawable.ic_link) { editLink(null, "", "") }
        if (a == null) {
            row("A typed action", "One tap for something you type often, such as \"timer 10 min tea\"", R.drawable.ic_alarm) { action() }
            row("A search", "Any site with a search page", R.drawable.ic_search) { editLink(null, "", "") }
        }
        note("What you create shows up in search. Press and hold it there to pin it or give it an alias.")
    }

    private var making = ""

    private fun withApp(a: Item?, then: (Item) -> Unit) {
        if (a != null) return then(a)
        val list = idx.apps.filter { it.user == android.os.Process.myUserHandle() }.distinctBy { it.pkg }.sortedBy { Search.norm(it.title) }
        look.pick(this, "Which app?", list.map { it.title to "" }, -1, null, { n -> list[n].icon() }) { then(list[it]) }
    }

    private fun screen(a: Item) {
        val list = idx.screens(a.pkg!!)
        if (list.isEmpty()) return say("${a.title} doesn't let other apps open its screens")
        look.pick(this, "Screens in ${a.title}", list.map { it.first to "" }, -1, "Some only work when the app opens them itself. Try it before you save.") { n ->
            val (label, go) = list[n]
            look.pick(this, label, listOf("Try it" to "", "Save it" to ""), -1, null) {
                if (it == 0) try { startActivity(Intent(go).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { say("That screen refused to open") }
                else nameIt(label.substringBefore(" ("), go.toUri(Intent.URI_INTENT_SCHEME), null)
            }
        }
    }

    private fun nameIt(suggested: String, url: String, picture: android.graphics.Bitmap?) {
        val n = input("Name", suggested)
        n.setSingleLine()
        form("Save shortcut", "Save", listOf(n), null, null) {
            val s = n.text.toString().trim()
            if (s.isEmpty()) "Give it a name" else {
                val l = Link(java.util.UUID.randomUUID().toString(), s, url)
                if (picture != null) try {
                    java.io.File(java.io.File(filesDir, "icons").apply { mkdirs() }, l.id + ".png").outputStream().use { picture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
                } catch (e: java.io.IOException) { }
                store.links = store.links + l
                idx.refreshLinks()
                say("$s added")
                null
            }
        }
    }

    private fun action() {
        val t = input("What to type, such as timer 10 min tea", "", android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val n = input("Name, such as Tea", "")
        form("Typed action", "Save", listOf(t, n), null, null) {
            val s = t.text.toString().trim()
            if (Phrases.parse(s, java.util.Calendar.getInstance()) == null) "Edgewise doesn't recognise that as an action. See What you can type." else {
                store.links = store.links + Link(java.util.UUID.randomUUID().toString(), n.text.toString().trim().ifEmpty { s }, "do:$s")
                idx.refreshLinks()
                null
            }
        }
    }

    private fun made(data: Intent?) {
        @Suppress("DEPRECATION") val go = data?.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)
        if (go == null) {
            if (data?.hasExtra("android.content.pm.extra.PIN_ITEM_REQUEST") == true) say("This app only gives that shortcut to your home screen. Try one of its screens, or share a link from it.")
            return
        }
        if (go.component == null && go.`package` == null && making.isNotEmpty() && Intent(go).setPackage(making).resolveActivity(packageManager) != null) go.setPackage(making)
        @Suppress("DEPRECATION") val name = data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME) ?: ""
        @Suppress("DEPRECATION") val icon = data.getParcelableExtra<android.graphics.Bitmap>(Intent.EXTRA_SHORTCUT_ICON)
        nameIt(name, go.toUri(Intent.URI_INTENT_SCHEME), icon)
    }

    private fun spotify() {
        if (Spotify.connected(this)) {
            val n = idx.items.count { it.kind == Kind.LIBRARY }
            group()
            row("Update now", if (n == 0) "Nothing read yet" else "$n items. Updates by itself a few times a day.", R.drawable.ic_play) { say("Reading your library"); Spotify.sync(edgewise) { say(it); if (!isDestroyed) redraw() } }
            row("Choose what search shows", null, R.drawable.ic_search) { page("choose", "LIBRARY") }
            row("Disconnect", "Removes the sign-in and the list from this phone") { Spotify.disconnect(edgewise); body.postDelayed({ if (!isDestroyed) redraw() }, 400) }
            note("Spotify asks you to sign in again after 180 days.")
            return
        }
        note("Spotify doesn't offer your library to other apps on the phone, so Edgewise has to sign in to your account. Spotify asks for a free developer ID for that, and a Premium account. You do this once, in about five minutes. A computer makes it easier.")
        group("1. Create your ID")
        row("Open Spotify's developer dashboard", "Sign in, choose Create app, and give it any name. Tick Web API.", R.drawable.ic_link) { go(Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.spotify.com/dashboard"))) }
        row(Spotify.REDIRECT, "Paste this under Redirect URIs, exactly as it is. Tap to copy.", R.drawable.ic_file) {
            (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Redirect URI", Spotify.REDIRECT)); say("Copied")
        }
        group("2. Connect")
        row("Client ID", store.spotifyId.ifEmpty { "Copy it from your app's page on the dashboard" }, R.drawable.ic_alias, if (store.spotifyId.isEmpty()) "Add" else "Edit") {
            val t = input("Client ID", store.spotifyId, android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
            form("Client ID", "Save", listOf(t), null, "Not the client secret. Edgewise never needs that.") {
                val s = t.text.toString().trim()
                if (!Regex("[0-9a-fA-F]{32}").matches(s)) "A client ID is 32 letters and numbers" else { store.spotifyId = s; null }
            }
        }
        if (store.spotifyId.isNotEmpty()) button("Sign in to Spotify") { go(Spotify.signIn(this)) }
        note("Edgewise can only read your playlists and saved items. It can't play, change or delete anything, and your password stays with Spotify.")
    }

    // ---- Choosing what shows -------------------------------------------------------------------

    private var only = "all"

    private fun shown(i: Item) = !i.quiet && i.key !in store.hidden

    private fun setShown(list: List<Item>, on: Boolean) {
        val keys = list.map { it.key }
        store.hidden = if (on) store.hidden - keys else store.hidden + keys
        val ruled = list.filter { it.kind == Kind.CONTACT || it.kind == Kind.SETTING }
        if (ruled.isNotEmpty()) {
            // What a general rule leaves out is shown by picking it, not by unhiding it.
            store.picked = if (on) store.picked + ruled.filter { !idx.byRule(it) }.map { it.key } else store.picked - ruled.map { it.key }
            val picked = store.picked
            for (p in ruled) p.quiet = !idx.byRule(p) && p.key !in picked
        }
    }

    /** The list for one kind of result, each with a switch. */
    private fun choose() = chooser(Kind.valueOf(arg))

    private fun chooser(kind: Kind) {
        val all = idx.items.filter { it.kind == kind && !(kind == Kind.EVENT && it.quiet) }
        if (all.isEmpty()) return note(if (kind == Kind.LIBRARY) "Nothing here yet. Connect Spotify first." else "Nothing found yet. Check the permission for this, or come back in a moment.")
        group()
        choice("List", null, listOf("all" to "Everything", "on" to "Only what shows", "off" to "Only what's hidden"), only) { only = it }
        filterField("Find in ${all.size}", filter) { typed ->
            filter = typed
            val q = Search.norm(typed)
            val list = all.filter { (q.isEmpty() || Search.score(q, it.text) > 0) && (only == "all" || shown(it) == (only == "on")) }.sortedBy { Search.norm(it.title) }
            if (list.isEmpty()) return@filterField note("Nothing here.")
            group()
            val what = if (q.isEmpty() && only == "all") "all ${list.size}" else "these ${list.size}"
            row("Show $what") { setShown(list, true); redraw() }
            row("Hide $what") { setShown(list, false); redraw() }
            group()
            for (i in list.take(80)) addSwitch(item(i, if (kind == Kind.CONTACT) describe(i) else i.subtitle) { if (kind == Kind.CONTACT) page("person", i.key) else shortcutMenu(i) }, i.title, shown(i)) { setShown(listOf(i), it) }
            if (list.size > 80) note("${list.size - 80} more. Type to narrow the list.")
        }
    }

    private fun describe(i: Item) = i.quick?.take(2)?.joinToString(", ") { it.subtitle }?.ifEmpty { null } ?: "No number"

    private val taps = listOf("card" to "Open the contact", "call" to "Call", "message" to "Message")

    /** Contacts and files are read again in the background, so the page is drawn again a moment later. */
    private fun soon(ms: Long) { body.postDelayed({ if (!isDestroyed && hasWindowFocus()) redraw() }, ms) }

    private fun people() {
        if (!has(Manifest.permission.READ_CONTACTS) && collecting == null) {
            if (inApp) group("Contacts in search")
            note("Edgewise needs to see your contacts first.")
            return button("Turn on") { requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 3) }
        }
        fun save() { idx.refreshContacts(); soon(700) }
        group(if (inApp) "Contacts in search" else "For everyone")
        if (inApp) row("Choose people", "Hide someone, or choose how to call or message them") { page("choose", "CONTACT") }
        choice("Who shows up", "You can add or hide people one by one below", listOf("all" to "Everyone", "starred" to "Favourites", "chosen" to "Only who I choose"), store.contactMode) { store.contactMode = it; save() }
        choice("Tapping a person", null, taps, store.contactTap) { store.contactTap = it; save() }
        val chats = idx.chatOptions()
        choice("Call with", null, listOf("call" to "Phone") + chats.filter { it.first.contains("voip") }, store.contactCall) { store.contactCall = it; save() }
        choice("Message with", "When someone doesn't have it, Edgewise uses a text message", listOf("sms" to "Text message", "mail" to "Email") + chats.filter { !it.first.contains("voip") }, store.contactMessage) { store.contactMessage = it; save() }
        if (inApp) return
        note("Tap a person to choose differently for them.")
        if (collecting == null) chooser(Kind.CONTACT)
    }

    private fun person() {
        val i = idx[arg] ?: return note("This contact is no longer there.")
        fun save() { idx.refreshContacts(); soon(700) }
        group()
        toggle("Show in search", null, shown(i)) { setShown(listOf(i), it) }
        toggle("Pin to the panel", null, i.key in store.pins) { store.pins = if (it) store.pins + i.key else store.pins - i.key; edgewise.publishPins() }
        fun id(k: Item) = k.key.substringAfterLast('|')
        fun label(k: Item) = when (id(k)) { "call" -> "Phone, ${i.phone}"; "sms" -> "Text message, ${i.phone}"; else -> k.subtitle }
        fun pick(title: String, what: String, kids: List<Item>) = choice(title, null, listOf("" to "Same as everyone") + kids.map { id(it) to label(it) }, store.contactChoice(i.key, what)) { store.setContactChoice(i.key, what, it); save() }
        group("Only for ${i.title}")
        choice("Tapping the name", null, listOf("" to "Same as everyone") + taps, store.contactChoice(i.key, "tap")) { store.setContactChoice(i.key, "tap", it); save() }
        pick("Call with", "call", i.children.filter { idx.isCall(it) })
        pick("Message with", "message", i.children.filter { idx.isMessage(it) })
        group("Aliases")
        for (w in store.aliases.filter { it.value == i.key }.keys.sorted()) row(w, null, 0, "Edit") { editAlias(i.key, i.title, w) }
        row("Add an alias", "A short word that puts ${i.title} first") { editAlias(i.key, i.title, null) }
    }

    private fun phone() {
        group(if (inApp) "Settings pages in search" else null)
        choice("Which pages", "Common covers about 30 pages such as Wi-Fi and Battery. Everything adds all pages your phone lets other apps open.", listOf("all" to "Everything", "common" to "Common pages"), store.settingScope) {
            store.settingScope = it; idx.refreshSettings(); soon(900)
        }
        toggle("Show phone settings in search", null, Kind.SETTING.name !in store.offTypes) { store.offTypes = flip(store.offTypes, Kind.SETTING.name, !it) }
        if (inApp) { row("Choose pages", "Switch off the ones you never need, or pin one") { page("choose", "SETTING") }; return }
        note("Switch off the pages you never need. Tap one to open it, pin it or give it an alias.")
        if (collecting == null) chooser(Kind.SETTING)
    }

    private fun lens() {
        group(if (inApp) "Lens button" else null)
        toggle("Show the Lens button", "Next to the search field", store.lens) { store.lens = it }
        fun names(l: List<Lens.Choice>) = l.map { it.label to it.detail }
        val tap = Lens.choices
        row("Tap", Lens.choice(store.lensTap).detail, Lens.icon(store.lensTap), Lens.label(store.lensTap)) {
            look.pick(this, "When you tap it", names(tap), tap.indexOfFirst { it.id == store.lensTap }, null) { store.lensTap = tap[it].id; shotAccess(tap[it].id); redraw() }
        }
        val hold = tap + Lens.settings
        row("Press and hold", null, 0, Lens.label(store.lensHold)) {
            look.pick(this, "When you press and hold it", names(hold), hold.indexOfFirst { it.id == store.lensHold }, null) { store.lensHold = hold[it].id; shotAccess(hold[it].id); redraw() }
        }
        group("Try it")
        for (c in tap) if (c.id != "ask") row(c.label, null, c.icon) { Lens.run(this, look, c.id) { } }
        note(if (!Lens.ready(this)) "Install or turn on the Google app to use Lens." else if (Lens.direct(this) != null) "Lens opens through the Google app's own Lens screen." else "Your version of the Google app doesn't offer its Lens screen, so Edgewise uses the next best way in.")
    }

    private fun shotAccess(id: String) { if (id == "shot" && !Environment.isExternalStorageManager()) startActivity(open(this, "perms").putExtra("find", "All files access")) }

    private fun files() {
        if (!Environment.isExternalStorageManager() && collecting == null) {
            if (inApp) group("Files in search")
            note("File search needs all files access.")
            return button("Turn on") { allFiles() }
        }
        fun save() { idx.refreshFiles(); soon(1200) }
        val n = idx.items.count { it.kind == Kind.FILE }
        group(if (inApp) "Files in search" else null)
        toggle("Show files in search", null, Kind.FILE.name !in store.offTypes) { store.offTypes = flip(store.offTypes, Kind.FILE.name, !it) }
        row("See which files show up", "$n files. Hide the ones you don't want.", R.drawable.ic_search) { page("choose", "FILE") }
        row("Folders", "Choose where to look", R.drawable.ic_file) { page("folders") }
        choice("How old", null, listOf(0 to "Any age", 31 to "Changed this month", 92 to "Last 3 months", 366 to "Last year"), store.fileDays) { store.fileDays = it; save() }
        toggle("Hidden files and folders", "Ones whose name starts with a dot, mostly app leftovers", store.dotFiles) { store.dotFiles = it; save() }
        group("Kinds of file")
        for (k in idx.fileKinds) toggle(k, null, k !in store.offFileKinds) { store.offFileKinds = flip(store.offFileKinds, k, !it); save() }
        note("The newest 15,000 files that pass these settings are searchable.")
    }

    /** Drawn as part of an app's own page rather than as a page by itself. */
    private val inApp get() = name == "app"

    private fun calls() {
        group(if (inApp) "On the panel" else null)
        missedCalls()
    }

    private fun calendar() {
        if (!has(Manifest.permission.READ_CALENDAR) && collecting == null) {
            if (inApp) group("Events")
            note("Edgewise needs to see your calendar first.")
            return button("Turn on") { requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 1) }
        }
        group("Events on the panel")
        upcomingEvents()
        choice("How far ahead", "Also for reminders kept in Edgewise", ahead, store.aheadHours) { store.aheadHours = it; idx.refreshEvents() }
        slider("Show at most", 1, 20, store.aheadMax, "") { store.aheadMax = it }
        toggle("All-day events", "Birthdays, holidays and trips", store.showAllDay) { store.showAllDay = it }
        note("Swipe an event or missed call sideways, or tap its cross, to take it off the panel. It stays in your calendar and call log.")
        if (store.dismissed.isNotEmpty()) row("Bring back removed items", "${store.dismissed.size} taken off the panel") { store.dismissed = emptySet(); say("They're back"); redraw() }
        group("Events in search")
        toggle("Show events in search", null, Kind.EVENT.name !in store.offTypes) { store.offTypes = flip(store.offTypes, Kind.EVENT.name, !it) }
        choice("Which events", "A repeating event shows once, with its next date", listOf(3 to "Next 3 days", 7 to "Next week", 14 to "Next 2 weeks", 31 to "Next month", 92 to "Next 3 months", Agenda.FUTURE to "All future events", Agenda.ALL to "All events, past ones too"), store.eventDays) {
            store.eventDays = it; idx.refreshEvents(); soon(700)
        }
        val n = idx.items.count { it.kind == Kind.EVENT && !it.quiet }
        row("See which events show up", if (n == 1) "1 event" else "$n events") { page("choose", "EVENT") }
        val all = if (collecting == null) Dests.everyCalendar(this) else emptyList()
        if (all.isNotEmpty()) group("Calendars")
        for ((id, title, account) in all) toggle(title, account.ifEmpty { null }, id !in store.offCalendars) { store.offCalendars = flip(store.offCalendars, id, !it); idx.refreshEvents() }
    }

    private fun shortcutMenu(s: Item) {
        val alias = store.aliases.filter { it.value == s.key }.keys.firstOrNull()
        val pinned = s.key in store.pins
        look.pick(this, s.title, listOf("Open it" to "", (if (pinned) "Unpin" else "Pin to the panel") to "", (if (alias == null) "Add an alias" else "Change alias") to (alias ?: "")), -1, null) {
            when (it) {
                0 -> edgewise.run(s, this)
                1 -> { store.pins = if (pinned) store.pins - s.key else store.pins + s.key; edgewise.publishPins() }
                else -> editAlias(s.key, s.title, alias)
            }
        }
    }

    private fun aliases() {
        val all = store.aliases.toSortedMap()
        if (all.isEmpty()) note("An alias is a short word that puts one thing first, such as \"b\" for your bank app.")
        else {
            group()
            for ((w, k) in all) {
                val i = idx[k]
                val engine = k.startsWith("engine:")
                val name = i?.title ?: if (engine) store.links.firstOrNull { "engine:${it.id}" == k }?.name ?: k.removePrefix("engine:") else "Removed item"
                row(w, name + (i?.subtitle?.let { if (it.isEmpty()) "" else ", $it" } ?: if (engine) ", search engine" else ""), 0, "Edit") { editAlias(k, name, w) }
            }
        }
        button("Add an alias") {
            val list = (store.pins.mapNotNull { idx[it] } + idx.apps.sortedBy { Search.norm(it.title) }).distinctBy { it.key }
            look.pick(this, "Alias for", list.map { it.title to it.subtitle }, -1, null, { n -> list[n].icon() }) { editAlias(list[it].key, list[it].title, null) }
        }
        note("For a shortcut inside an app, open Search, Apps, then the app. In the panel you can also press and hold anything and choose Set alias.")
    }

    private fun engines() {
        val on = store.engines ?: idx.defaultEngines()
        val aliases = store.aliases.entries.groupBy({ it.value }, { it.key })
        note("These appear under your results. Type a word and then your search to go straight there: yt cats. The words work even when an engine is off.")
        group()
        val probe = idx.engineItems()
        for (n in idx.engineNames()) {
            val i = probe.first { it.key == "engine:$n" }
            val words = (listOfNotNull(idx.builtInWord(i)) + (aliases[i.key] ?: emptyList())).joinToString(", ")
            val r = item(i, words) { editAlias(i.key, i.title, aliases[i.key]?.firstOrNull()) }
            addSwitch(r, n, n in on) { store.engines = flip(store.engines ?: idx.defaultEngines(), n, it) }
        }
        group("Yours")
        for (l in store.links.filter { it.isSearch }) row(l.name, l.url, 0, "Edit") { editLink(l, l.name, l.url) }
        row("Add a search", "Any site with a search page") { editLink(null, "", "") }
    }

    // ---- Actions -------------------------------------------------------------------------------

    private fun dest(title: String, sub: String, now: String, options: () -> List<Dest>, save: (String) -> Unit) = pictured(title, sub, Dests.label(this, now), { Dests.icon(this, now) }) {
        val list = options()
        look.pick(this, title, list.map { it.label to it.detail } + ("Ask the first time" to ""), list.indexOfFirst { it.id == now }, null, { n -> if (n < list.size) Dests.icon(this, list[n].id) else null }) { save(if (it < list.size) list[it].id else ""); redraw() }
    }

    private fun actions() {
        note("Choose which app receives what you type.")
        group()
        dest("Reminders", "remind me to pay rent at 9pm", store.destRemind, { Dests.reminders(this) }) { pickCalendar(it) { d -> store.destRemind = d } }
        dest("Events", "add event lunch with Ali friday 13:00", store.destEvent, { Dests.events(this) }) { pickCalendar(it) { d -> store.destEvent = d } }
        dest("Notes", "note buy milk", store.destNote, { Dests.notes(this, all = true) }) { store.destNote = it }
        dest("Timers and alarms", "timer 10 min, alarm 7:30", store.destClock, { Dests.clocks(this) }) { store.destClock = it }
        note("Choosing a calendar saves reminders straight away, with an alert at the right time. Other apps open with the text filled in, because Android gives no way to save into them directly.")
        group()
        row("What you can type", "Examples") { page("help") }
    }

    private fun pickCalendar(id: String, save: (String) -> Unit) {
        save(id)
        if (id == "cal:?") requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR), 2)
    }

    private fun money() {
        group()
        toggle("Internet use", "For rates, link names and icons, and your Spotify library. Amounts you type never leave your phone.", store.online) { store.online = it; if (it) Net.rates(edgewise) { redraw() } }
        val mine = store.currencies
        group("Show amounts in")
        mine.forEachIndexed { n, code ->
            row(currency(code), if (n == 0) "Shown first" else null, 0, "Change") {
                val acts = listOf("first" to "Show first", "up" to "Move up", "out" to "Remove").filter { (a, _) -> if (a == "out") mine.size > 1 else if (a == "up") n > 1 else n > 0 }
                if (acts.isEmpty()) page("currencies") else look.pick(this, currency(code), acts.map { it.second to "" }, -1, null) {
                    val rest = mine - code
                    store.currencies = when (acts[it].first) { "first" -> listOf(code) + rest; "up" -> rest.take(n - 1) + code + rest.drop(n - 1); else -> rest }
                    redraw()
                }
            }
        }
        row("Add or remove currencies", "Choose as many as you like", R.drawable.ic_add) { page("currencies") }
        note("\"20 usd\" shows the amount in all of these. \"20 usd to pkr\" shows only that one, and \"20 usd to pkr and eur\" both.")
        group("Rates")
        row("Update rates now", if (store.ratesAt == 0L) "No rates yet" else "Last updated " + Tools.moment(store.ratesAt, false)) {
            if (!store.online) say("Turn on live rates first") else Net.rates(edgewise) { ok -> say(if (ok) "Rates updated" else "Couldn't update. Check your connection, or try again in a minute."); if (!isDestroyed) redraw() }
        }
        group()
        row("Rates By Exchange Rate API", "Refreshed once a day. Your bank's rate will differ a little.") { go(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.exchangerate-api.com"))) }
    }

    private fun currency(code: String) = code + try { ", " + java.util.Currency.getInstance(code).getDisplayName(java.util.Locale.ENGLISH) } catch (e: Exception) { "" }

    private fun currencies() {
        val common = listOf("EUR", "USD", "GBP", "PKR", "INR", "AED", "SAR", "TRY", "CHF", "CAD", "AUD", "JPY", "CNY")
        val before = store.currencies
        val known = (before + common + store.rates.keys.sorted()).distinct()
        if (store.rates.isEmpty()) note("Update the rates once to see every currency.")
        filterField("Find a currency", filter) { typed ->
            filter = typed
            val q = Search.norm(typed)
            val list = known.filter { q.isEmpty() || Search.score(q, Search.Text(currency(it), Money.words(it))) > 0 }
            if (list.isEmpty()) return@filterField note("No currency matches \"$typed\".")
            group()
            for (code in list.take(80)) toggle(currency(code), null, code in store.currencies) { on ->
                val now = store.currencies
                if (!on && now == listOf(code)) { say("Keep at least one"); redraw() } else store.currencies = if (on) now + code else now - code
            }
            if (list.size > 80) note("${list.size - 80} more. Type to find them.")
        }
    }

    private fun kept() {
        group("Links and searches")
        for (l in store.links) row(l.name, l.url, 0, "Edit") { editLink(l, l.name, l.url) }
        row("Add a link or search", "Or share a page, album or playlist to Edgewise from any app") { editLink(null, "", "") }
        group("Reminders")
        for (r in store.reminders.sortedBy { it.at }) row(r.text, Tools.moment(r.at, false) + if (r.repeat.isEmpty()) "" else ", " + Actions.repeatText(r.repeat), 0, "Open") { editReminder(r) }
        if (store.reminders.isEmpty()) row("None", "Reminders you send to another app live there")
        group("Notes")
        for (n in store.notes) row(n.text.lines().first(), null, 0, "Open") { editNote(n) }
        row("New note") { editNote(null) }
        group("Bookmarks")
        val marks = store.bookmarks.size
        row(if (marks == 0) "Import bookmarks" else "$marks imported", if (marks == 0) "Use the HTML file that Chrome, Edge or Firefox exports on a computer" else "Importing again replaces them", 0, "Import") {
            pick(BOOKMARKS, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"))
        }
        if (marks > 0) row("Remove bookmarks") { store.bookmarks = emptyList(); idx.refreshLinks(); redraw() }
    }

    // ---- Permissions, data, help -----------------------------------------------------------------

    private fun allFiles() = go(Intent("android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION", me()), Intent("android.settings.MANAGE_ALL_FILES_ACCESS_PERMISSION"))
    private fun assistant() = go(Intent(Settings.ACTION_VOICE_INPUT_SETTINGS), Intent("android.settings.MANAGE_DEFAULT_APPS_SETTINGS"))

    private fun perms() {
        fun line(title: String, sub: String, on: Boolean, tap: () -> Unit) = row(title, sub, 0, if (on) "On" else "Turn on", tap)
        fun ask(vararg p: String) = requestPermissions(arrayOf(*p), 3)
        note("All optional. Each one only adds what it says.")
        group("Edge bar")
        line("Appear on top", "Shows the bar over other apps", Settings.canDrawOverlays(this)) { go(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me())) }
        line("Keep running", "Stops battery saving from closing the bar. In App info, open Battery and choose Unrestricted.", (getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName)) {
            go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me()))
        }
        line("Accessibility", "For the Back, Home, Recent apps, screenshot, lock and notification gestures, and for Let permission questions through. Edgewise can't read your screen with it.", ReachService.on) { go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        group("Search")
        line("Default digital assistant", "Makes every app's live shortcuts available: chats, playlists, pages. Replaces Gemini or Bixby in that role.", idx.deepShortcuts) { assistant() }
        line("Usage access", "Shows apps you opened anywhere on the phone under Recently opened, learns what is usual for the time of day, and ranks the ones you use most first", idx.usageAllowed()) { go(Intent("android.settings.USAGE_ACCESS_SETTINGS", me()), Intent("android.settings.USAGE_ACCESS_SETTINGS")) }
        line("Contacts", "Find people and message or call them", has(Manifest.permission.READ_CONTACTS)) { ask(Manifest.permission.READ_CONTACTS) }
        line("All files access", "Find documents and downloads by name", Environment.isExternalStorageManager()) { allFiles() }
        group("Panel and actions")
        line("Notification access", "Shows how many notifications each app has waiting. Edgewise only counts them and keeps no text.", Badges.allowed(this)) {
            go(Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS").putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", android.content.ComponentName(this, BadgeService::class.java).flattenToString()),
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        line("Calendar", "Show events, and save reminders and events you type", Dests.canCalendar(this)) { ask(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR) }
        line("Call history", "Show missed calls", has(Manifest.permission.READ_CALL_LOG)) { ask(Manifest.permission.READ_CALL_LOG) }
        line("Phone", "Call with one tap instead of opening the dialler", has(Manifest.permission.CALL_PHONE)) { ask(Manifest.permission.CALL_PHONE) }
        line("Notifications", "Alerts for reminders kept in Edgewise", Reminders.allowed(this)) {
            if (android.os.Build.VERSION.SDK_INT >= 33 && !has(Reminders.PERMISSION)) ask(Reminders.PERMISSION)
            else go(Intent("android.settings.APP_NOTIFICATION_SETTINGS").putExtra("android.provider.extra.APP_PACKAGE", packageName))
        }
        group()
        row("Something greyed out?", "Open App info, tap the three dots at the top right, then Allow restricted settings", 0, "App info") { go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me())) }
    }

    private fun data() {
        group("Backup")
        row("Save a backup", "Settings, pins, aliases, notes, links and habits in one readable file") {
            pick(SAVE, Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").putExtra(Intent.EXTRA_TITLE, "edgewise-backup.json"))
        }
        row("Restore a backup", "Replaces everything now in Edgewise") { pick(RESTORE, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")) }
        group("Privacy")
        row("Forget my habits", "Clears what you use most, what is usual at which hour, and your recent searches") {
            look.show(look.dialog(this).setTitle("Forget your habits?").setMessage("Pins, aliases, notes and links stay.").setPositiveButton("Forget") { _, _ -> store.forgetHabits(); idx.forgetHabits(); say("Habits forgotten") }.setNegativeButton("Cancel", null))
        }
        note("Edgewise has no server and sends nothing to its maker. If Google backup is on, Android may include your settings, notes and habits in your own phone backup; your Spotify sign-in is left out. Edgewise only goes online for currency rates, the names and icons of links and search engines you use, and your Spotify library if you connect it. Site icons come from Google, which then sees the site's name. You can turn all of that off under Actions, Currency.")
        group("About")
        note("Edgewise is free software under the GNU General Public License, version 3. It comes without any warranty. It includes the Kotlin standard library, under the Apache License 2.0.")
    }

    private fun help() {
        for ((title, lines) in listOf(
            "Reminders" to listOf("remind me to pay rent at 9pm", "remind me tomorrow morning to call Sara", "remind me in half an hour to check the oven", "remind me every monday at 9:00 to send the report"),
            "Events" to listOf("add event lunch with Ali friday 13:00-14:00", "meeting with Tom tomorrow at 3pm for 30 min", "dentist 5 jan 14:30"),
            "Timers and alarms" to listOf("timer 10 min pasta", "alarm 7:30", "alarm 7 every weekday"),
            "Notes" to listOf("note buy milk"),
            "Getting around" to listOf("train to Utrecht Centraal", "bus from Rotterdam Centraal to Delft", "bike to Kralingse Plas", "walk to Markthal", "to Amsterdam by train"),
            "Chance" to listOf("flip a coin", "roll 2 dice", "2d20", "random 1-50"),
            "People and places" to listOf("call Sara", "whatsapp Sara: running late", "navigate to Rotterdam Centraal", "play lofi beats on spotify"),
            "Currency" to listOf("100 eur to pkr", "100 eur to pkr and usd", "\$25", "5k pkr to eur"),
            "Sums, units and dates" to listOf("20% of 80", "10 km in miles", "days until 25 dec", "in 45 days", "week number", "time in karachi"),
            "Search somewhere" to listOf("yt cats", "mp pharmacy", "wk rotterdam", "cl explain dax")
        )) { group(title); for (l in lines) row(l, null, 0, null) { startActivity(PanelActivity.intent(this, true, false).putExtra("text", l)) } }
        note("Tap an example to try it. Dates read as day, then month. Many actions also work in Dutch: herinner me morgen om 9 uur aan de huur.")
    }

    // ---- Files ---------------------------------------------------------------------------------

    private fun pick(code: Int, i: Intent) = try { startActivityForResult(i.addCategory(Intent.CATEGORY_OPENABLE), code) } catch (e: Exception) { say("No file picker found") }
    private fun read(uri: Uri) = contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code == MADE) { if (result == RESULT_OK) made(data); return }
        val uri = data?.data
        if (result != RESULT_OK || uri == null) return
        say(try {
            when (code) {
                SAVE -> { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(store.export().toByteArray()) }; "Backup saved" }
                RESTORE -> if (store.import(read(uri))) {
                    Reminders.scheduleAll(edgewise); IconLoader.clear(); idx.refresh(true); sync(); "Backup restored"
                } else "That file isn't an Edgewise backup. Nothing was changed."
                else -> {
                    val found = Bookmarks.parse(read(uri))
                    if (found.isNotEmpty()) { store.bookmarks = found; idx.refreshLinks() }
                    if (found.isEmpty()) "No bookmarks found in that file" else "${found.size} bookmarks imported"
                }
            }
        } catch (e: Exception) {
            "Couldn't use that file"
        })
    }

    companion object {
        private const val SAVE = 10
        private const val RESTORE = 11
        private const val BOOKMARKS = 12
        private const val MADE = 13

        /** A feature's settings open on the page of the app they belong to, or by themselves if the phone has no such app. */
        fun open(c: Context, page: String, arg: String? = null): Intent {
            val home = if (arg == null && page in Index.features && page != "spotify" && page != "lens") c.edgewise.index.homeOf(page) else null
            return if (home != null) plain(c, "app", home.pkg).putExtra("key", home.key) else plain(c, page, arg)
        }

        private fun plain(c: Context, page: String, arg: String?): Intent = Intent(c, PageActivity::class.java).putExtra("page", page).putExtra("arg", arg).addFlags(if (c is Screen) 0 else Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Permissions that most people will want and that are still off. */
        fun missing(c: Context): Int = listOf(Settings.canDrawOverlays(c), c.checkSelfPermission(Manifest.permission.READ_CONTACTS) == 0, Environment.isExternalStorageManager(), Dests.canCalendar(c),
            c.checkSelfPermission(Manifest.permission.READ_CALL_LOG) == 0, (c.getSystemService(Context.POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(c.packageName)).count { !it }
    }
}
