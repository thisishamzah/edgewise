package app.edgewise

import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.LruCache
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.Executors

/** Colours, shapes and dialogs. Follows the phone's palette and dark mode unless the user picks their own. */
class Look(private val ctx: Context, night: Boolean = false) {
    private val store = ctx.edgewise.store
    val dark = night || when (store.mode) {
        "light" -> false
        "dark", "black" -> true
        else -> ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }
    private val black = store.mode == "black"
    val haptics = store.haptics
    private val own = if (store.accent.startsWith("#")) hueOf(store.accent) else accents[store.accent]

    private fun tone(light: String, night: String, l: FloatArray, d: FloatArray): Int {
        if (own == null) {
            val id = ctx.resources.getIdentifier(if (dark) night else light, "color", "android")
            if (id != 0) return ctx.getColor(id)
        }
        val (h, s) = own ?: accents.getValue("green")!!
        val t = if (dark) d else l
        return hsl(h, s * t[0], t[1])
    }

    val surface = if (black) Color.BLACK else tone("system_neutral1_50", "system_neutral1_900", floatArrayOf(.35f, .97f), floatArrayOf(.14f, .10f))
    val raised = if (black) 0xFF1A1A1C.toInt() else tone("system_neutral1_100", "system_neutral1_800", floatArrayOf(.32f, .925f), floatArrayOf(.14f, .165f))
    val text = tone("system_neutral1_900", "system_neutral1_50", floatArrayOf(.2f, .11f), floatArrayOf(.2f, .94f))
    val muted = tone("system_neutral2_700", "system_neutral2_200", floatArrayOf(.14f, .34f), floatArrayOf(.12f, .74f))
    val accent = tone("system_accent1_600", "system_accent1_200", floatArrayOf(1f, .30f), floatArrayOf(.85f, .78f))
    val onAccent = tone("system_accent1_0", "system_accent1_800", floatArrayOf(0f, 1f), floatArrayOf(.8f, .14f))
    val tint = tone("system_accent1_100", "system_accent1_700", floatArrayOf(.75f, .87f), floatArrayOf(.5f, .25f))

    val dialogTheme = if (dark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert

    fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density + 0.5f).toInt()
    fun box(color: Int, radius: Int) = GradientDrawable().apply { setColor(color); setCornerRadius(dp(radius).toFloat()) }
    fun fade(color: Int, pct: Int) = (color and 0xFFFFFF) or ((255 * pct / 100) shl 24)
    private val press = ColorStateList.valueOf(fade(text, 13))
    fun tap(color: Int, radius: Int): Drawable = RippleDrawable(press, if (color == 0) null else box(color, radius), box(Color.WHITE, radius))

    /** One row of a group: round on the outside, nearly square where it meets its neighbours. */
    fun row(first: Boolean, last: Boolean, tappable: Boolean): Drawable {
        val o = dp(22).toFloat()
        val i = dp(5).toFloat()
        val t = if (first) o else i
        val b = if (last) o else i
        fun shape(c: Int) = GradientDrawable().apply { setColor(c); setCornerRadii(floatArrayOf(t, t, t, t, b, b, b, b)) }
        return if (tappable) RippleDrawable(press, shape(raised), shape(Color.WHITE)) else shape(raised)
    }

    // ---- Dialogs -------------------------------------------------------------------------------

    fun dialog(c: Context): AlertDialog.Builder = AlertDialog.Builder(c, dialogTheme)

    fun show(b: AlertDialog.Builder): AlertDialog {
        val d = b.create()
        d.window?.setBackgroundDrawable(InsetDrawable(box(if (black) raised else surface, 28), dp(20)))
        d.show()
        for (w in listOf(-1, -2, -3)) d.getButton(w)?.setTextColor(accent)
        return d
    }

