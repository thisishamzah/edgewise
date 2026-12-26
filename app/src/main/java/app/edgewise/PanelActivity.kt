package app.edgewise

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** The panel that slides in from the edge: pins and suggestions at rest, results while typing. */
class PanelActivity : Activity(), Asker {
    private lateinit var look: Look
    private lateinit var panel: Sheet
    private lateinit var scroll: ScrollView
    private lateinit var content: LinearLayout
    private lateinit var engines: LinearLayout
    private lateinit var enginesBar: View
    private lateinit var field: EditText
    private lateinit var searchRow: View
    private var showAll = false
    private var top: Item? = null
    private var menuOpen = false
    private var left = false
    private var keyboard = false
    private var asking: ((Boolean) -> Unit)? = null
    private lateinit var root: FrameLayout
    private var full = false
    private var keys: Keys? = null
    private lateinit var tools: List<View>
    private lateinit var clear: View
    private lateinit var callNow: View
    private var pendingScroll = -1
    private var stickToBottom = true
    private var drawn: List<String> = emptyList()
    /** Chosen once per opening, so nothing moves under your finger. */
    private var now: List<String> = emptyList()
    private val space by lazy { Space(this, edgewise.store) }
    /** Set once "more pins" was tapped, until the panel closes. */
    private var allPins = false
    /** The phone's own keyboard was chosen, until the panel closes. */
    private var phoneKeys = false
    private var clip: List<Item> = emptyList()
    private var clipAt = 0L
    private var clipSeen = false
    private var clipAgain = false
    /** Pins can be dragged, or tapped and then tapped into place, until Done. */
    private var arranging = false
    private var picked: String? = null
    /** The clipboard list fills the panel instead of the usual sections. */
    private var showClips = false
    private var shots: List<Shot> = emptyList()
    /** Android is asking whether a screenshot may be deleted. */
    private var deleting = false
    private lateinit var pill: LinearLayout
    private var pillLook: android.graphics.drawable.Drawable? = null
    private lateinit var find: View
    /** The search icon was tapped while the field is set to stay hidden. */
    private var barOpen = false

