package app.edgewise

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/** Settings home. */
class MainActivity : PageActivity() {
    override val heading get() = "Edgewise"
    private var query = ""
    private var all: List<Found> = emptyList()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b == null) handle(intent)
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        handle(i)
    }

    private fun handle(i: Intent) {
        i.getStringExtra("linkUrl")?.let { url -> i.removeExtra("linkUrl"); editLink(null, i.getStringExtra("linkName") ?: "", url) }
        i.getStringExtra("note")?.let { id -> store.notes.firstOrNull { it.id == id }?.let { editNote(it) } }
        i.getStringExtra("reminder")?.let { id -> store.reminders.firstOrNull { it.id.toString() == id }?.let { editReminder(it) } }
    }

    override fun onResume() {
        all = emptyList()
        super.onResume()
        EdgeService.sync(this)
        edgewise.index.refresh() // a permission may have just been switched on in system settings
    }

    override fun draw() = filterField("Search settings", query) { q ->
        query = q
        if (q.isBlank()) home() else {
            if (all.isEmpty()) all = everySetting()
            find(q)
        }
    }

    private fun find(typed: String) {
        val q = Search.norm(typed)
        // The name counts most, then the page and heading it is under, then its description.
        val hits = all.map { f ->
            val name = Search.score(q, Search.Text(f.title, ""))
            f to maxOf(if (name > 0) name + 10 else 0.0, Search.score(q, Search.Text(f.title, where(f) + " " + f.section)), if (q.length > 2 && Search.norm(f.detail).contains(q)) 30.0 else 0.0) * (if (f.value == "page") 1.1 else 1.0)
        }.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }.take(30)
        val apps = idx.apps.map { it to Search.score(q, it.text) }.filter { it.second >= 60 }.sortedByDescending { it.second }.map { it.first }.take(5)
        if (hits.isNotEmpty()) group("Settings")
        val twice = hits.groupingBy { it.title }.eachCount()
        for (h in hits) {
            if (h.value == "page") { row(h.title, "Settings page", 0, null) { startActivity(open(this, h.page)) }; continue }
            val path = where(h) + if (h.section.isNotEmpty() && h.section != h.title) " \u203a " + h.section else ""
            // A description tells apart settings with the same name, and says what an unfamiliar one does.
            val about = h.detail.takeIf { it.isNotEmpty() && (twice.getValue(h.title) > 1 || it.length < 90) }?.let { "\n" + it.take(110) + if (it.length > 110) "..." else "" } ?: ""
            row(h.title, path + about, 0, h.value.takeIf { it.isNotEmpty() && it.length < 24 }) { startActivity(open(this, h.page).putExtra("find", h.title).putExtra("section", h.section)) }
        }
        if (apps.isNotEmpty()) group("Apps")
        for (a in apps) item(a, "Its settings, shortcuts and aliases") { startActivity(open(this, "app", a.pkg).putExtra("key", a.key)) }
        if (hits.isEmpty() && apps.isEmpty()) note("No setting matches \"$typed\".")
    }

    /** The page a setting is on, as you would find it: a feature's settings live with its app. */
    private fun where(f: Found) = idx.homeOf(f.page)?.title ?: titleOf(f.page)

    private fun home() {
        if (edgewise.crashFile.exists()) {
            group()
            row("Edgewise stopped unexpectedly", "Share the report so it can be fixed", R.drawable.ic_help, "Share") {
                val report = try { edgewise.crashFile.readText() } catch (e: Exception) { "" }
                edgewise.crashFile.delete()
                go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), null))
            }
        }
        val overlay = Settings.canDrawOverlays(this)
        group()
        toggle("Edge bar", if (overlay) "Swipe in from the side of the screen" else "Needs permission to appear on top of other apps", store.edgeOn && overlay, R.drawable.ic_bar) { on ->
            store.edgeOn = on
            if (on && !overlay) go(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me())) else EdgeService.sync(this)
        }
        row("Try the panel", null, R.drawable.ic_panel) { startActivity(PanelActivity.intent(this, false, store.left && !store.right)) }
        val missing = missing(this)
        if (missing > 0) row("Permissions", "$missing not turned on. Each one adds a feature.", R.drawable.ic_shield) { page("perms") }

        group("Edge and panel")
        row("Bar", "Side, place, size and colour", R.drawable.ic_bar) { page("bar") }
        row("Gestures", "What each swipe or tap does", R.drawable.ic_gesture) { page("gestures") }
        row("Panel", "Full screen or at the edge, and what it shows", R.drawable.ic_panel) { page("panel") }
        row("Theme", "Colours, dark mode and blur", R.drawable.ic_palette) { page("theme") }

        group("Search")
        row("What search shows", "Pick result types, settings and shortcuts, and recent searches", R.drawable.ic_search) { page("search") }
        row("Apps and shortcuts", "Settings per app: calendar, contacts, files, phone settings, Spotify and every app's shortcuts", R.drawable.ic_grid) { page("apps") }
        row("Create a shortcut", "To a screen, a link or a typed action", R.drawable.ic_add) { page("new") }
        row("Aliases", "Short words that open an app or shortcut", R.drawable.ic_alias) { page("aliases") }
        row("Search engines", "Pass a search to another app or site", R.drawable.ic_link) { page("engines") }

        group("Actions")
        row("Typed actions", "Where reminders, events, notes and timers go", R.drawable.ic_alarm) { page("actions") }
        row("Tools", "Screenshot, recorder, compass, level, coin and more", R.drawable.ic_t_compass) { page("tools") }
        row("Currency", "Which currencies amounts are shown in, and live rates", R.drawable.ic_money) { page("money") }
        row("Kept in Edgewise", "Links, bookmarks, notes and reminders", R.drawable.ic_bookmark) { page("kept") }

        group("More")
        row("What you can type", "Examples", R.drawable.ic_help) { page("help") }
        if (missing == 0) row("Permissions", "All turned on", R.drawable.ic_shield) { page("perms") }
        row("Backup and privacy", null, R.drawable.ic_file) { page("data") }
    }

    companion object {
        fun show(c: Context, what: String, id: String): Intent = Intent(c, MainActivity::class.java).putExtra(what, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
