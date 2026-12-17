package app.edgewise

import android.annotation.SuppressLint
import android.app.Activity
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.SweepGradient
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.SeekBar
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Colour picking: a wheel, a brightness slider, a code field, and suggestions that go with the phone and the current choice. */
object Colours {
    fun hex(c: Int) = "#%06X".format(c and 0xFFFFFF)

    /** The colour for a saved value: "#RRGGBB", a fixed name, or the theme colour. */
    fun bar(look: Look, saved: String): Int = when {
        saved.startsWith("#") -> try { Color.parseColor(saved) } catch (e: IllegalArgumentException) { look.accent }
        saved == "white" -> Color.WHITE
        saved == "black" -> Color.BLACK
        saved == "grey" -> Color.GRAY
        else -> look.accent
    }

    fun name(saved: String) = when (saved) { "white" -> "White"; "black" -> "Black"; "grey" -> "Grey"; "accent" -> "Theme colour"; else -> saved }

    private fun shift(c: Int, hue: Float = 0f, sat: Float = 1f, value: Float = 1f): Int {
        val h = FloatArray(3)
        Color.colorToHSV(c, h)
        return Color.HSVToColor(floatArrayOf((h[0] + hue + 360) % 360, (h[1] * sat).coerceIn(0f, 1f), (h[2] * value).coerceIn(0f, 1f)))
    }

    /** From the wallpaper and the phone's own palette. */
    fun fromPhone(c: Context, look: Look): List<Int> {
        val out = ArrayList<Int>()
        try {
            WallpaperManager.getInstance(c).getWallpaperColors(1)?.let { w -> out += listOfNotNull(w.primaryColor, w.secondaryColor, w.tertiaryColor).map { it.toArgb() } } // 1: home screen
        } catch (e: Exception) { }
        for (n in listOf("system_accent1_500", "system_accent2_500", "system_accent3_500", "system_accent1_200")) {
            val id = c.resources.getIdentifier(n, "color", "android")
            if (id != 0) out += c.getColor(id)
        }
        return (out + look.accent + Color.WHITE + 0xFF808080.toInt() + Color.BLACK).distinct()
    }

    /** Colours that sit well with [c]: lighter, darker, its neighbours and its opposite. */
    fun matching(c: Int) = listOf(shift(c, sat = .5f, value = 1.35f), shift(c, value = .65f), shift(c, hue = 30f), shift(c, hue = -30f), shift(c, hue = 150f), shift(c, hue = 180f), shift(c, hue = 210f))
        .filter { it != c }.distinct()