    /** A list to choose one thing from: title, optional detail under each, optional note at the bottom. */
    fun pick(c: Context, title: String, options: List<Pair<String, String>>, current: Int, note: String?, icons: ((Int) -> Drawable?)? = null, then: (Int) -> Unit): AlertDialog {
        val list = LinearLayout(c)
        list.orientation = LinearLayout.VERTICAL
        list.setPadding(dp(12), dp(8), dp(12), dp(8))
        val scroll = ScrollView(c)
        scroll.addView(list)
        val box = LinearLayout(c)
        box.orientation = LinearLayout.VERTICAL
        val rows = ArrayList<android.view.View>()
        if (options.size > 14) {
            val find = android.widget.EditText(c)
            find.hint = "Find"
            find.setSingleLine()
            find.setTextColor(text)
            find.setHintTextColor(muted)
            find.textSize = 16f
            find.background = box(raised, 22)
            find.setPadding(dp(18), dp(10), dp(18), dp(10))
            find.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, n: Int) = Unit
                override fun afterTextChanged(s: android.text.Editable?) {
                    val q = Search.norm(s.toString())
                    rows.forEachIndexed { n, v -> v.visibility = if (q.isEmpty() || Search.score(q, Search.Text(options[n].first, options[n].second)) > 0) 0 else 8 }
                }
            })
            box.addView(find, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(20), dp(8), dp(20), 0) })
        }
        box.addView(scroll)
        val b = dialog(c).setTitle(title).setView(box).setNegativeButton("Cancel", null)
        lateinit var d: AlertDialog
        options.forEachIndexed { n, (name, detail) ->
            val r = LinearLayout(c)
            r.orientation = LinearLayout.VERTICAL
            r.setGravity(Gravity.CENTER_VERTICAL)
            r.minimumHeight = dp(52)
            r.setPadding(dp(14), dp(8), dp(14), dp(8))
            r.background = tap(if (n == current) tint else 0, 16)
            r.addView(label(c, name, 16f, text, 2))
            if (detail.isNotEmpty()) r.addView(label(c, detail, 13.5f, if (n == current) text else muted, 3))
            val line: android.view.View = if (icons == null) r else LinearLayout(c).apply {
                setGravity(Gravity.CENTER_VERTICAL)
                background = r.background
                r.background = null
                setPadding(dp(10), 0, 0, 0)
                val v = ImageView(c)
                IconLoader.load(v, "$title/$n") { icons(n) }
                addView(v, LinearLayout.LayoutParams(dp(36), dp(36)))
                addView(r, LinearLayout.LayoutParams(0, -2, 1f))
            }
            line.setOnClickListener { d.dismiss(); then(n) }
            rows += line
            list.addView(line, LinearLayout.LayoutParams(-1, -2))
        }
        if (note != null) list.addView(label(c, note, 13.5f, muted, 4).apply { setPadding(dp(14), dp(10), dp(14), dp(4)) })
        d = show(b)
        return d
    }

    fun label(c: Context, s: String, size: Float, color: Int, lines: Int): TextView {
        val t = TextView(c)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        t.maxLines = lines
        t.ellipsize = TextUtils.TruncateAt.END
        return t
    }

    private fun hueOf(hex: String): Pair<Float, Float> {
        val h = FloatArray(3)
        Color.colorToHSV(try { Color.parseColor(hex) } catch (e: IllegalArgumentException) { Color.GRAY }, h)
        val l = h[2] * (1 - h[1] / 2) // HSV to HSL
        val s = if (l <= 0f || l >= 1f) 0f else (h[2] - l) / minOf(l, 1 - l)
        return h[0] to s.coerceAtMost(.8f)
    }

    companion object {
        /** Hue and strength. Null follows the wallpaper. */
        val accents: Map<String, Pair<Float, Float>?> = linkedMapOf("system" to null, "green" to (157f to .42f), "teal" to (186f to .6f), "blue" to (214f to .68f), "indigo" to (240f to .5f),
            "purple" to (272f to .48f), "pink" to (330f to .58f), "red" to (4f to .62f), "orange" to (24f to .75f), "gold" to (42f to .7f), "grey" to (220f to .06f))

        fun hsl(h: Float, s: Float, l: Float): Int {
            val c = (1 - Math.abs(2 * l - 1)) * s.coerceIn(0f, 1f)
            fun ch(n: Float): Int { val k = (n + h / 30f) % 12f; return Math.round(255 * (l - c / 2 * maxOf(-1f, minOf(k - 3, 9 - k, 1f)))) }
            return Color.rgb(ch(0f), ch(8f), ch(4f))
        }
    }
}

