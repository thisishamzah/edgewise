package app.edgewise

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout

/** Settings home: a search field at the top, the main tabs at the bottom within reach of the thumb, and each tab's own pages in between. */
class MainActivity : PageActivity() {
    override val hasTitle = false
    private var query = ""
    private var all: List<Found> = emptyList()
    private lateinit var field: EditText
    private lateinit var chips: LinearLayout
    private lateinit var chipScroll: HorizontalScrollView
    private lateinit var nav: LinearLayout
    /** The page each main tab was on, so coming back to a tab brings back its page. */
    private val last = HashMap<String, String>()

    private val shown get() = intent.getStringExtra("page") ?: "bar"
    private val tab get() = tabs.firstOrNull { t -> t.pages.any { it.first == shown } } ?: tabs[0]

    override fun onCreate(b: Bundle?) {
        intent.putExtra("page", b?.getString("page") ?: shown)
        super.onCreate(b)
        if (b == null) handle(intent)
    }

    override fun onSaveInstanceState(b: Bundle) {
        super.onSaveInstanceState(b)
        b.putString("page", shown)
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
        bars()
        EdgeService.sync(this)
        edgewise.index.refresh() // a permission may have just been switched on in system settings
    }

    // ---- The bars around the page ----------------------------------------------------------------

    override fun frame(): View {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.isFocusableInTouchMode = true // keeps the search field from taking the focus, and the keyboard with it
        root.addView(top(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        chips = LinearLayout(this)
        chips.setPadding(look.dp(13), look.dp(4), look.dp(13), look.dp(8))
        chipScroll = HorizontalScrollView(this)
        chipScroll.isHorizontalScrollBarEnabled = false
        chipScroll.addView(chips)
        root.addView(chipScroll, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        scroll.setPadding(look.dp(16), 0, look.dp(16), look.dp(24))
        root.addView(scroll, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        nav = LinearLayout(this)
        nav.setBackgroundColor(look.raised)
        root.addView(nav, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        root.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val keys = i.getInsets(WindowInsets.Type.ime()).bottom
            v.setPadding(s.left, s.top + look.dp(8), s.right, if (keys > s.bottom) keys else 0)
            nav.setPadding(look.dp(4), look.dp(8), look.dp(4), s.bottom + look.dp(6))
            nav.visibility = if (keys > s.bottom) View.GONE else View.VISIBLE
            i
        }
        return root
    }

    private fun top(): View {
        val row = LinearLayout(this)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setPadding(look.dp(16), 0, look.dp(6), look.dp(6))
        val box = FrameLayout(this)
        box.background = look.box(look.raised, 26)
        field = EditText(this)
        field.hint = "Search settings"
        field.setSingleLine()
        field.textSize = 16f
        field.setTextColor(look.text)
        field.setHintTextColor(look.muted)
        field.background = null
        field.setPadding(look.dp(50), 0, look.dp(48), 0)
        box.addView(field, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val glass = ImageView(this)
        glass.setImageResource(R.drawable.ic_search)
        glass.setColorFilter(look.muted)
        glass.scaleType = ImageView.ScaleType.CENTER
        box.addView(glass, FrameLayout.LayoutParams(look.dp(50), MATCH_PARENT, Gravity.START))
        val x = button(R.drawable.ic_close, "Clear search") { leaveSearch() }
        x.visibility = View.GONE
        box.addView(x, FrameLayout.LayoutParams(look.dp(48), look.dp(48), Gravity.END or Gravity.CENTER_VERTICAL))
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                query = s.toString()
                x.visibility = if (query.isEmpty()) View.GONE else View.VISIBLE
                bars()
                redraw(0)
            }
        })
        row.addView(box, LinearLayout.LayoutParams(0, look.dp(50), 1f))
        val open = look.label(this, "Try it", 15f, look.accent, 1)
        open.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        open.gravity = Gravity.CENTER
        open.contentDescription = "Try the panel"
        open.background = look.tap(0, 24)
        open.setPadding(look.dp(12), 0, look.dp(12), 0)
        open.setOnClickListener { tryPanel() }
        row.addView(open, LinearLayout.LayoutParams(WRAP_CONTENT, look.dp(48)).apply { marginStart = look.dp(4) })
        return row
    }

    private fun button(icon: Int, name: String, tap: () -> Unit) = ImageView(this).apply {
        setImageResource(icon)
        setColorFilter(look.text)
        scaleType = ImageView.ScaleType.CENTER
        contentDescription = name
        background = look.tap(0, 24)
        setOnClickListener { tap() }
    }

    private fun leaveSearch() {
        field.setText("")
        field.clearFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
    }

    /** Draws both rows of tabs for the page that is showing. */
    private fun bars() {
        val now = tab
        last[now.name] = shown
        chipScroll.visibility = if (query.isBlank()) View.VISIBLE else View.GONE
        chips.removeAllViews()
        val missing = missing(this)
        for ((page, name) in now.pages) {
            val on = page == shown
            val t = look.label(this, if (page == "perms" && missing > 0) "$name ($missing off)" else name, 14.5f, if (on) look.onAccent else look.text, 1)
            t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            t.gravity = Gravity.CENTER
            t.setPadding(look.dp(13), 0, look.dp(13), 0)
            t.background = look.tap(if (on) look.accent else look.raised, 20)
            t.isSelected = on
            t.setOnClickListener { show(page) }
            chips.addView(t, LinearLayout.LayoutParams(WRAP_CONTENT, look.dp(40)).apply { marginStart = look.dp(3); marginEnd = look.dp(3) })
            if (on) chipScroll.post { chipScroll.smoothScrollTo(t.left - (chipScroll.width - t.width) / 2, 0) }
        }
        nav.removeAllViews()
        for (t in tabs) {
            val on = t === now && query.isBlank()
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.VERTICAL
            cell.setGravity(Gravity.CENTER_HORIZONTAL)
            cell.contentDescription = t.name
            cell.isSelected = on
            val v = ImageView(this)
            v.setImageResource(t.icon)
            v.setColorFilter(if (on) look.text else look.muted)
            v.scaleType = ImageView.ScaleType.CENTER
            v.background = look.tap(if (on) look.tint else 0, 16)
            cell.addView(v, LinearLayout.LayoutParams(look.dp(60), look.dp(32)))
            val name = look.label(this, t.name, 12.5f, if (on) look.text else look.muted, 1)
            if (on) name.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            name.setPadding(0, look.dp(3), 0, 0)
            cell.addView(name, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            // Pressing the tab you are on goes back to its first page.
            cell.setOnClickListener { show(if (t === tab && query.isBlank()) t.pages[0].first else last[t.name] ?: t.pages[0].first) }
            nav.addView(cell, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
    }

    private fun show(page: String) {
        EdgeService.placing = false
        intent.putExtra("page", page)
        filter = ""
        if (query.isNotEmpty()) leaveSearch() // draws the page as well
        else { bars(); redraw(0) }
        body.alpha = 0f
        body.animate().alpha(1f).setDuration(140).start()
    }

    // ---- What is on the page ---------------------------------------------------------------------

    override fun draw() {
        if (query.isNotBlank()) {
            if (all.isEmpty()) all = everySetting()
            return find(query)
        }
        if (edgewise.crashFile.exists()) {
            group()
            row("Edgewise stopped unexpectedly", "Share the report so it can be fixed", R.drawable.ic_help, "Share") {
                val report = try { edgewise.crashFile.readText() } catch (e: Exception) { "" }
                edgewise.crashFile.delete()
                go(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report), null))
            }
        }
        super.draw()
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
            if (h.value == "page") { row(h.title, "Settings page", 0, null) { arrive(h, false) }; continue }
            val path = where(h) + if (h.section.isNotEmpty() && h.section != h.title) " \u203a " + h.section else ""
            // A description tells apart settings with the same name, and says what an unfamiliar one does.
            val about = h.detail.takeIf { it.isNotEmpty() && (twice.getValue(h.title) > 1 || it.length < 90) }?.let { "\n" + it.take(110) + if (it.length > 110) "..." else "" } ?: ""
            row(h.title, path + about, 0, h.value.takeIf { it.isNotEmpty() && it.length < 24 }) { arrive(h, true) }
        }
        if (apps.isNotEmpty()) group("Apps")
        for (a in apps) item(a, "Its settings, shortcuts and aliases") { startActivity(open(this, "app", a.pkg).putExtra("key", a.key)) }
        if (hits.isEmpty() && apps.isEmpty()) note("No setting matches \"$typed\".")
    }

    /** Goes to a search result: on its tab, or on its app's page. */
    private fun arrive(f: Found, mark: Boolean) {
        val here = tabs.any { t -> t.pages.any { it.first == f.page } }
        val i = if (here) intent else open(this, f.page)
        if (mark) i.putExtra("find", f.title).putExtra("section", f.section)
        if (here) show(f.page) else startActivity(i)
    }

    /** The page a setting is on, as you would find it: its tabs, or the app a feature belongs to. */
    private fun where(f: Found): String {
        for (t in tabs) t.pages.firstOrNull { it.first == f.page }?.let { return t.name + " \u203a " + it.second }
        return idx.homeOf(f.page)?.title ?: titleOf(f.page)
    }

    companion object {
        fun show(c: Context, what: String, id: String): Intent = Intent(c, MainActivity::class.java).putExtra(what, id)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    }
}