    fun pick(a: Activity, look: Look, title: String, start: Int, live: (Int) -> Unit, done: (Int?) -> Unit) {
        val hsv = FloatArray(3)
        Color.colorToHSV(start, hsv)
        val box = LinearLayout(a)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(look.dp(22), look.dp(8), look.dp(22), 0)
        val wheel = Wheel(a, look)
        val light = SeekBar(a)
        val code = EditText(a)
        val swatch = View(a)
        val match = LinearLayout(a)
        var busy = false
        fun now() = Color.HSVToColor(hsv)
        fun dots(row: LinearLayout, list: List<Int>, tap: (Int) -> Unit) {
            row.removeAllViews()
            for (c in list) {
                val d = View(a)
                d.background = look.box(c, 18).apply { setStroke(look.dp(1), look.fade(look.text, 35)) }
                d.contentDescription = hex(c)
                d.setOnClickListener { tap(c) }
                row.addView(d, LinearLayout.LayoutParams(look.dp(36), look.dp(36)).apply { setMargins(0, look.dp(4), look.dp(10), look.dp(4)) })
            }
        }
        fun show(typed: Boolean = false) {
            busy = true
            wheel.set(hsv[0], hsv[1], hsv[2])
            light.progress = (hsv[2] * 100).toInt()
            swatch.background = look.box(now(), 12).apply { setStroke(look.dp(1), look.fade(look.text, 35)) }
            if (!typed) code.setText(hex(now()))
            busy = false
            live(now())
        }
        fun take(c: Int) { Color.colorToHSV(c, hsv); show(); dots(match, matching(c)) { x -> Color.colorToHSV(x, hsv); show() } }
        fun strip(label: String, row: LinearLayout) {
            box.addView(look.label(a, label, 13.5f, look.muted, 1).apply { setPadding(0, look.dp(8), 0, 0) })
            box.addView(HorizontalScrollView(a).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        }
        val phone = LinearLayout(a)
        strip("From your wallpaper and theme", phone)
        dots(phone, fromPhone(a, look)) { take(it) }
        wheel.change = { h, s -> hsv[0] = h; hsv[1] = s; if (hsv[2] < .15f) hsv[2] = 1f; show() }
        wheel.settled = { dots(match, matching(now())) { x -> Color.colorToHSV(x, hsv); show() } }
        box.addView(wheel, LinearLayout.LayoutParams(look.dp(210), look.dp(210)).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = look.dp(10) })
        light.max = 100
        light.contentDescription = "Brightness"
        light.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(b: SeekBar, p: Int, user: Boolean) { if (user) { hsv[2] = p / 100f; show() } }
            override fun onStartTrackingTouch(b: SeekBar) = Unit
            override fun onStopTrackingTouch(b: SeekBar) = wheel.settled()
        })
        box.addView(light, LinearLayout.LayoutParams(-1, -2).apply { topMargin = look.dp(10) })
        val line = LinearLayout(a)
        line.setGravity(Gravity.CENTER_VERTICAL)
        line.addView(swatch, LinearLayout.LayoutParams(look.dp(44), look.dp(32)).apply { marginEnd = look.dp(12) })
        code.setSingleLine()
        code.setTextColor(look.text)
        code.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        code.contentDescription = "Colour code"
        code.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
            override fun onTextChanged(s: CharSequence?, x: Int, y: Int, z: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                val t = s.toString().trim().removePrefix("#")
                if (!busy && t.length == 6) t.toIntOrNull(16)?.let { Color.colorToHSV(it or (255 shl 24), hsv); show(typed = true) }
            }
        })
        line.addView(code, LinearLayout.LayoutParams(0, -2, 1f))
        box.addView(line)
        strip("Goes well with this", match)
        take(start)
        var saved = false
        val scroll = android.widget.ScrollView(a)
        scroll.addView(box)
        look.show(look.dialog(a).setTitle(title).setView(scroll).setNegativeButton("Cancel", null).setPositiveButton("Use this") { _, _ -> saved = true; done(now()) }
            .setOnDismissListener { if (!saved) done(null) })
    }

    @SuppressLint("ViewConstructor")
    private class Wheel(c: Context, look: Look) : View(c) {
        var change: (Float, Float) -> Unit = { _, _ -> }
        var settled: () -> Unit = {}
        private var hue = 0f
        private var sat = 0f
        private var value = 1f
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG)
        private val white = Paint(Paint.ANTI_ALIAS_FLAG)
        private val shade = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = look.dp(3).toFloat(); color = Color.WHITE; setShadowLayer(look.dp(2).toFloat(), 0f, 0f, Color.BLACK) }
        private val knob = look.dp(10).toFloat()
        private var r = 1f

        init { contentDescription = "Colour wheel" }

        fun set(h: Float, s: Float, v: Float) { hue = h; sat = s; value = v; invalidate() }

        override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
            r = (min(w, h) / 2f - knob).coerceAtLeast(1f)
            disc.shader = SweepGradient(w / 2f, h / 2f, IntArray(13) { Color.HSVToColor(floatArrayOf(it * 30f % 360, 1f, 1f)) }, null)
            white.shader = RadialGradient(w / 2f, h / 2f, r, Color.WHITE, 0x00FFFFFF, Shader.TileMode.CLAMP)
        }

        override fun onDraw(c: Canvas) {
            val x = width / 2f
            val y = height / 2f
            c.drawCircle(x, y, r, disc)
            c.drawCircle(x, y, r, white)
            shade.color = Color.BLACK
            shade.alpha = ((1 - value) * 255).toInt()
            c.drawCircle(x, y, r, shade)
            val a = Math.toRadians(hue.toDouble())
            c.drawCircle(x + (cos(a) * sat * r).toFloat(), y + (sin(a) * sat * r).toFloat(), knob, ring)
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            parent.requestDisallowInterceptTouchEvent(true)
            val dx = e.x - width / 2f
            val dy = e.y - height / 2f
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                    change(((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360) % 360).toFloat(), (hypot(dx, dy) / r).coerceIn(0f, 1f))
                MotionEvent.ACTION_UP -> settled()
            }
            return true
        }
    }
}