    /** Redraw only if something visible changed, so a refresh never swallows a tap in progress. */
    private val onIndexChange: () -> Unit = { if (!menuOpen && visibleKeys() != drawn) render(keepScroll = true) }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (runDirect(intent)) return
        val st = edgewise.store
        full = st.layout == "full"
        look = Look(this, full) // the full-screen overlay is always dark, because it lies over other apps
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setDimAmount(if (full) 0f else st.dimPct / 100f)
        if (st.blur) {
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            window.attributes = window.attributes.apply { setBlurBehindRadius(look.dp(18)) }
        }
        window.setDecorFitsSystemWindows(false)
        build()
        edgewise.index.onChange = onIndexChange
        edgewise.index.refresh()
        enter()
    }

    override fun onNewIntent(i: Intent) {
        super.onNewIntent(i)
        setIntent(i)
        if (runDirect(i)) return
        if (!::field.isInitialized) { recreate(); return } // was only here to run a shortcut
        showAll = false
        field.setText("")
        enter()
    }

    /** Android only lets the app in front see what was copied. */
    override fun onWindowFocusChanged(has: Boolean) {
        super.onWindowFocusChanged(has)
        if (has && ::field.isInitialized) clipboard(false)
    }

    private fun clipboard(asked: Boolean) {
        val st = edgewise.store
        if (clipSeen && !asked || st.clipMode == "off" && !showClips) return
        clipSeen = true
        try {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
            val d = cm.primaryClipDescription
            if (d == null) { // empty, or the phone hasn't noticed yet that this panel is in front
                if (!clipAgain) { clipAgain = true; clipSeen = false; field.postDelayed({ if (!isFinishing) clipboard(false) }, 150) }
                return
            }
            clipAt = d.timestamp
            // Never what a password manager marked as sensitive, nor what Edgewise copied itself.
            val usable = d.label?.toString() != Index.OWN_CLIP && d.hasMimeType("text/*") && d.extras?.getBoolean("android.content.extra.IS_SENSITIVE") != true
            // The list keeps each copy once; suggestions are only for something recent.
            val log = usable && st.keepClips && clipAt != st.clipLogged && (st.clipMode == "auto" || asked || showClips)
            val offer = usable && st.clipMode != "off" && System.currentTimeMillis() - clipAt in 0..600_000 && clipAt != st.clipDone
            if (!offer && !log) return
            var text: String? = null
            var read = false
            fun read(): String? { if (!read) { read = true; text = cm.primaryClip?.let { if (it.itemCount > 0) it.getItemAt(0).text?.toString() else null } }; return text }
            if (offer) {
                val before = lastClip
                clip = if (before != null && before.first == clipAt) before.second
                else if (st.clipMode == "tap" && !asked) edgewise.index.clipQuestion()
                else {
                    val t = read()
                    if (t.isNullOrBlank()) emptyList() else {
                        val address = try { if (d.classificationStatus == 3) d.getConfidenceScore("address") else 0f } catch (e: RuntimeException) { 0f }
                        copiedText = t
                        edgewise.index.copied(t, address).also { lastClip = clipAt to it }
                    }
                }
            }
            if (log) {
                val t = read()
                if (!t.isNullOrBlank()) st.addClip(t.take(5000), clipAt)
                st.clipLogged = clipAt
            }
            if (showClips && log || clip.isNotEmpty() && field.text.isBlank() && !showAll && !showClips && !menuOpen) render(keepScroll = true)
        } catch (e: RuntimeException) {
            android.util.Log.w("Edgewise", "Clipboard not readable", e)
        }
    }

    /** Used or dismissed: don't offer it again. */
    private fun clipDone() { edgewise.store.clipDone = clipAt; clip = emptyList(); lastClip = null; copiedText = null }

    override fun onStop() {
        super.onStop()
        if (asking == null && !deleting) finish() // a permission question may cover the panel
    }

    @Deprecated("Still the way to hear back from Android's delete question")
    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (code != DELETE) return
        deleting = false
        if (result == RESULT_OK) Toast.makeText(this, "Screenshot deleted", Toast.LENGTH_SHORT).show()
        shots = Clipboard.shots(this, edgewise.store)
        render(keepScroll = true)
    }

    override fun ask(permissions: Array<String>, then: (Boolean) -> Unit) {
        asking = then
        requestPermissions(permissions, 1)
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, results: IntArray) {
        super.onRequestPermissionsResult(code, perms, results)
        val then = asking ?: return
        asking = null
        val ok = results.isNotEmpty() && results.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
        if (ok) edgewise.index.refresh(true)
        then(ok)
    }

    override fun onDestroy() {
        if (edgewise.index.onChange === onIndexChange) edgewise.index.onChange = null
        super.onDestroy()
    }

    override fun finish() {
        super.finish()
        overridePendingTransition(0, android.R.anim.fade_out)
    }

    /** Long-press shortcuts on our own icon arrive here with the key of a pinned item. */
    private fun runDirect(i: Intent): Boolean {
        val key = i.getStringExtra("run") ?: return false
        edgewise.store.links.firstOrNull { "link:${it.id}" == key && it.url.startsWith("do:") }?.let { l ->
            i.putExtra("text", l.url.drop(3)).putExtra("go", true).putExtra("type", true) // needs the overlay itself
            return false
        }
        // After a cold start the index is still loading, so give it a moment.
        val started = android.os.SystemClock.uptimeMillis()
        val h = android.os.Handler(mainLooper)
        fun attempt() {
            val item = edgewise.index[key]
            when {
                item != null -> { edgewise.run(item, this); finish() }
                android.os.SystemClock.uptimeMillis() - started < 3000 -> h.postDelayed({ attempt() }, 80)
                else -> { Toast.makeText(this, "That shortcut no longer exists", Toast.LENGTH_SHORT).show(); finish() }
            }
        }
        attempt()
        return true
    }

    private fun enter() {
        left = when (edgewise.store.side) { "left" -> true; "right" -> false; else -> intent.getBooleanExtra("left", false) }
        now = emptyList()
        allPins = false
        phoneKeys = false
        arranging = intent.getBooleanExtra("arrange", false)
        allPins = arranging
        picked = null
        barOpen = false
        showClips = intent.getBooleanExtra("clips", false)
        shots = if (showClips) Clipboard.shots(this, edgewise.store) else emptyList()
        clip = emptyList()
        clipSeen = false
        clipAgain = false
        dock()
        reach()
        render()
        if (hasWindowFocus()) clipboard(false)
        val centre = full || edgewise.store.side == "center"
        panel.translationX = if (centre) 0f else look.dp(if (left) -100 else 100).toFloat()
        panel.translationY = if (centre) look.dp(60).toFloat() else 0f
        panel.alpha = 0f
        panel.animate().translationX(0f).translationY(0f).alpha(1f).setDuration(if (full) 110 else 170).setInterpolator(android.view.animation.PathInterpolator(.05f, .7f, .1f, 1f)).start()

        val text = intent.getStringExtra("text")
        if (!text.isNullOrBlank()) { field.setText(text); field.setSelection(field.text.length) }
        val atOnce = edgewise.store.keysWhen != "tap" || intent.getBooleanExtra("type", false)
        if (keys != null) { keys!!.visibility = if (atOnce) View.VISIBLE else View.GONE; field.setShowSoftInputOnFocus(false); field.requestFocus() }
        else if (full && atOnce || intent.getBooleanExtra("type", false)) focusField()
        else root.requestFocus()
        if (intent.getBooleanExtra("go", false)) { intent.removeExtra("go"); field.post { go() } }
    }

    private fun type(k: String) {
        val t = field.text
        val a = minOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        val b = maxOf(field.selectionStart, field.selectionEnd).coerceAtLeast(0)
        when (k) {
            Keys.BACK -> if (a != b) t.delete(a, b) else if (a > 0) t.delete(t.toString().offsetByCodePoints(a, -1), a)
            Keys.GO -> go()
            Keys.SYSTEM -> { phoneKeys = true; keys?.visibility = View.GONE; field.setShowSoftInputOnFocus(true); focusField() }
            else -> t.replace(a, b, k)
        }
    }

    /** Puts the panel on its side and height. It drops to the edge while the keyboard is open. */
    private fun dock() {
        if (full) return
        val st = edgewise.store
        val lp = panel.layoutParams as FrameLayout.LayoutParams
        val across = if (st.side == "center") Gravity.CENTER_HORIZONTAL else if (left) Gravity.LEFT else Gravity.RIGHT
        lp.gravity = across or if (st.fieldTop) Gravity.TOP else Gravity.BOTTOM
        val free = root.height - root.paddingTop - root.paddingBottom
        val lift = if (keyboard) 0 else free * st.liftPct / 100
        val m = look.dp(8)
        lp.setMargins(m, if (st.fieldTop) m + lift else m, m, if (st.fieldTop) m else m + lift)
        panel.limit = if (free > 0) ((free - lift) * (if (keyboard) 100 else st.maxPct) / 100 - 2 * m).coerceAtLeast(look.dp(220)) else Int.MAX_VALUE
        panel.requestLayout()
    }

    private fun focusField() {
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        field.requestFocus()
        field.postDelayed({
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(field, InputMethodManager.SHOW_IMPLICIT)
        }, 60)
    }

    // ---- Layout --------------------------------------------------------------------------------

    /** A column that grows with its content up to a limit. */
    private class Sheet(c: Context) : LinearLayout(c) {
        var limit = Int.MAX_VALUE
        var fill = false
        override fun onMeasure(w: Int, h: Int) =
            super.onMeasure(w, View.MeasureSpec.makeMeasureSpec(minOf(View.MeasureSpec.getSize(h), limit), if (fill) View.MeasureSpec.EXACTLY else View.MeasureSpec.AT_MOST))
    }

    private fun build() {
        val st = edgewise.store
        root = FrameLayout(this)
        root.isFocusableInTouchMode = true
        root.setOnClickListener { finish() }
        root.setOnApplyWindowInsetsListener { v, i ->
            val bars = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = i.getInsets(WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
            val open = ime.bottom > bars.bottom
            if (open != keyboard) keyboard = open
            v.post { dock() }
            i
        }

        panel = Sheet(this)
        panel.orientation = LinearLayout.VERTICAL
        if (full) {
            root.setBackgroundColor(look.fade(0xFF121214.toInt(), st.fullPct))
            panel.fill = true
        } else {
            panel.background = look.box(look.fade(look.surface, st.opaquePct), st.radius)
            panel.elevation = if (st.opaquePct == 100) look.dp(8).toFloat() else 0f
            panel.clipToOutline = true
            panel.isClickable = true
        }

        scroll = ScrollView(this)
        scroll.isVerticalScrollBarEnabled = false
        content = LinearLayout(this)
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(look.dp(8), look.dp(2), look.dp(8), look.dp(6))
        scroll.addView(content, ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        if (full) { // results rest on the search field; touching the empty part above them closes the overlay
            scroll.isFillViewport = true
            content.setGravity(if (st.fieldTop) Gravity.TOP else Gravity.BOTTOM)
            content.setOnClickListener { finish() }
        }
        // Scroll only once sizes are known; also follow the bottom when the keyboard shrinks the panel.
        scroll.addOnLayoutChangeListener { _, _, t, _, b, _, ot, _, ob ->
            val target = if (pendingScroll >= 0) pendingScroll else if (stickToBottom && b - t != ob - ot) Int.MAX_VALUE else -1
            pendingScroll = -1
            if (target >= 0) scroll.scrollTo(0, minOf(target, (content.height - (b - t)).coerceAtLeast(0)))
        }

        engines = LinearLayout(this)
        engines.setPadding(look.dp(12), look.dp(4), look.dp(12), look.dp(6))
        val bar = HorizontalScrollView(this)
        bar.isHorizontalScrollBarEnabled = false
        bar.addView(engines)
        enginesBar = bar

        val row = LinearLayout(this)
        row.setGravity(Gravity.CENTER_VERTICAL)
        row.setPadding(look.dp(12), look.dp(if (st.fieldTop) 10 else 4), look.dp(8), look.dp(if (st.fieldTop) 4 else 10))
        searchRow = row
        val h = look.dp(when (st.fieldSize) { "large" -> 54; "medium" -> 48; else -> 42 })
        // The field and, unless asked otherwise, its buttons share one rounded bar.
        pill = LinearLayout(this)
        pill.setGravity(Gravity.CENTER_VERTICAL or Gravity.END)
        pillLook = look.box(if (full) look.fade(look.text, 12) else look.raised, 27)
        pill.background = pillLook
        field = EditText(this)
        field.hint = "Search or type an action"
        field.setTextColor(look.text)
        field.setHintTextColor(look.muted)
        field.textSize = if (st.fieldSize == "small") 15f else 16f
        field.background = null
        field.setPadding(look.dp(18), 0, look.dp(6), 0)
        field.setSingleLine()
        field.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        field.imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        field.setOnEditorActionListener { _, _, _ -> go(); true }
        field.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, c: Int, d: Int) = Unit
            override fun afterTextChanged(s: Editable?) = render()
        })
        field.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_UP && !phoneKeys) keys?.visibility = View.VISIBLE; false }
        pill.addView(field, LinearLayout.LayoutParams(0, h, 1f))
        val inside = st.iconsInside
        fun size(v: View) { v.layoutParams = if (inside) LinearLayout.LayoutParams(look.dp(38), h) else LinearLayout.LayoutParams(look.dp(42), look.dp(46)) }
        clear = button(R.drawable.ic_close, "Clear") { field.setText("") }.also { it.layoutParams = LinearLayout.LayoutParams(look.dp(38), h) }
        callNow = button(R.drawable.ic_call, "Call this number") { dialItem()?.let { launch(it) } }.also { it.layoutParams = LinearLayout.LayoutParams(look.dp(38), h) }
        tools = listOfNotNull(if (!st.lens) null else button(Lens.icon(st.lensTap), Lens.label(st.lensTap)) { Lens.run(this, look, st.lensTap) { finish() } }.also {
            it.setOnLongClickListener { Lens.run(this, look, st.lensHold) { finish() }; true }
        }, if (!st.clipButton) null else button(R.drawable.ic_clipboard, "Clipboard") { clips(!showClips) },
            if (!st.appsButton) null else button(R.drawable.ic_grid, "All apps") { showAll = !showAll; showClips = false; if (field.text.isNotEmpty()) field.setText("") else render() },
            if (!st.gearButton) null else button(R.drawable.ic_gear, "Settings") { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() })
        tools.forEach { size(it) }
        find = button(R.drawable.ic_search, "Show the search field") { barOpen = true; render(keepScroll = true); if (!phoneKeys) keys?.visibility = View.VISIBLE; focusField() }
        find.layoutParams = LinearLayout.LayoutParams(look.dp(42), look.dp(46))
        pill.addView(callNow)
        pill.addView(clear)
        if (inside) { tools.forEach { pill.addView(it) }; pill.setPadding(0, 0, look.dp(4), 0) }
        row.addView(find)
        row.addView(pill, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        if (!inside) tools.forEach { row.addView(it) }

        val wide = { LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT) }
        val middle = LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f)
        if (st.fieldTop) { panel.addView(row, wide()); panel.addView(bar, wide()); panel.addView(scroll, middle); if (!full) panel.addView(grip(), wide()) }
        else { if (!full) panel.addView(grip(), wide()); panel.addView(scroll, middle); panel.addView(bar, wide()); panel.addView(row, wide()) }

        if (full && st.ownKeys) try {
            keys = Keys(this, look) { type(it) }.also { panel.addView(it, wide()) }
        } catch (e: Exception) { // the phone's own keyboard still works
            android.util.Log.e("Edgewise", "Built-in keyboard failed", e)
        }

        val screen = minOf(resources.displayMetrics.widthPixels, look.dp(480))
        if (full) root.addView(panel, FrameLayout.LayoutParams(minOf(resources.displayMetrics.widthPixels, look.dp(640)), MATCH_PARENT, Gravity.CENTER_HORIZONTAL))
        else root.addView(panel, FrameLayout.LayoutParams((screen - look.dp(16)) * st.widthPct / 100, WRAP_CONTENT, Gravity.BOTTOM or Gravity.RIGHT))
        setContentView(root)
        window.insetsController?.setSystemBarsAppearance(0, 8 or 16) // white status icons, because the screen behind is dimmed
    }

    /** Drag this to move the panel. Where you let go is remembered. */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun grip(): View {
        val st = edgewise.store
        val area = FrameLayout(this)
        area.contentDescription = "Drag to move the panel"
        val pill = View(this)
        pill.background = look.box(look.fade(look.muted, 55), 3)
        area.addView(pill, FrameLayout.LayoutParams(look.dp(36), look.dp(4), Gravity.CENTER))
        area.minimumHeight = look.dp(24)
        var x = 0f
        var y = 0f
        area.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x = e.rawX; y = e.rawY; v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
                MotionEvent.ACTION_MOVE -> { panel.translationX = e.rawX - x; panel.translationY = e.rawY - y }
                MotionEvent.ACTION_UP -> {
                    val dx = e.rawX - x
                    val dy = e.rawY - y
                    if (kotlin.math.hypot(dx, dy) > look.dp(12)) moved(st, dx, dy)
                    panel.animate().translationX(0f).translationY(0f).setDuration(200).start()
                }
                MotionEvent.ACTION_CANCEL -> panel.animate().translationX(0f).translationY(0f).setDuration(200).start()
            }
            true
        }
        return area
    }

    private fun moved(st: Store, dx: Float, dy: Float) {
        val before = panel.left to (if (st.fieldTop) panel.top else panel.bottom)
        val mid = (panel.left + panel.right) / 2f + dx
        val third = root.width / 3f
        // A full-width panel has nowhere to go sideways, so only a clear sideways drag changes its side.
        if (kotlin.math.abs(dx) > look.dp(48)) {
            st.side = if (mid < third * 1.25f) "left" else if (mid > third * 1.75f) "right" else "center"
            left = st.side == "left"
        }
        if (!keyboard) {
            val free = (root.height - root.paddingTop - root.paddingBottom).coerceAtLeast(1)
            val m = look.dp(8)
            val lift = if (st.fieldTop) panel.top + dy - root.paddingTop - m else root.height - root.paddingBottom - m - (panel.bottom + dy)
            st.liftPct = (lift * 100 / free).toInt().coerceIn(0, 60)
        }
        dock()
        root.post { // carry on from where the finger let go instead of jumping
            panel.translationX = before.first + dx - panel.left
            panel.translationY = before.second + dy - (if (st.fieldTop) panel.top else panel.bottom)
            panel.animate().translationX(0f).translationY(0f).setDuration(200).start()
        }
    }

    private fun button(icon: Int, label: String, tap: () -> Unit): View {
        val v = ImageView(this)
        v.setImageResource(icon)
        v.setColorFilter(look.muted)
        v.scaleType = ImageView.ScaleType.CENTER
        v.contentDescription = label
        v.background = look.tap(0, 24)
        v.setOnClickListener { tap() }
        v.layoutParams = LinearLayout.LayoutParams(look.dp(46), look.dp(48))
        return v
    }

    private fun render(keepScroll: Boolean = false) {
        val q = field.text.toString()
        val y = scroll.scrollY
        content.removeAllViews()
        engines.removeAllViews()
        top = null
        drawn = visibleKeys()
        val typing = q.isNotBlank()
        val recent = if (typing || showAll || showClips) emptyList() else edgewise.store.recent
        for (r in recent) chip(r, null) { field.setText(r); field.setSelection(field.text.length) }.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            edgewise.store.recent = edgewise.store.recent.filter { x -> x != r }
            Toast.makeText(this, "Removed \"$r\"", Toast.LENGTH_SHORT).show()
            render(keepScroll = true)
            true
        }
        if (recent.isNotEmpty()) chip("Hide these", null) {
            menuOpen = true
            look.pick(this, "Recent searches", listOf("Clear the list" to "New searches are still kept", "Turn off recent searches" to "Turn it on again in Settings, What search shows"), -1, null) { n ->
                if (n == 1) edgewise.store.keepRecent = false
                edgewise.store.recent = emptyList()
            }.setOnDismissListener { menuOpen = false; if (!isFinishing) render(keepScroll = true) }
        }
        if (showClips && (edgewise.store.clips.any { !it.pin } || shots.any { !it.pinned })) chip("Clear all", null) { clearClips() }
        if (showClips) chip("Back", null) { clips(false) }
        enginesBar.visibility = if (typing && !showClips || recent.isNotEmpty() || showClips) View.VISIBLE else View.GONE
        enginesBar.scrollTo(0, 0)
        val calling = typing && !showClips && dialItem() != null
        callNow.visibility = if (calling) View.VISIBLE else View.GONE
        keys?.call(calling && edgewise.index.search(q).firstOrNull()?.key == "dial")
        clear.visibility = if (q.isEmpty()) View.GONE else View.VISIBLE
        tools.forEach { it.visibility = if (q.isEmpty()) View.VISIBLE else View.GONE }
        // Hidden until typing: the field keeps its focus but takes no room, and the search icon stands in.
        val hide = edgewise.store.fieldShow == "typing" && q.isEmpty() && !barOpen
        find.visibility = if (hide) View.VISIBLE else View.GONE
        field.alpha = if (hide) 0f else 1f
        field.layoutParams = (field.layoutParams as LinearLayout.LayoutParams).apply { width = if (hide) 1 else 0; weight = if (hide) 0f else 1f }
        pill.background = if (hide) null else pillLook
        if (showClips) clipList(q) else if (typing) results(q) else if (showAll) allApps() else home()
        val bottom = !edgewise.store.fieldTop && (typing || !showAll)
        stickToBottom = bottom && !keepScroll
        pendingScroll = if (keepScroll) y else if (bottom) Int.MAX_VALUE else 0
        content.requestLayout()
    }

    private fun dialItem() = edgewise.index.search(field.text.toString()).firstOrNull { it.key == "dial" }

    /** The best match always sits next to the search field. */
    private fun results(q: String) {
        val found = edgewise.index.search(q)
        top = found.firstOrNull()
        for (i in if (edgewise.store.fieldTop) found else found.asReversed()) content.addView(resultRow(i, i === top, q))
        if (found.isEmpty()) content.addView(note("No match on this phone. Search for it in:"))
        for (e in edgewise.index.engines(q)) chip(e.title, e) { launch(e) }.setOnLongClickListener { askTrigger(e); true }
    }

    private fun chip(title: String, item: Item?, tap: () -> Unit): View {
        val chip = LinearLayout(this)
        chip.setGravity(Gravity.CENTER_VERTICAL)
        chip.background = look.tap(if (full) look.fade(look.text, 12) else look.raised, 18)
        chip.setPadding(look.dp(if (item != null) 8 else 14), 0, look.dp(14), 0)
        val t = label(title, 14f, look.text)
        if (item != null) {
            val icon = ImageView(this)
            IconLoader.into(icon, item)
            chip.addView(icon, LinearLayout.LayoutParams(look.dp(22), look.dp(22)))
            t.setPadding(look.dp(8), 0, 0, 0)
        }
        t.maxWidth = look.dp(180)
        chip.addView(t)
        chip.setOnClickListener { tap() }
        val lp = LinearLayout.LayoutParams(WRAP_CONTENT, look.dp(40))
        lp.marginEnd = look.dp(6)
        engines.addView(chip, lp)
        return chip
    }

    /** An alias jumps straight to this item, or searches with this engine: "yt cats". */
    private fun askTrigger(i: Item) {
        val store = edgewise.store
        val isEngine = i.key.startsWith("engine:")
        val now = store.aliases.entries.firstOrNull { it.value == i.key }?.key
        val input = EditText(this)
        input.setSingleLine()
        input.setText(now ?: if (isEngine) edgewise.index.builtInWord(i) ?: "" else "")
        input.setSelection(input.text.length)
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        val box = FrameLayout(this)
        box.setPadding(look.dp(22), look.dp(4), look.dp(22), 0)
        box.addView(input)
        val d = look.dialog(this).setTitle("Alias for ${i.title}")
            .setMessage(if (isEngine) "Type this word, a space, then your search." else "Type just this word to put it first.")
            .setView(box).setNegativeButton("Cancel", null)
            .setPositiveButton("Save") { _, _ ->
                val w = input.text.toString().trim().lowercase()
                if (w.isEmpty() || w.contains(' ')) Toast.makeText(this, "Not saved: use one word", Toast.LENGTH_LONG).show()
                else store.aliases = store.aliases.filter { it.value != i.key || it.key != now } + (w to i.key)
            }
        if (now != null) d.setNeutralButton("Remove") { _, _ -> store.aliases = store.aliases - now }
        d.setOnDismissListener { menuOpen = false; if (!isFinishing) render(keepScroll = true) }
        menuOpen = true
        look.show(d)
    }

    /** Pins above a line, what you opened lately below it, both on the side you swiped from. */
    private fun home() {
        val st = edgewise.store
        val pins = pinned()
        val suggested = suggested()
        val lower = below(pins)
        val blocks = ArrayList<() -> Unit>()
        val notices = ArrayList<() -> Unit>()
        fun rows(title: String, list: List<Item>) { if (list.isNotEmpty()) notices += { section(title); list.forEach { content.addView(removable(resultRow(it, false), it)) } } }
        rows("Missed calls", if (st.showMissed) edgewise.index.missed() else emptyList())
        rows("Coming up", edgewise.index.upcoming())
        if (clip.isNotEmpty()) blocks += { copied() }
        val parts = ArrayList<() -> Unit>()
        fun name(s: String) { if (st.headings) section(s) }
        val tools = if (st.showTools) tools() else emptyList()
        if (tools.isNotEmpty()) parts += { name("Tools"); val c = cols("tool"); compact(Search.pinRows(tools.take(count("tool")), c, !left), c) }
        if (suggested.isNotEmpty()) parts += { name("Usual for now"); val c = cols("usual"); compact(Search.pinRows(suggested, c, !left), c) }
        if (st.showPins) parts += {
            name("Pinned")
            if (pins.isEmpty()) content.addView(note("Press and hold any app, shortcut or person to pin it here."))
            else if (arranging) { arrangeHead(); val c = cols("pin"); arranged(Search.pinRows(pins, c, !left), c) }
            else {
                val c = cols("pin")
                val shown = if (allPins) pins else pins.take(count("pin"))
                if (shown.size < pins.size) content.addView(note("${pins.size - shown.size} more pinned. Tap to show.").also { it.setOnClickListener { allPins = true; render(keepScroll = true) } })
                compact(Search.pinRows(shown, c, !left), c)
            }
        }
        if (lower.isNotEmpty()) parts += { name(if (st.below == "often") "Often used" else "Recently opened"); val c = cols("recent"); compact(Search.recentRows(lower, c, !left, fromBottom = false), c) }
        parts.forEachIndexed { n, f -> if (n > 0) blocks += { line() }; blocks += f }
        if (st.below == "recent" && !edgewise.index.usageAllowed() && (hinting || st.usageHints < 6)) blocks += {
            if (!hinting) { hinting = true; st.usageHints = st.usageHints + 1 }
            val t = note("Only what you open here is listed. Tap to include apps opened anywhere.")
            t.setOnClickListener { startActivity(PageActivity.open(this, "perms").putExtra("find", "Usage access")); finish() }
            content.addView(t)
        }
        // With the field on top everything is mirrored, so the same things stay next to it.
        if (st.alertsTop) {
            // Calls and events read from the top of the screen down; the apps stay by the field.
            notices.forEach { it() }
            if (full && !st.fieldTop && notices.isNotEmpty() && blocks.isNotEmpty()) content.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
            (if (st.fieldTop) blocks.asReversed() else blocks).forEach { it() }
        } else (notices + blocks).let { if (st.fieldTop) it.asReversed() else it }.forEach { it() }
        if (blocks.isEmpty() && notices.isEmpty()) content.addView(note("Every section is switched off. Turn some on in Settings, Panel, Content."))
    }

    private var hinting = false

    // ---- Rearranging pins ----------------------------------------------------------------------

    private fun arrangeHead() {
        val head = LinearLayout(this)
        head.setGravity(Gravity.CENTER_VERTICAL)
        val t = label(if (picked == null) "Drag a pin, or tap it and then its new place" else "Now tap where it should go", 13f, look.muted)
        t.setPadding(look.dp(12), look.dp(4), look.dp(8), look.dp(4))
        head.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        val done = label("Done", 15f, look.accent)
        done.setPadding(look.dp(16), look.dp(10), look.dp(16), look.dp(10))
        done.background = look.tap(0, 18)
        done.contentDescription = "Done rearranging"
        done.setOnClickListener { arranging = false; picked = null; render(keepScroll = true) }
        head.addView(done)
        content.addView(head, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).handed())
    }

    /** The pins as usual, but each one moves instead of opening. */
    private fun arranged(rows: List<List<Item?>>, cols: Int) {
        val w = pitch(cols)
        val keys = rows.map { r -> r.map { it?.key } }
        content.clipChildren = false
        for ((r, places) in rows.withIndex()) {
            val row = LinearLayout(this)
            row.isBaselineAligned = false
            row.clipChildren = false
            for ((c, i) in places.withIndex()) {
                val v = if (i == null) View(this) else cell(i, edgewise.store.labels).also { mover(it, i, r, c, w, keys) }
                row.addView(v, LinearLayout.LayoutParams(w, if (i == null) 1 else WRAP_CONTENT))
            }
            content.addView(row, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = side() }.handed())
        }
    }

    @android.annotation.SuppressLint("ClickableViewAccessibility")
    private fun mover(v: View, i: Item, r: Int, c: Int, w: Int, keys: List<List<String?>>) {
        v.background = look.box(if (picked == i.key) look.fade(look.accent, 35) else look.fade(look.text, 8), 18)
        v.contentDescription = "Move ${i.title}"
        v.setOnLongClickListener(null)
        v.isLongClickable = false
        v.setOnClickListener { place(i.key) }
        var x0 = 0f
        var y0 = 0f
        var dragging = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; dragging = false; false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    val dy = e.rawY - y0
                    if (!dragging && kotlin.math.hypot(dx, dy) > look.dp(10)) {
                        dragging = true
                        v.parent?.requestDisallowInterceptTouchEvent(true) // the list must not scroll instead
                        v.isPressed = false
                        v.elevation = look.dp(8).toFloat()
                        v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(100).start()
                    }
                    if (dragging) { v.translationX = dx; v.translationY = dy }
                    dragging
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!dragging) false
                    else {
                        dragging = false
                        val to = if (e.actionMasked == MotionEvent.ACTION_UP) Search.dropOn(keys, r, c, e.rawX - x0, e.rawY - y0, w, v.height.takeIf { it > 0 } ?: w) else null
                        if (to != null && to != i.key) movePin(i.key, to)
                        else v.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f).setDuration(150).withEndAction { v.elevation = 0f }.start()
                        true
                    }
                }
                else -> dragging
            }
        }
    }

    private fun place(key: String) {
        val p = picked
        picked = if (p == null) key else null
        if (p != null && p != key) movePin(p, key) else render(keepScroll = true)
    }

    private fun movePin(key: String, to: String) {
        val st = edgewise.store
        st.pins = Search.movePin(st.pins, key, to)
        edgewise.publishPins()
        picked = null
        render(keepScroll = true)
    }

    // ---- Clipboard -----------------------------------------------------------------------------

    private fun clips(on: Boolean) {
        showClips = on
        showAll = false
        arranging = false
        if (on) {
            shots = Clipboard.shots(this, edgewise.store)
            clipSeen = false
            clipboard(false) // what is on the clipboard now goes in first
        }
        if (field.text.isNotEmpty()) field.setText("") else render()
    }

    /** Pinned items first, then everything newest first; typing narrows the text down. */
    private fun clipList(q: String) {
        val st = edgewise.store
        val now = System.currentTimeMillis()
        val needle = Search.norm(q)
        val texts = st.clips.filter { q.isBlank() || Search.norm(it.text).contains(needle) }
        val pics = if (q.isBlank()) shots else emptyList()
        val head = LinearLayout(this)
        head.setGravity(Gravity.CENTER_VERTICAL)
        val t = label("Clipboard", 13f, look.muted)
        t.setPadding(look.dp(12), look.dp(6), look.dp(12), look.dp(4))
        head.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        head.addView(button(R.drawable.ic_close, "Close the clipboard") { clips(false) })
        content.addView(head)
        val rows = ArrayList<Pair<Long, View>>()
        for (c in texts) rows += (if (c.pin) Long.MAX_VALUE else c.at) to textRow(c, now)
        for (p in pics) rows += (if (p.pinned) Long.MAX_VALUE - 1 else p.at) to shotRow(p, now)
        val sorted = rows.sortedByDescending { it.first }.map { it.second }
        (if (st.fieldTop) sorted else sorted.asReversed()).forEach { content.addView(it) }
        if (rows.isEmpty()) content.addView(note(when {
            q.isNotBlank() -> "Nothing copied matches \"$q\"."
            !st.keepClips -> "Keeping copied text is off. Turn it on in Settings, Panel, Content."
            else -> "Nothing here yet. Text you copy is added the next time you open the panel."
        }))
        if (q.isBlank() && st.clipShots && !android.os.Environment.isExternalStorageManager()) {
            val n = note("Tap to allow all files access and see your screenshots here.")
            n.setOnClickListener { startActivity(PageActivity.open(this, "perms").putExtra("find", "All files access")); finish() }
            content.addView(n)
        }
    }

    private fun textRow(c: Clip, now: Long): View {
        val shown = c.text.trim().replace(Regex("\\s+"), " ").let { if (it.length > 160) it.take(160) + "…" else it }
        val i = Item("cb:t:${c.text.hashCode()}:${c.pin}", shown, (if (c.pin) "Pinned · " else "") + Clipboard.ago(c.at, now), Kind.ANSWER,
            icon = { edgewise.index.glyph(if (c.pin) R.drawable.ic_pin else R.drawable.ic_clipboard) }, launch = {})
        val v = resultRow(i, false)
        (((v as LinearLayout).getChildAt(1) as? LinearLayout)?.getChildAt(0) as? TextView)?.maxLines = 2
        v.contentDescription = "${c.text.take(200)}, ${i.subtitle}. Tap to copy."
        removable(v, i, "Delete") { val st = edgewise.store; st.clips = st.clips.filter { it.text != c.text } }
        v.setOnClickListener { copyClip(c) }
        v.setOnLongClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); textMenu(it, c); true }
        return v
    }

    private fun shotRow(p: Shot, now: Long): View {
        val i = Item("cb:s:${p.id}", "Screenshot", (if (p.pinned) "Pinned · " else "") + Clipboard.ago(p.at, now), Kind.ANSWER,
            icon = { Clipboard.thumb(this, p.uri, look.dp(44)) }, launch = {})
        val v = resultRow(i, false)
        v.contentDescription = "Screenshot, ${i.subtitle}. Tap to copy."
        removable(v, i, "Remove from the clipboard") { edgewise.store.shotsGone = edgewise.store.shotsGone + p.id; edgewise.store.shotsPinned = edgewise.store.shotsPinned - p.id; shots = shots.filter { it.id != p.id } }
        v.setOnClickListener { copyShot(p) }
        v.setOnLongClickListener { it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS); shotMenu(it, p); true }
        return v
    }

    private fun copyClip(c: Clip) {
        Clipboard.copyText(this, c.text)
        edgewise.store.addClip(c.text, System.currentTimeMillis())
        Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun copyShot(p: Shot) {
        Clipboard.copyPicture(this, p.uri)
        Toast.makeText(this, "Screenshot copied", Toast.LENGTH_SHORT).show()
        finish()
    }

    private fun popup(anchor: View, fill: ((String, () -> Unit) -> Unit) -> Unit) {
        val m = PopupMenu(android.view.ContextThemeWrapper(this, if (look.dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light), anchor)
        val acts = ArrayList<() -> Unit>()
        fill { label, f -> m.menu.add(0, acts.size, acts.size, label); acts += f }
        m.setOnMenuItemClickListener { acts[it.itemId](); true }
        m.setOnDismissListener { menuOpen = false; if (!isFinishing) render(keepScroll = true) }
        menuOpen = true
        m.show()
    }

    private fun textMenu(anchor: View, c: Clip) = popup(anchor) { add ->
        val st = edgewise.store
        add("Copy") { copyClip(c) }
        add(if (c.pin) "Unpin" else "Pin") { st.clips = st.clips.map { if (it.text == c.text) Clip(it.text, it.at, !c.pin) else it } }
        add("Search for it") { showClips = false; field.setText(c.text.trim().lines().first().take(200)); field.setSelection(field.text.length) }
        add("Share") { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, c.text), null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); finish() }
        add("Delete") { st.clips = st.clips.filter { it.text != c.text } }
    }

    private fun shotMenu(anchor: View, p: Shot) = popup(anchor) { add ->
        val st = edgewise.store
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
        add("Copy") { copyShot(p) }
        add(if (p.pinned) "Unpin" else "Pin") { st.shotsPinned = if (p.pinned) st.shotsPinned - p.id else st.shotsPinned + p.id; shots = Clipboard.shots(this, st) }
        add("Share") {
            val send = Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, p.uri).addFlags(read)
            send.clipData = android.content.ClipData.newRawUri("", p.uri)
            startActivity(Intent.createChooser(send, null).addFlags(read)); finish()
        }
        add("Open") { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(p.uri, "image/*").addFlags(read)); finish() }
        add("Remove from the clipboard") { st.shotsGone = st.shotsGone + p.id; st.shotsPinned = st.shotsPinned - p.id; shots = shots.filter { it.id != p.id } }
        add("Delete from the phone") { deleteShot(p) }
    }

    /** Android itself asks before a picture is deleted. */
    private fun deleteShot(p: Shot) = try {
        val ask = android.provider.MediaStore.createDeleteRequest(contentResolver, listOf(p.uri))
        deleting = true
        edgewise.store.shotsPinned = edgewise.store.shotsPinned - p.id
        @Suppress("DEPRECATION") startIntentSenderForResult(ask.intentSender, DELETE, null, 0, 0, 0)
    } catch (e: Exception) {
        deleting = false
        android.util.Log.w("Edgewise", "Delete request failed", e)
        Toast.makeText(this, "Couldn't delete this screenshot", Toast.LENGTH_SHORT).show()
    }

    private fun clearClips() {
        menuOpen = true
        val d = look.dialog(this).setTitle("Clear the clipboard?")
            .setMessage("Copied text goes, apart from pinned items, and the phone's clipboard is emptied. Screenshots only leave this list: the pictures stay on the phone.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Clear") { _, _ ->
                val st = edgewise.store
                st.clips = st.clips.filter { it.pin }
                st.shotsClearedAt = System.currentTimeMillis()
                Clipboard.clearPhone(this)
                shots = Clipboard.shots(this, st)
            }
        d.setOnDismissListener { menuOpen = false; if (!isFinishing) render(keepScroll = true) }
        look.show(d)
    }

    private fun copied() {
        val head = LinearLayout(this)
        head.setGravity(Gravity.CENTER_VERTICAL)
        val t = label("Copied", 13f, look.muted)
        t.setPadding(look.dp(12), look.dp(6), look.dp(12), look.dp(4))
        head.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        head.addView(button(R.drawable.ic_close, "Dismiss copied text") { clipDone(); render(keepScroll = true) })
        content.addView(head)
        for (i in clip) content.addView(resultRow(i, false))
    }

    /** What you usually open around now, leaving out what is on screen anyway: your pins and the apps you opened last. */
    private fun suggested(): List<Item> {
        val st = edgewise.store
        if (now.isEmpty()) now = edgewise.index.suggested(count("usual"), if (!st.noDoubles) emptySet() else (if (st.showPins) st.pins.toSet() else emptySet()) + (if (st.below == "recent") latest(cols("recent")).map { it.key } else emptyList())).map { it.key }
        return if (st.showNow) now.mapNotNull { edgewise.index[it] } else emptyList()
    }

    /** What was opened last, without what is pinned in plain sight already. */
    private fun latest(n: Int): List<Item> {
        val st = edgewise.store
        val skip = if (st.noDoubles && st.showPins) st.pins.toSet() else emptySet()
        return edgewise.index.recents(n + skip.size).filter { it.key !in skip }.take(n)
    }

    private fun below(pins: List<Item>): List<Item> {
        val st = edgewise.store
        return when (st.below) {
            "recent" -> if (!st.noDoubles) latest(count("recent")) else { val c = cols("recent"); latest(count("recent") + now.size).let { r -> r.take(c) + r.drop(c).filter { it.key !in now } }.take(count("recent")) }
            "often" -> often(pins).filter { !st.noDoubles || it.key !in now }
            else -> emptyList()
        }
    }

    /** How wide one icon's place is. Narrow enough to reach with a thumb, and never wider than the screen allows. */
    /** Never more than fits, also after turning the phone or choosing larger icons. */
    private fun cols(section: String) = minOf(edgewise.store.cols(section), space.cols).coerceAtLeast(1)
    private fun count(section: String) = edgewise.store.let { Fit.count(cols(section), if (resources.displayMetrics.run { widthPixels > heightPixels }) it.rows(section) else minOf(it.rows(section), space.rows), it.items(section)) }

    private fun pitch(cols: Int): Int {
        val st = edgewise.store
        val screen = resources.displayMetrics.widthPixels
        if (full) return look.dp(Fit.pitch(Fit.room((screen / resources.displayMetrics.density).toInt(), true, 100, st.farDp + st.nearDp), cols, st.iconDp))
        return ((minOf(screen, look.dp(480)) - look.dp(16)) * st.widthPct / 100 - look.dp(16)) / cols
    }

    /** Keeps the chosen distance from the edge on the thumb's side, and from the other one when [both]. */
    private fun LinearLayout.LayoutParams.handed(both: Boolean = false) = apply {
        val st = edgewise.store
        val on = full && st.side != "center"
        val near = if (on) look.dp(st.nearDp) else 0
        val far = if (on && both) look.dp(st.farDp) else 0
        leftMargin += if (left) near else far
        rightMargin += if (left) far else near
    }

    /** The search field and the keyboard follow the same padding when that was chosen. */
    private fun reach() {
        for (v in listOfNotNull(searchRow, enginesBar, keys)) v.layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { if (edgewise.store.oneHand) it.handed(both = true) }
    }

    private fun side() = if (edgewise.store.side == "center") Gravity.CENTER_HORIZONTAL else if (left) Gravity.LEFT else Gravity.RIGHT

    private fun compact(rows: List<List<Item?>>, cols: Int) {
        val w = pitch(cols)
        for (places in rows) {
            val row = LinearLayout(this)
            row.isBaselineAligned = false
            for (i in places) row.addView(if (i == null) View(this) else cell(i, edgewise.store.labels), LinearLayout.LayoutParams(w, if (i == null) 1 else WRAP_CONTENT))
            content.addView(row, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { gravity = side() }.handed())
        }
    }

    private fun line() {
        val v = View(this)
        v.setBackgroundColor(look.fade(look.text, 45))
        content.addView(v, LinearLayout.LayoutParams(listOf("usual", "pin", "recent", "tool").filter { it != "tool" || edgewise.store.showTools }.map { cols(it) }.maxOf { pitch(it) * it } - look.dp(12), maxOf(1, look.dp(1))).apply {
            gravity = side(); setMargins(look.dp(6), look.dp(5), look.dp(6), look.dp(5)) }.handed())
    }

    private fun tools(): List<Item> { val hidden = edgewise.store.hidden; return if (Kind.TOOL.name in edgewise.store.offTypes) emptyList() else edgewise.index.tools.filter { it.key !in hidden } }

    private fun allApps() {
        if (tools().isNotEmpty()) { section("Tools"); grid(tools()) }
        section("All apps")
        grid(apps())
    }

    private fun pinned() = edgewise.store.pins.mapNotNull { edgewise.index[it] }

    private fun often(pins: List<Item>): List<Item> {
        val skip = pins.map { it.key }.toSet() + edgewise.store.hidden
        val used = edgewise.store.mostUsed().mapNotNull { edgewise.index[it] }
            .filter { it.key !in skip && it.kind != Kind.CALL && it.kind != Kind.EVENT && it.kind != Kind.REMINDER }
        val n = count("recent")
        if (used.size >= 4) return used.take(n)
        return (used + edgewise.index.starters().filter { it.key !in skip }).distinctBy { it.key }.take(n)
    }

    private fun apps(): List<Item> {
        val hidden = edgewise.store.hidden
        return edgewise.index.apps.filter { it.key !in hidden }.sortedBy { Search.norm(it.title) }
    }

    private fun visibleKeys(): List<String> {
        if (showClips) return listOf("clips")
        val q = field.text.toString()
        val list = if (q.isNotBlank()) edgewise.index.search(q) else if (showAll) tools() + apps() else (if (edgewise.store.showTools) tools() else emptyList()) + pinned().let { edgewise.index.missed() + edgewise.index.upcoming() + clip + suggested() + it + below(it) }
        return list.map { it.key + it.title + it.subtitle + it.children.size + "/" + Badges.of(edgewise, it) }
    }

    private fun section(s: String) {
        val t = label(s, 13f, look.muted)
        t.setPadding(look.dp(12), look.dp(10), look.dp(12), look.dp(4))
        content.addView(t)
    }

    private fun label(s: String, size: Float, color: Int): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        t.maxLines = 1
        t.ellipsize = TextUtils.TruncateAt.END
        return t
    }

    private fun note(s: String): View {
        val t = label(s, 15f, look.muted)
        t.maxLines = 4
        t.setPadding(look.dp(12), look.dp(8), look.dp(12), look.dp(14))
        return t
    }

    private fun grid(list: List<Item>) {
        val cols = minOf(edgewise.store.gridCols, space.namedCols).coerceAtLeast(1) // names need some width
        for (chunk in list.chunked(cols)) {
            val row = LinearLayout(this)
            for (n in 0 until cols) {
                val lp = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                row.addView(if (n < chunk.size) cell(chunk[n], true) else View(this), lp)
            }
            content.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).also { if (edgewise.store.oneHand) it.handed(both = true) })
        }
    }

    private fun cell(i: Item, names: Boolean): View {
        val v = LinearLayout(this)
        v.orientation = LinearLayout.VERTICAL
        v.setGravity(Gravity.CENTER_HORIZONTAL)
        val air = edgewise.store.airDp
        if (names) v.setPadding(look.dp(4), look.dp(air + 3), look.dp(4), look.dp(air)) else v.setPadding(0, look.dp(air), 0, look.dp(air))
        v.background = look.tap(0, 18)
        v.addView(icon(i, edgewise.store.iconDp))
        val t = label(i.title, 12f, look.text)
        t.gravity = Gravity.CENTER
        t.setPadding(0, look.dp(6), 0, 0)
        if (names) v.addView(t, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        wire(v, i)
        return v
    }

    /** The icon, with the number of waiting notifications on its corner. */
    private fun icon(i: Item, size: Int): View {
        val box = FrameLayout(this)
        val v = ImageView(this)
        IconLoader.into(v, i)
        box.addView(v, FrameLayout.LayoutParams(look.dp(size), look.dp(size), Gravity.CENTER))
        val n = Badges.of(edgewise, i)
        if (n > 0) {
            val t = label(if (n > 99) "99+" else "$n", 11f, Color.WHITE)
            t.gravity = Gravity.CENTER
            t.minWidth = look.dp(19)
            t.setPadding(look.dp(5), 0, look.dp(5), 0)
            t.background = look.box(0xFFC62828.toInt(), 10)
            t.contentDescription = if (n == 1) "1 notification" else "$n notifications"
            box.addView(t, FrameLayout.LayoutParams(WRAP_CONTENT, look.dp(19), Gravity.TOP or Gravity.END))
        }
        box.layoutParams = LinearLayout.LayoutParams(look.dp(size + 10), look.dp(size + 6))
        return box
    }

    /** Full screen names the app first, as in "Spotify: Desi Hits", with the letters you typed in bold. */
    private fun named(i: Item, q: String): CharSequence {
        val s = if (full && i.subtitle.isNotEmpty() && (i.kind == Kind.SHORTCUT || i.kind == Kind.LIBRARY)) "${i.subtitle}: ${i.title}" else i.title
        val marks = if (q.isBlank() || i.kind == Kind.ANSWER) emptyList() else Search.highlight(q, s)
        if (marks.isEmpty()) return s
        return android.text.SpannableString(s).apply { for (r in marks) setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), r.first, r.last + 1, 0) }
    }

    private fun resultRow(i: Item, best: Boolean, q: String = ""): View {
        val v = LinearLayout(this)
        v.setGravity(Gravity.CENTER_VERTICAL)
        v.minimumHeight = look.dp(if (full) 64 else 58)
        v.setPadding(look.dp(12), look.dp(6), look.dp(4), look.dp(6))
        v.background = look.tap(if (best) (if (full) look.fade(look.text, 14) else look.tint) else 0, 20)
        v.addView(icon(i, if (full) 44 else 40))
        val words = LinearLayout(this)
        words.orientation = LinearLayout.VERTICAL
        words.setPadding(look.dp(14), 0, look.dp(8), 0)
        val name = named(i, q)
        words.addView(label("", if (full) 18f else 16f, look.text).apply { text = name; if (full) maxLines = 2 })
        if (i.subtitle.isNotEmpty() && !name.startsWith(i.subtitle + ": ")) words.addView(label(i.subtitle, 13f, if (best) look.text else look.muted))
        v.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        for (c in i.quick ?: i.children.take(3)) {
            val b = ImageView(this)
            b.contentDescription = "${c.subtitle} ${c.title}"
            b.scaleType = ImageView.ScaleType.FIT_CENTER
            b.setPadding(look.dp(10), look.dp(10), look.dp(10), look.dp(10))
            b.background = look.tap(0, 22)
            when {
                c.glyph != 0 -> { b.setImageResource(c.glyph); b.setColorFilter(look.text) }
                c.key == "dial|save" -> { b.setImageResource(R.drawable.ic_add); b.setColorFilter(look.text) }
                c.pkg == null && c.key.contains("|call") -> { b.setImageResource(R.drawable.ic_call); b.setColorFilter(look.text) }
                c.key.endsWith("|mail") -> { b.setImageResource(R.drawable.ic_mail); b.setColorFilter(look.text) }
                c.key.contains("|sms") -> { b.setImageResource(R.drawable.ic_sms); b.setColorFilter(look.text) }
                c.pkg != null -> try { b.setImageDrawable(packageManager.getApplicationIcon(c.pkg)) } catch (e: Exception) { }
            }
            b.setOnClickListener { launch(c) }
            v.addView(b, LinearLayout.LayoutParams(look.dp(44), look.dp(44)))
        }
        wire(v, i)
        return v
    }

    /** A cross at the end, and a sideways swipe, take a missed call or event off the panel. */
    private fun removable(v: View, i: Item, what: String = "Remove ${i.title}", gone: () -> Unit = { edgewise.store.dismiss(i.key) }): View {
        val row = v as LinearLayout
        row.addView(button(R.drawable.ic_close, what) { remove(row, gone, 1f) })
        var x0 = 0f
        var y0 = 0f
        var sliding = false
        row.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { x0 = e.rawX; y0 = e.rawY; sliding = false; false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x0
                    if (!sliding && kotlin.math.abs(dx) > look.dp(16) && kotlin.math.abs(dx) > 2 * kotlin.math.abs(e.rawY - y0)) {
                        sliding = true
                        row.parent?.requestDisallowInterceptTouchEvent(true) // the list may no longer scroll instead
                        row.cancelLongPress()
                        row.isPressed = false
                    }
                    if (sliding) { row.translationX = dx; row.alpha = 1f - minOf(1f, kotlin.math.abs(dx) / row.width.coerceAtLeast(1)) }
                    sliding
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (!sliding) false
                    else {
                        val dx = e.rawX - x0
                        if (e.actionMasked == MotionEvent.ACTION_UP && kotlin.math.abs(dx) > row.width * 0.3f) remove(row, gone, if (dx < 0) -1f else 1f)
                        else row.animate().translationX(0f).alpha(1f).setDuration(150).start()
                        sliding = false
                        true
                    }
                }
                else -> sliding
            }
        }
        return row
    }

    private fun remove(row: View, gone: () -> Unit, way: Float) {
        gone()
        row.animate().translationX(way * row.width.coerceAtLeast(look.dp(300))).alpha(0f).setDuration(180).withEndAction { if (!isFinishing) render(keepScroll = true) }.start()
    }

    private fun wire(v: View, i: Item) {
        v.contentDescription = if (i.subtitle.isEmpty()) i.title else "${i.title}, ${i.subtitle}"
        v.setOnClickListener { launch(i) }
        if (i.kind != Kind.ANSWER) v.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            menu(it, i)
            true
        }
    }

    // ---- Actions -------------------------------------------------------------------------------

    private fun go() {
        val q = field.text.toString()
        if (q.isBlank()) return
        launch(top ?: edgewise.index.engines(q).firstOrNull() ?: return)
    }

    private fun launch(i: Item) {
        if (i.key == "tool:clipboard") { edgewise.store.record(i.key, Search.norm(field.text.toString())); return clips(true) }
        if (i.key == "clip|read") return clipboard(true)
        if (i.key == "clip|paste") { val s = (copiedText ?: return).trim().lines().first().take(200); clipDone(); field.setText(s); field.setSelection(field.text.length); return }
        if (clip.any { it === i || it.quick?.any { q -> q === i } == true }) clipDone()
        val p = i.phrase
        if (p != null) { // a saved typed action runs right here
            edgewise.store.record(i.key, Search.norm(field.text.toString()))
            field.setText(p)
            field.setSelection(field.text.length)
            val act = edgewise.index.action(p) // not whatever is on top, which could be this very shortcut
            if (act != null) launch(act) else Toast.makeText(this, "Edgewise doesn't understand \"$p\" as an action", Toast.LENGTH_LONG).show()
            return
        }
        val c = i.command
        if (c != null) {
            Actions(this, this) { if (!isFinishing) finish() }.run(c)
            return
        }
        if (edgewise.run(i, this, field.text.toString())) finish()
    }

    private fun menu(anchor: View, i: Item) {
        val store = edgewise.store
        val m = PopupMenu(android.view.ContextThemeWrapper(this, if (look.dark) android.R.style.Theme_Material else android.R.style.Theme_Material_Light), anchor)
        val acts = ArrayList<() -> Unit>()
        fun add(label: String, f: () -> Unit) { m.menu.add(0, acts.size, acts.size, label); acts += f }
        fun savePins(p: List<String>) { store.pins = p; edgewise.publishPins() }

        val subs = edgewise.index.shortcutsOf(i).take(8)
        for (s in subs) add(if (i.children.isNotEmpty()) s.subtitle else s.title) { launch(s) }
        val pins = store.pins
        if (i.key in pins) {
            add("Unpin") { savePins(pins - i.key) }
            if (pins.indexOf(i.key) > 0) add("Move to front") { savePins(listOf(i.key) + (pins - i.key)) }
            if (pins.size > 1) add("Rearrange pins") { arranging = true; allPins = true; picked = null }
        } else add("Pin ${i.title}") { savePins(pins + i.key) }
        for (s in subs) if (s.key !in pins) add("Pin: " + if (i.children.isNotEmpty()) s.subtitle else s.title) { savePins(pins + s.key) }
        add("Set alias") { m.setOnDismissListener(null); askTrigger(i) }
        if (i.component != null) {
            add("App info") { edgewise.index.appInfo(i); finish() }
        }
        if (i.kind == Kind.APP || i.kind == Kind.SHORTCUT) add("Edgewise settings for it") { startActivity(PageActivity.open(this, "app", i.pkg)); finish() }
        if (i.kind == Kind.CONTACT) add("Call and message options") { startActivity(PageActivity.open(this, "person", i.key)); finish() }
        add("Hide from results") { store.hidden = store.hidden + i.key }
        m.setOnMenuItemClickListener { acts[it.itemId](); true }
        m.setOnDismissListener { menuOpen = false; if (!isFinishing) render(keepScroll = true) }
        menuOpen = true
        m.show()
    }

    companion object {
        /** What came out of the last copied text, so opening the panel again doesn't read it again. Gone when used, dismissed or replaced. */
        private var lastClip: Pair<Long, List<Item>>? = null
        private var copiedText: String? = null
        private const val DELETE = 7

        fun intent(c: Context, type: Boolean, left: Boolean): Intent = Intent(c, PanelActivity::class.java)
            .putExtra("type", type).putExtra("left", left)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
    }
}
