package app.edgewise

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Base for every settings page: a title, then groups of rows. [draw] runs again whenever something changes. */
abstract class Screen : Activity() {
    protected lateinit var look: Look
    protected lateinit var body: LinearLayout
    protected lateinit var scroll: ScrollView
    private var group: LinearLayout? = null
    private var drawnAs = ""
    protected val store get() = edgewise.store

    /** While set, drawing a page only lists its settings here instead of showing them. Used by settings search. */
    protected var collecting: MutableList<Found>? = null
    /** [section] is the heading the setting is under, [value] what it is set to now. */
    protected class Found(val title: String, val detail: String, val page: String, val section: String = "", var value: String = "")
    /** The heading of the group being drawn, so settings search can say where a setting is. */
    protected var section = ""
    /** Every setting on screen with its heading, to find the right one when the same name is used twice. */
    private val placed = ArrayList<Triple<String, String, View>>()
    protected open val pageName = ""

    protected abstract val heading: String
    protected abstract fun draw()

    private fun themeKey() = "${store.mode}/${store.accent}"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        drawnAs = themeKey()
        look = Look(this)
        window.setDecorFitsSystemWindows(false)
        window.decorView.setBackgroundColor(look.surface)
        window.statusBarColor = 0
        window.navigationBarColor = 0
        scroll = ScrollView(this)
        scroll.clipToPadding = false
        body = LinearLayout(this)
        body.orientation = LinearLayout.VERTICAL
        scroll.addView(body)
        setContentView(frame())
        val lightIcons = 8 or 16 // dark status and navigation icons
        window.insetsController?.setSystemBarsAppearance(if (look.dark) 0 else lightIcons, lightIcons)
    }

    /** What goes around the scrolling part. Settings home adds its bars here. */
    protected open fun frame(): View {
        scroll.setOnApplyWindowInsetsListener { v, i ->
            val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
            v.setPadding(s.left + look.dp(16), s.top + look.dp(8), s.right + look.dp(16), s.bottom + look.dp(32))
            i
        }
        return scroll
    }

    override fun onResume() {
        super.onResume()
        if (drawnAs != themeKey()) { recreate(); return }
        redraw()
    }

    fun redraw() = redraw(scroll.scrollY)

    protected fun redraw(y: Int) {
        body.removeAllViews()
        group = null
        section = ""
        placed.clear()
        if (hasTitle) title()
        draw()
        closeGroup()
        scroll.post { scroll.scrollTo(0, y); pointOut() }
    }

    protected open val hasTitle = true

    private fun title() {
        val top = LinearLayout(this)
        top.setGravity(Gravity.CENTER_VERTICAL)
        val back = ImageView(this)
        back.setImageResource(R.drawable.ic_back)
        back.setColorFilter(look.text)
        back.scaleType = ImageView.ScaleType.CENTER
        back.contentDescription = "Back"
        back.background = look.tap(0, 24)
        back.setOnClickListener { finish() }
        top.addView(back, LinearLayout.LayoutParams(look.dp(48), look.dp(48)).apply { marginStart = -look.dp(12) })
        val t = look.label(this, heading, 26f, look.text, 2)
        t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        t.setPadding(look.dp(4), look.dp(20), 0, look.dp(16))
        top.addView(t)
        body.addView(top)
    }

    /** After arriving from settings search, scrolls the setting into view and marks it for a few seconds. */
    private fun pointOut() {
        val want = intent.getStringExtra("find") ?: return
        val under = intent.getStringExtra("section")
        val v = placed.firstOrNull { it.second == want && it.first == under }?.third ?: placed.firstOrNull { it.second == want }?.third ?: return
        intent.removeExtra("find")
        intent.removeExtra("section")
        val r = android.graphics.Rect()
        v.getDrawingRect(r)
        (v.parent as? View)?.let { body.offsetDescendantRectToMyCoords(v, r) }
        scroll.smoothScrollTo(0, (r.top - scroll.height / 3).coerceAtLeast(0))
        mark(v)
    }

    /** A coloured frame that stays a moment and then fades. */
    private fun mark(v: View) {
        val ring = GradientDrawable().apply { setColor(look.fade(look.accent, 22)); setStroke(look.dp(2), look.accent); setCornerRadius(look.dp(18).toFloat()) }
        v.foreground = ring
        val fade = android.animation.ValueAnimator.ofInt(255, 0)
        fade.startDelay = 2200
        fade.duration = 900
        fade.addUpdateListener { ring.alpha = it.animatedValue as Int; v.invalidate() }
        fade.addListener(object : android.animation.AnimatorListenerAdapter() { override fun onAnimationEnd(a: android.animation.Animator) { if (v.foreground === ring) v.foreground = null } })
        fade.start()
    }

    // ---- Groups and rows -----------------------------------------------------------------------

    protected fun closeGroup() {
        if (collecting != null) return
        val g = group ?: return
        group = null
        for (n in 0 until g.childCount) {
            val v = g.getChildAt(n)
            v.background = look.row(n == 0, n == g.childCount - 1, v.isClickable)
            v.clipToOutline = true
        }
        if (g.childCount == 0) body.removeView(g)
    }

    protected fun group(title: String? = null) {
        section = title ?: ""
        if (collecting != null) return
        closeGroup()
        if (title != null) {
            val t = look.label(this, title, 14f, look.accent, 2)
            t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            t.setPadding(look.dp(8), look.dp(22), look.dp(8), look.dp(8))
            body.addView(t)
        }
        val g = LinearLayout(this)
        g.orientation = LinearLayout.VERTICAL
        body.addView(g, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (title == null) topMargin = look.dp(14) })
        group = g
    }

    private fun into(v: View) {
        if (collecting != null) return
        val g = group ?: run { group(); group!! }
        g.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { if (g.childCount > 0) topMargin = look.dp(3) })
    }

    /** Adds a row that was put together by hand. */
    protected fun place(v: View) = into(v)

    /** Plain text between groups. */
    protected fun note(s: String) {
        if (collecting != null) return
        closeGroup()
        val t = look.label(this, s, 14f, look.muted, 12)
        t.setPadding(look.dp(8), look.dp(12), look.dp(8), look.dp(4))
        body.addView(t)
    }

    protected fun frame(icon: Int, title: String, sub: String?): LinearLayout {
        collecting?.add(Found(title, sub ?: "", pageName, section))
        val r = LinearLayout(this)
        r.tag = title
        if (collecting == null) placed += Triple(section, title, r)
        r.setGravity(Gravity.CENTER_VERTICAL)
        r.minimumHeight = look.dp(64)
        r.setPadding(look.dp(16), look.dp(11), look.dp(16), look.dp(11))
        if (icon != 0) {
            val v = ImageView(this)
            v.setImageResource(icon)
            v.setColorFilter(look.text)
            v.background = look.box(look.tint, 20)
            v.setPadding(look.dp(9), look.dp(9), look.dp(9), look.dp(9))
            r.addView(v, LinearLayout.LayoutParams(look.dp(40), look.dp(40)).apply { marginEnd = look.dp(14) })
        }
        val words = LinearLayout(this)
        words.orientation = LinearLayout.VERTICAL
        words.addView(look.label(this, title, 16.5f, look.text, 3))
        if (!sub.isNullOrEmpty()) words.addView(look.label(this, sub, 14f, look.muted, 6))
        r.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = look.dp(10) })
        return r
    }

    protected fun row(title: String, sub: String? = null, icon: Int = 0, value: String? = null, tap: (() -> Unit)? = null): LinearLayout {
        val r = frame(icon, title, sub)
        if (value != null) collecting?.lastOrNull()?.value = value
        if (value != null) r.addView(look.label(this, value, 15f, look.accent, 2).apply { maxWidth = look.dp(150); gravity = Gravity.END })
        if (tap != null) r.setOnClickListener { tap() }
        into(r)
        return r
    }

    protected fun item(i: Item, sub: String?, tap: () -> Unit): LinearLayout {
        val r = frame(0, i.title, sub)
        val v = ImageView(this)
        IconLoader.into(v, i)
        r.addView(v, 0, LinearLayout.LayoutParams(look.dp(40), look.dp(40)).apply { marginEnd = look.dp(14) })
        r.setOnClickListener { tap() }
        into(r)
        return r
    }

    protected fun toggle(title: String, sub: String?, on: Boolean, icon: Int = 0, change: (Boolean) -> Unit) = frame(icon, title, sub).also { collecting?.lastOrNull()?.value = if (on) "On" else "Off" }.let { addSwitch(it, title, on, change) }.also { into(it) }

    protected fun addSwitch(r: LinearLayout, title: String, on: Boolean, change: (Boolean) -> Unit): LinearLayout {
        val s = Switch(this)
        s.isChecked = on
        s.contentDescription = title
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        s.thumbTintList = ColorStateList(states, intArrayOf(look.accent, look.muted))
        s.trackTintList = ColorStateList(states, intArrayOf(look.fade(look.accent, 60), look.fade(look.muted, 50)))
        s.setOnCheckedChangeListener { _, v -> change(v) }
        r.addView(s)
        if (!r.hasOnClickListeners()) r.setOnClickListener { s.toggle() }
        return r
    }

    /** A setting with a few possible values. The current one shows on the row. */
    protected fun <T> choice(title: String, sub: String?, options: List<Pair<T, String>>, current: T, icon: Int = 0, change: (T) -> Unit) {
        row(title, sub, icon, options.firstOrNull { it.first == current }?.second ?: "") {
            look.pick(this, title, options.map { it.second to "" }, options.indexOfFirst { it.first == current }, null) { change(options[it].first); redraw() }
        }
    }

    @SuppressLint("SetTextI18n")
    protected fun slider(title: String, min: Int, max: Int, value: Int, unit: String, change: (Int) -> Unit) {
        collecting?.add(Found(title, "", pageName, section, "$value$unit"))
        val r = LinearLayout(this)
        r.tag = title
        if (collecting == null) placed += Triple(section, title, r)
        r.orientation = LinearLayout.VERTICAL
        r.setPadding(look.dp(16), look.dp(12), look.dp(6), look.dp(8))
        val head = LinearLayout(this)
        head.addView(look.label(this, title, 16.5f, look.text, 2), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val v = look.label(this, "$value$unit", 15f, look.accent, 1)
        v.setPadding(0, 0, look.dp(10), 0)
        head.addView(v)
        r.addView(head)
        val s = SeekBar(this)
        s.max = max - min
        s.progress = value.coerceIn(min, max) - min
        s.contentDescription = title
        s.progressTintList = ColorStateList.valueOf(look.accent)
        s.thumbTintList = ColorStateList.valueOf(look.accent)
        s.setPadding(look.dp(10), look.dp(12), look.dp(18), look.dp(10))
        s.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, p: Int, user: Boolean) { if (user) { v.text = "${p + min}$unit"; change(p + min) } }
            override fun onStartTrackingTouch(b: SeekBar) { scroll.requestDisallowInterceptTouchEvent(true) }
            override fun onStopTrackingTouch(b: SeekBar) = Unit
        })
        r.addView(s, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        into(r)
    }

    /** A search box that stays put while [fill] redraws what is under it. */
    protected fun filterField(hint: String, start: String, fill: (String) -> Unit) {
        if (collecting != null) return
        closeGroup()
        val e = EditText(this)
        e.hint = hint
        e.setText(start)
        e.setSingleLine()
        e.textSize = 16f
        e.setTextColor(look.text)
        e.setHintTextColor(look.muted)
        e.background = look.box(look.raised, 26)
        e.setPadding(look.dp(20), 0, look.dp(20), 0)
        val bar = android.widget.FrameLayout(this)
        e.setPadding(look.dp(20), 0, look.dp(52), 0)
        bar.addView(e, android.widget.FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        val x = ImageView(this)
        x.setImageResource(R.drawable.ic_close)
        x.setColorFilter(look.muted)
        x.scaleType = ImageView.ScaleType.CENTER
        x.contentDescription = "Clear search"
        x.background = look.tap(0, 24)
        x.visibility = if (start.isEmpty()) View.GONE else View.VISIBLE
        x.setOnClickListener {
            e.setText("")
            e.clearFocus()
            (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(e.windowToken, 0)
        }
        bar.addView(x, android.widget.FrameLayout.LayoutParams(look.dp(48), look.dp(48), Gravity.END or Gravity.CENTER_VERTICAL))
        body.addView(bar, LinearLayout.LayoutParams(MATCH_PARENT, look.dp(52)).apply { topMargin = look.dp(6) })
        val list = LinearLayout(this)
        list.orientation = LinearLayout.VERTICAL
        body.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val outer = body
        fun draw(q: String) { closeGroup(); list.removeAllViews(); body = list; fill(q); closeGroup(); body = outer }
        draw(start)
        e.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) { x.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE; draw(s.toString()) }
        })
    }

    /** A row led by a picture, such as the app a setting points to. */
    protected fun pictured(title: String, sub: String?, value: String?, picture: () -> android.graphics.drawable.Drawable?, tap: () -> Unit) {
        val r = row(title, sub, 0, value, tap)
        val v = ImageView(this)
        IconLoader.load(v, title) { picture() }
        r.addView(v, 0, LinearLayout.LayoutParams(look.dp(40), look.dp(40)).apply { marginEnd = look.dp(14) })
    }

    protected fun button(s: String, tap: () -> Unit) {
        if (collecting != null) { collecting?.add(Found(s, "", pageName, section)); return }
        closeGroup()
        val t = look.label(this, s, 16f, look.onAccent, 1)
        t.gravity = Gravity.CENTER
        t.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        t.background = look.tap(look.accent, 26)
        t.setOnClickListener { tap() }
        body.addView(t, LinearLayout.LayoutParams(MATCH_PARENT, look.dp(52)).apply { topMargin = look.dp(16) })
    }

    // ---- Shared helpers ------------------------------------------------------------------------

    protected fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    protected fun has(p: String) = checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
    protected fun me(): Uri = Uri.parse("package:$packageName")
    protected fun page(name: String, arg: String? = null) = startActivity(PageActivity.open(this, name, arg))

    protected fun go(vararg options: Intent) {
        for (i in options) try { startActivity(i); return } catch (e: Exception) { }
        say("This screen isn't available on your phone")
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        if (results.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) { edgewise.index.refresh(true); Reminders.scheduleAll(edgewise) }
        else if (perms.isNotEmpty() && !shouldShowRequestPermissionRationale(perms[0])) go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me()))
        redraw()
    }

    protected fun form(title: String, save: String, fields: List<EditText>, extra: Pair<String, () -> Unit>?, note: String?, onSave: () -> String?) {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(look.dp(22), look.dp(6), look.dp(22), 0)
        fields.forEach { box.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)) }
        if (note != null) box.addView(look.label(this, note, 14f, look.muted, 8).apply { setPadding(look.dp(4), look.dp(8), 0, 0) })
        val b = look.dialog(this).setTitle(title).setView(box).setNegativeButton("Cancel", null).setPositiveButton(save, null)
        if (extra != null) b.setNeutralButton(extra.first) { _, _ -> extra.second(); redraw() }
        val d = look.show(b)
        // Keep the dialog open, with what was typed, when something is wrong.
        d.getButton(-1).setOnClickListener { val problem = onSave(); if (problem != null) say(problem) else { d.dismiss(); redraw() } }
    }

    protected fun input(hint: String, text: String, type: Int = InputType.TYPE_TEXT_FLAG_CAP_SENTENCES): EditText {
        val e = EditText(android.view.ContextThemeWrapper(this, look.dialogTheme))
        e.hint = hint
        e.setText(text)
        e.inputType = InputType.TYPE_CLASS_TEXT or type
        e.backgroundTintList = ColorStateList.valueOf(look.accent)
        return e
    }

    protected fun editNote(old: Note?) {
        val t = input("Write a note", old?.text ?: "", InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        t.minLines = 3
        t.gravity = Gravity.TOP
        form(if (old == null) "New note" else "Note", "Save", listOf(t), if (old == null) null else "Delete" to { store.notes = store.notes.filter { it.id != old.id }; edgewise.index.refreshNotes() }, null) {
            val s = t.text.toString().trim()
            if (s.isEmpty()) "The note is empty" else {
                store.notes = if (old == null) listOf(Note(java.util.UUID.randomUUID().toString(), s)) + store.notes else store.notes.map { if (it.id == old.id) it.copy(text = s) else it }
                edgewise.index.refreshNotes()
                null
            }
        }
    }

    protected fun editReminder(r: Reminder) {
        val detail = Tools.moment(r.at, false) + if (r.repeat.isEmpty()) "" else ", " + Actions.repeatText(r.repeat)
        look.show(look.dialog(this).setTitle(r.text).setMessage(detail).setPositiveButton("Keep", null)
            .setNeutralButton("Delete") { _, _ -> Reminders.remove(edgewise, r.id); redraw() })
    }

    protected fun editLink(old: Link?, name: String, url: String) {
        val n = input("Name", name)
        val u = input("Address or app link", url, InputType.TYPE_TEXT_VARIATION_URI)
        val fetched = { if (n.text.isBlank()) Net.title(edgewise, u.text.toString().trim()) { if (n.text.isBlank() && !isDestroyed) n.setText(it) } }
        if (url.isNotEmpty()) fetched()
        u.setOnFocusChangeListener { _, focus -> if (!focus && u.text.isNotBlank()) fetched() }
        form(if (old == null) "Add a link or search" else "Edit", "Save", listOf(u, n), if (old == null) null else "Delete" to { store.links = store.links.filter { it.id != old.id }; edgewise.index.refreshLinks() },
            if (old?.url?.startsWith("intent:") == true || old?.url?.startsWith("do:") == true) null else "Put %s where the search words go to make it a search, such as https://www.bol.com/nl/nl/s/?searchtext=%s") {
            val a = u.text.toString().trim()
            if (a.isEmpty()) "Add an address first" else {
                val link = Link(old?.id ?: java.util.UUID.randomUUID().toString(), n.text.toString().trim().ifEmpty { Index.hostOf(a) }, a)
                store.links = if (old == null) store.links + link else store.links.map { if (it.id == old.id) link else it }
                IconLoader.clear()
                edgewise.index.refreshLinks()
                null
            }
        }
    }

    protected fun editAlias(key: String, name: String, old: String?) {
        val w = input("One word, such as \"yt\"", old ?: "", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        w.setSingleLine()
        form("Alias for $name", "Save", listOf(w), if (old == null) null else "Remove" to { store.aliases = store.aliases - old }, null) {
            val s = w.text.toString().trim().lowercase()
            val taken = store.aliases[s]
            when {
                s.isEmpty() || s.contains(' ') -> "Use one word, without spaces"
                taken != null && taken != key -> "\"$s\" already opens ${edgewise.index[taken]?.title ?: taken.removePrefix("engine:")}"
                else -> { store.aliases = store.aliases.filter { it.key != old } + (s to key); null }
            }
        }
    }
}