/** Draws icons that don't come straight from an app. Safe on any thread. */
class Icons(private val ctx: Context) {
    private val size = (48 * ctx.resources.displayMetrics.density).toInt()

    private fun blank() = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    private fun wrap(b: Bitmap): Drawable = BitmapDrawable(ctx.resources, b)

    private fun letter(s: String, bg: Int, fg: Int): Drawable {
        val b = blank()
        val c = Canvas(b)
        val r = size / 2f
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = bg
        c.drawCircle(r, r, r, p)
        p.color = fg
        p.textSize = size * 0.44f
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val first = s.trim().let { if (it.isEmpty()) "?" else String(Character.toChars(it.codePointAt(0))).uppercase() }
        c.drawText(first, r, r - (p.ascent() + p.descent()) / 2, p)
        return wrap(b)
    }

    fun contact(name: String, photo: String?): Drawable {
        if (photo != null) try {
            val src = ctx.contentResolver.openInputStream(Uri.parse(photo))?.use { BitmapFactory.decodeStream(it) }
            if (src != null) {
                val b = blank()
                val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                val side = minOf(src.width, src.height)
                val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
                p.shader = BitmapShader(Bitmap.createScaledBitmap(square, size, size, true), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                Canvas(b).drawCircle(size / 2f, size / 2f, size / 2f, p)
                return wrap(b)
            }
        } catch (e: Exception) { // photo is gone: fall through to the initial
        }
        val look = Look(ctx)
        return letter(name, look.tint, look.text)
    }

    /** Cover art from the web, kept on disk after the first time. Worker thread only. */
    fun cover(url: String, fallback: () -> Drawable?): Drawable? {
        if (url.isEmpty()) return fallback()
        val f = java.io.File(java.io.File(ctx.cacheDir, "covers").apply { mkdirs() }, url.substringAfterLast('/').filter { it.isLetterOrDigit() }.takeLast(60) + url.hashCode())
        try {
            if (!f.exists()) {
                if (!ctx.edgewise.store.online) return fallback()
                f.writeBytes(Net.bytes(url, 900_000))
            }
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(f.path, o)
            var sample = 1
            while (minOf(o.outWidth, o.outHeight) / (sample * 2) >= size) sample *= 2
            val src = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: run { f.delete(); return fallback() }
            return rounded(src)
        } catch (e: Exception) {
            return fallback()
        }
    }

    private fun rounded(src: Bitmap): Drawable {
        val side = minOf(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val b = blank()
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        p.shader = BitmapShader(Bitmap.createScaledBitmap(square, size, size, true), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val r = size * 0.16f
        Canvas(b).drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), r, r, p)
        return wrap(b)
    }

    /** The picture an app supplied with a shortcut the user made. */
    fun saved(id: String): Drawable? = java.io.File(ctx.filesDir, "icons/$id.png").let { f -> if (f.exists()) BitmapFactory.decodeFile(f.path)?.let { wrap(it) } else null }

    fun link(l: Link): Drawable = Look(ctx).let { letter(l.name, it.accent, it.onAccent) }

    fun swatch(color: Int): Drawable {
        val b = blank()
        Canvas(b).drawCircle(size / 2f, size / 2f, size / 2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
        return wrap(b)
    }

    /** Hundreds of files share a few of these, so each is drawn once. */
    fun glyph(id: Int): Drawable {
        glyphs[id]?.let { return wrap(it) }
        val look = Look(ctx)
        val b = blank()
        val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = look.tint
        c.drawCircle(size / 2f, size / 2f, size / 2f, p)
        val d = ctx.getDrawable(id)!!.mutate()
        d.setTint(look.text)
        val m = size / 4
        d.setBounds(m, m, size - m, size - m)
        d.draw(c)
        glyphs[id] = b
        return wrap(b)
    }

    companion object { val glyphs = java.util.concurrent.ConcurrentHashMap<Int, Bitmap>() }

    fun badged(base: Drawable, badge: Drawable?): Drawable {
        val b = blank()
        val c = Canvas(b)
        val inset = size / 12
        base.setBounds(0, 0, size - inset, size - inset)
        base.draw(c)
        if (badge != null) {
            val s = (size * 0.46f).toInt()
            badge.setBounds(size - s, size - s, size, size)
            badge.draw(c)
        }
        return wrap(b)
    }
}

/** Loads icons off the main thread and keeps them in memory. */
object IconLoader {
    private val pool = Executors.newFixedThreadPool(3)
    /** Pictures that may come from the internet wait here, so a slow connection never holds up the app icons. */
    private val slow = Executors.newFixedThreadPool(2)
    private val main = Handler(Looper.getMainLooper())
    private val cache = LruCache<String, Drawable.ConstantState>(500)

    /** Marks a stand-in picture that should be looked up again next time. */
    const val TEMPORARY = 4242

    fun clear() { cache.evictAll(); Icons.glyphs.clear() }

    /** For one-off pictures such as the icons in a list of choices. */
    fun load(v: ImageView, tag: String, source: () -> Drawable?) {
        v.tag = tag
        pool.execute {
            val d = try { source() } catch (e: Exception) { null } ?: return@execute
            main.post { if (v.tag == tag) v.setImageDrawable(d) }
        }
    }

    fun into(v: ImageView, item: Item) {
        v.tag = item.key
        val hit = cache.get(item.key)
        if (hit != null) {
            v.setImageDrawable(hit.newDrawable(v.resources))
            return
        }
        v.setImageDrawable(null)
        (if (item.kind == Kind.LIBRARY || item.kind == Kind.LINK) slow else pool).execute {
            val ready = cache.get(item.key) // another row asked for the same one a moment ago
            if (ready != null) { main.post { if (v.tag == item.key) v.setImageDrawable(ready.newDrawable(v.resources)) }; return@execute }
            val d = try { item.icon() } catch (e: Exception) { null } ?: return@execute
            main.post {
                val state = d.constantState
                if (state != null && item.kind != Kind.ANSWER && d.level != TEMPORARY) cache.put(item.key, state)
                if (v.tag == item.key) v.setImageDrawable(d)
            }
        }
    }
}

/** What fits on this phone with the chosen icon size, panel size and keyboard. */
class Space(a: android.app.Activity, st: Store) {
    val cols: Int
    /** With names, as under All apps. */
    val namedCols: Int
    val rows: Int

    init {
        val m = a.resources.displayMetrics
        var w = m.widthPixels
        var h = m.heightPixels
        try {
            val now = a.windowManager.currentWindowMetrics
            val bars = now.windowInsets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
            val b = now.bounds
            if (b.width() > 0 && b.height() > 0) { w = b.width(); h = b.height() - bars.top - bars.bottom }
        } catch (e: RuntimeException) { // the plain screen size will do
        }
        val full = st.layout == "full"
        val room = Fit.room((w / m.density).toInt(), full, st.widthPct, st.farDp + st.nearDp)
        val wide = if (st.oneHand) room else Fit.room((w / m.density).toInt(), full, st.widthPct)
        cols = Fit.cols(room, st.iconDp, st.labels)
        namedCols = Fit.cols(wide, st.iconDp, true)
        // A phone keyboard takes about 300.
        rows = Fit.rows(Fit.free((h / m.density).toInt(), full, if (st.keysWhen == "tap") 0 else if (st.ownKeys) Keys.height(st) else 300, st.keepRecent, st.maxPct, st.liftPct, st.headings), st.iconDp, st.labels, st.airDp)
    }
}
