package app.edgewise

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/** A small keyboard that is there the moment the overlay opens. [press] gets a character, or one of the names below. */
@SuppressLint("ViewConstructor")
class Keys(c: Context, private val look: Look, private val press: (String) -> Unit) : LinearLayout(c) {
    private val main = Handler(Looper.getMainLooper())
    private var symbols = false

    /** What a long press types, shown small in the key's corner. Must stay above init, which draws the keys. */
    private val other = "qwertyuiopasdfghjklzxcvbnm.:".zip("1234567890@#€_&-+()*\"'=;!?,/").associate { (a, b) -> a.toString() to b.toString() }

    private var goKey: ImageView? = null
    private var calling = false

    /** Turns the go key into a call button while a phone number is typed. */
    fun call(on: Boolean) { calling = on; goKey?.setImageResource(if (on) R.drawable.ic_call else R.drawable.ic_go); goKey?.contentDescription = if (on) "Call" else "Open the best match" }

    init {
        orientation = VERTICAL
        setPadding(look.dp(5), look.dp(4), look.dp(5), look.dp(6))
        isClickable = true // the gaps between keys shouldn't close the overlay
        fill()
    }

    private val tall get() = context.edgewise.store.keyDp

    private fun fill() {
        removeAllViews()
        if (symbols) { line("1234567890", 0f); line("@#€%&-+()/", 0f); line("*\"':;!?,.", .5f, "", BACK) }
        else { line("qwertyuiop", 0f); line("asdfghjkl", .5f); line("zxcvbnm", 0f, MORE, BACK) }
        val last = LinearLayout(context)
        last.isBaselineAligned = false // keys with small labels would otherwise sit lower
        if (symbols) last.addView(key(MORE, "abc"), cell(1.5f)) else last.addView(key(":", ":"), cell(1f))
        last.addView(icon(SYSTEM, R.drawable.ic_keyboard, "Use the phone's keyboard"), cell(1.3f))
        last.addView(key(" ", "space"), cell(4.4f))
        if (!symbols) last.addView(key(".", "."), cell(1f))
        last.addView(icon(GO, R.drawable.ic_go, "Open the best match").also { goKey = it as ImageView }, cell(1.8f))
        call(calling)
        addView(last)
    }

    private fun line(chars: String, pad: Float, before: String = "", after: String = "") {
        val r = LinearLayout(context)
        r.isBaselineAligned = false
        if (pad > 0) r.addView(View(context), cell(pad))
        if (before == MORE) r.addView(key(MORE, "123"), cell(1.5f))
        for (ch in chars) r.addView(key(ch.toString(), ch.toString()), cell(1f))
        if (after == BACK) r.addView(icon(BACK, R.drawable.ic_erase, "Delete"), cell(1.5f)) else if (pad > 0) r.addView(View(context), cell(pad))
        addView(r)
    }

    private fun cell(w: Float) = LayoutParams(0, look.dp(tall), w).apply { setMargins(look.dp(2), look.dp(3), look.dp(2), look.dp(3)) }

    private class Key(c: Context, look: Look, val hint: String?) : TextView(c) {
        private val small = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = look.fade(look.text, 62); textSize = look.dp(11).toFloat(); textAlign = android.graphics.Paint.Align.RIGHT }
        private val inset = look.dp(6).toFloat()
        override fun onDraw(c: android.graphics.Canvas) { super.onDraw(c); if (hint != null) c.drawText(hint, width - inset, inset + small.textSize * .75f, small) }
    }

    private fun key(id: String, label: String): View {
        val t = Key(context, look, if (symbols) null else other[id])
        t.text = label
        t.textSize = if (label.length > 1) 14f else 21f
        t.gravity = Gravity.CENTER
        t.setTextColor(if (label == "space") look.fade(look.text, 55) else look.text)
        return wire(t, id)
    }

    private fun icon(id: String, res: Int, label: String): View {
        val v = ImageView(context)
        v.setImageResource(res)
        v.setColorFilter(if (id == GO) look.onAccent else look.text)
        v.scaleType = ImageView.ScaleType.CENTER
        v.contentDescription = label
        return wire(v, id)
    }

    /** Keys act when touched, not when released, so fast typing doesn't lose letters. */
    @SuppressLint("ClickableViewAccessibility")
    private fun wire(v: View, id: String): View {
        v.background = look.tap(if (id == GO) look.accent else look.fade(look.text, 10), 10)
        v.setOnClickListener { hit(id) } // used by screen readers
        val alt = if (symbols) null else other[id]
        val swap = Runnable {
            if (alt != null) { // the letter was typed on touch, so it is traded in
                press(BACK); press(alt)
                (v as? TextView)?.text = alt
                if (look.haptics) v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            }
        }
        val again = object : Runnable { override fun run() { hit(id); main.postDelayed(this, 55) } }
        v.setOnTouchListener { x, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x.isPressed = true
                    if (look.haptics) x.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (id == BACK) main.postDelayed(again, 400) else if (alt != null) main.postDelayed(swap, 330)
                    hit(id)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { x.isPressed = false; main.removeCallbacks(again); main.removeCallbacks(swap); if (alt != null) (x as? TextView)?.text = id }
            }
            true
        }
        return v
    }

    private fun hit(id: String) { if (id == MORE) { symbols = !symbols; post { fill() } } else press(id) }

    override fun onDetachedFromWindow() { main.removeCallbacksAndMessages(null); super.onDetachedFromWindow() }

    companion object { /** Four rows of keys, in dp. */ fun height(st: Store) = 4 * (st.keyDp + 6) + 10; const val BACK = "<back>"; const val MORE = "<more>"; const val SYSTEM = "<system>"; const val GO = "<go>" }
}
