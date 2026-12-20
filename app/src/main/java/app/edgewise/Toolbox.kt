package app.edgewise

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Small jobs the panel can do by itself. */
object Toolbox {
    class Tool(val id: String, val title: String, val words: String, val icon: Int)

    val all = listOf(
        Tool("screenshot", "Screenshot", "screen capture schermafbeelding", R.drawable.ic_t_shot), Tool("record", "Screen recorder", "record video schermopname opnemen", R.drawable.ic_t_record),
        Tool("torch", "Flashlight", "torch light lamp zaklamp", R.drawable.ic_t_torch), Tool("compass", "Compass", "north direction kompas qibla", R.drawable.ic_t_compass), Tool("level", "Level", "spirit bubble waterpas straight", R.drawable.ic_t_level),
        Tool("ruler", "Ruler", "measure cm inch liniaal", R.drawable.ic_t_ruler), Tool("stopwatch", "Stopwatch", "time chronometer", R.drawable.ic_t_watch), Tool("coin", "Flip a coin", "toss heads tails kop munt", R.drawable.ic_t_coin),
        Tool("dice", "Roll dice", "die throw dobbelsteen", R.drawable.ic_t_dice), Tool("random", "Random number", "pick willekeurig getal", R.drawable.ic_t_random), Tool("volume", "Volume", "sound ringer media geluid", R.drawable.ic_t_volume),
        Tool("internet", "Internet", "wifi wi-fi mobile data netwerk", R.drawable.ic_t_wifi), Tool("lock", "Lock screen", "screen off vergrendelen", R.drawable.ic_t_lock), Tool("power", "Power menu", "restart shut down uitzetten", R.drawable.ic_t_power),
        Tool("clipboard", "Clipboard", "copied copy paste history screenshots klembord kopiëren plakken", R.drawable.ic_clipboard)
    )

    fun run(id: String, c: Context) {
        val app = c.edgewise
        fun later(ms: Long, f: () -> Unit) { android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ f() }, ms) }
        when (id) {
            // The panel has to be gone before the picture is taken.
            "screenshot" -> if (!ReachService.on) app.act("SCREENSHOT", false) else later(600) { app.act("SCREENSHOT", false) }
            "lock" -> if (!ReachService.on) app.act("LOCK", false) else later(250) { app.act("LOCK", false) }
            "power" -> if (!ReachService.on) app.needsReach("the power menu") else later(250) { ReachService.global(6) }
            "torch" -> app.act("FLASHLIGHT", false)
            "volume" -> c.startActivity(Intent("android.settings.panel.action.VOLUME").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "internet" -> c.startActivity(Intent("android.settings.panel.action.INTERNET_CONNECTIVITY").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "clipboard" -> c.startActivity(PanelActivity.intent(c, false, false).putExtra("clips", true))
            "record" -> if (RecordService.on) RecordService.stop(c) else c.startActivity(Intent(c, RecordActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            else -> c.startActivity(open(c, id))
        }
    }

    fun open(c: Context, id: String): Intent = Intent(c, ToolActivity::class.java).putExtra("tool", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
}

/** Shows the tools that need a screen of their own. */
class ToolActivity : Screen(), SensorEventListener {
    private val tool get() = intent.getStringExtra("tool") ?: "coin"
    override val heading get() = Toolbox.all.firstOrNull { it.id == tool }?.title ?: ""
    private val sensors get() = getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var dial: Dial360? = null
    private var bubble: Bubble? = null
    private var big: TextView? = null
    private var under: TextView? = null
    private var first = true

    /** Another tool was chosen while this one was open. Coming to the front draws it. */
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); first = true; heads = 0; tails = 0 }

    @SuppressLint("SourceLockedOrientationActivity")
    override fun onResume() {
        requestedOrientation = if (tool == "compass" || tool == "level" || tool == "ruler") 1 else -1 // the sensors and the ruler expect an upright screen
        super.onResume()
        val kind = when (tool) { "compass" -> Sensor.TYPE_ROTATION_VECTOR; "level" -> Sensor.TYPE_GRAVITY; else -> return }
        val s = sensors.getDefaultSensor(kind) ?: if (tool == "level") sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) else null
        if (s == null) under?.text = "This phone has no sensor for this." else sensors.registerListener(this, s, SensorManager.SENSOR_DELAY_UI)
    }

    override fun onPause() { super.onPause(); sensors.unregisterListener(this) }

    private fun show(v: View, height: Int) = body.addView(v, LinearLayout.LayoutParams(MATCH_PARENT, look.dp(height)))
    private fun words(s: String, size: Float, color: Int = look.text): TextView = look.label(this, s, size, color, 4).also { it.gravity = Gravity.CENTER; body.addView(it, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = look.dp(10) }) }

    override fun draw() {
        dial = null; bubble = null; big = null; under = null
        when (tool) {
            "compass" -> { dial = Dial360(this, look).also { show(it, 330) }; big = words("", 40f); under = words("Hold the phone flat, away from metal and magnets.", 14f, look.muted) }
            "level" -> {
                bubble = Bubble(this, look).also { show(it, 330) }; big = words("", 40f); under = words("Lay the phone down, or stand it on an edge.", 14f, look.muted)
                button("Set this as level") { store.levelX = (rawX * 100).toInt(); store.levelY = (rawY * 100).toInt(); say("Measured from here now") }
                if (store.levelX != 0 || store.levelY != 0) { group(); row("Back to the phone's own level") { store.levelX = 0; store.levelY = 0; redraw() } }
            }
            "ruler" -> { show(Ruler(this, look), 560); note("Centimetres on the left, inches on the right. Check it once against a real ruler: phones don't always know their exact screen size.") }
            "coin" -> { big = words("", 56f); under = words("", 16f, look.muted); button("Flip again") { flip() }; if (first) flip() else coin() }
            "dice" -> { big = words("", 56f); under = words("", 16f, look.muted); button("Roll again") { roll() }
                group(); choice("Number of dice", null, (1..6).map { it to "$it" }, count()) { intent.putExtra("count", it); roll() }
                choice("Sides", null, (listOf(4, 6, 8, 10, 12, 20, 100) + high(6)).distinct().sorted().map { it to "$it" }, high(6)) { intent.putExtra("high", it); roll() }
                if (first) roll() else dice() }
            "random" -> random()
            "stopwatch" -> { big = words("", 56f); under = words("", 16f, look.muted); button(if (started > 0) "Pause" else if (kept > 0) "Go on" else "Start") { if (started > 0) { kept += SystemClock.elapsedRealtime() - started; started = 0 } else started = SystemClock.elapsedRealtime(); redraw() }
                if (started == 0L && kept > 0) { group(); row("Back to zero") { kept = 0; redraw() } }; tick() }
        }
        first = false
    }

    // ---- Chance --------------------------------------------------------------------------------

    private fun count() = intent.getIntExtra("count", 1)
    private fun high(d: Int) = intent.getIntExtra("high", d)
    private var heads = 0
    private var tails = 0
    private var side = true
    private var rolled = emptyList<Int>()

    /** A turn or two before the result shows. */
    private fun spin(then: () -> Unit) { val v = big ?: return then(); v.animate().cancel(); v.rotationY = 0f; v.animate().rotationY(1080f).setDuration(600).withEndAction { v.rotationY = 0f; then() }.start() }

    private fun flip() { side = Random.nextBoolean(); if (side) heads++ else tails++; under?.text = ""; spin { coin() } }
    private fun coin() { big?.text = if (side) "Heads" else "Tails"; under?.text = "Heads $heads, tails $tails" }

    private fun roll() { rolled = List(count()) { Random.nextInt(1, high(6) + 1) }; under?.text = ""; spin { dice() } }
    private fun dice() { big?.text = "${rolled.sum()}"; under?.text = if (rolled.size > 1) rolled.joinToString(" + ") else "" }

    private fun random() {
        big = words("", 56f)
        val from = input("From", "${intent.getIntExtra("low", 1)}", 0).apply { inputType = 2 or 4096 }
        val to = input("To", "${high(100)}", 0).apply { inputType = 2 or 4096 }
        fun pick() {
            val a = from.text.toString().toIntOrNull()
            val b = to.text.toString().toIntOrNull()
            if (a == null || b == null) return say("Fill in two whole numbers")
            val low = minOf(a, b); val top = maxOf(a, b)
            intent.putExtra("low", low).putExtra("high", top)
            spin { big?.text = "${Random.nextLong(low.toLong(), top + 1L)}" }
        }
        for (e: EditText in listOf(from, to)) { e.setTextColor(look.text); body.addView(e, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = look.dp(10) }) }
        button("Pick") { pick() }
        if (first) pick()
    }

    private fun tick() {
        val t = big ?: return
        val ms = kept + if (started > 0) SystemClock.elapsedRealtime() - started else 0
        t.text = (if (ms >= 3_600_000) "${ms / 3_600_000}:" else "") + "%02d:%02d.%d".format(ms / 60_000 % 60, ms / 1000 % 60, ms / 100 % 10)
        if (started > 0 && !isDestroyed && hasWindowFocus()) t.postDelayed({ if (big === t) tick() }, 60)
    }

    override fun onWindowFocusChanged(has: Boolean) { super.onWindowFocusChanged(has); if (has && tool == "stopwatch") tick() }

    // ---- Sensors -------------------------------------------------------------------------------

    private var rawX = 0.0
    private var rawY = 0.0
    private var east = 0.0
    private var north = 0.0
    private val turned = FloatArray(9)
    private val angles = FloatArray(3)

    override fun onSensorChanged(e: SensorEvent) {
        if (tool == "compass") {
            SensorManager.getRotationMatrixFromVector(turned, e.values)
            SensorManager.getOrientation(turned, angles)
            val a = angles[0].toDouble()
            east += (sin(a) - east) * .2; north += (cos(a) - north) * .2 // smooths the needle, also where 359 turns into 0
            val d = Math.toDegrees(kotlin.math.atan2(east, north))
            dial?.point(d.toFloat())
            big?.text = Tilt.heading(d)
            if (e.accuracy in 0..1) under?.text = "Not accurate yet. Move the phone in a figure eight."
        } else {
            val t = Tilt.of(e.values[0].toDouble(), e.values[1].toDouble(), e.values[2].toDouble())
            if (t.flat) { rawX += (t.across - rawX) * .3; rawY += (t.along - rawY) * .3 }
            val x = if (t.flat) rawX - store.levelX / 100.0 else t.across
            val y = if (t.flat) rawY - store.levelY / 100.0 else 0.0
            bubble?.set(t.flat, x.toFloat(), y.toFloat(), t.turn.toFloat())
            big?.text = if (t.flat) "%.1f\u00b0  %.1f\u00b0".format(kotlin.math.abs(x), kotlin.math.abs(y)) else "%.1f\u00b0".format(kotlin.math.abs(x))
        }
    }

    override fun onAccuracyChanged(s: Sensor, a: Int) { if (tool == "compass" && a >= 2) under?.text = "Hold the phone flat, away from metal and magnets." }

    companion object {
        // Keeps counting when you leave the screen.
        private var started = 0L
        private var kept = 0L
    }
}

/** The compass rose. North turns, the mark at the top stays. */
@SuppressLint("ViewConstructor")
private class Dial360(c: Context, val look: Look) : View(c) {
    private var at = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun point(d: Float) { at = d; invalidate() }
    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y) - look.dp(16)
        p.color = look.accent; p.style = Paint.Style.FILL
        c.drawPath(Path().apply { moveTo(x, y - r - look.dp(2)); lineTo(x - look.dp(8), y - r - look.dp(14)); lineTo(x + look.dp(8), y - r - look.dp(14)); close() }, p)
        c.save(); c.rotate(-at, x, y)
        p.strokeWidth = look.dp(2).toFloat(); p.textAlign = Paint.Align.CENTER
        for (n in 0 until 72) { val main = n % 18 == 0; p.color = if (main) look.text else look.muted; c.drawLine(x, y - r, x, y - r + look.dp(if (main) 16 else if (n % 6 == 0) 12 else 6), p); c.rotate(5f, x, y) }
        p.textSize = look.dp(26).toFloat()
        for (s in listOf("N", "E", "S", "W")) { p.color = if (s == "N") look.accent else look.text; c.drawText(s, x, y - r + look.dp(46), p); c.rotate(90f, x, y) }
        p.color = look.accent
        c.drawPath(Path().apply { moveTo(x, y - r * .55f); lineTo(x - look.dp(11), y); lineTo(x + look.dp(11), y); close() }, p)
        p.color = look.muted
        c.drawPath(Path().apply { moveTo(x, y + r * .55f); lineTo(x - look.dp(11), y); lineTo(x + look.dp(11), y); close() }, p)
        c.restore()
    }
}

/** A round bubble when the phone lies down, a horizon when it stands. */
@SuppressLint("ViewConstructor")
private class Bubble(c: Context, val look: Look) : View(c) {
    private var flat = true
    private var ax = 0f
    private var ay = 0f
    private var turn = 0f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    fun set(f: Boolean, x: Float, y: Float, t: Float) { flat = f; ax = x; ay = y; turn = t; invalidate() }
    override fun onDraw(c: Canvas) {
        val x = width / 2f; val y = height / 2f; val r = minOf(x, y) - look.dp(12)
        val good = kotlin.math.abs(ax) < .5f && kotlin.math.abs(ay) < .5f
        p.style = Paint.Style.FILL; p.color = look.raised; c.drawCircle(x, y, r, p)
        val main = if (good) look.accent else look.text
        if (flat) {
            // The bubble goes to the side that is up. Ten degrees reaches the rim.
            val room = r - look.dp(28)
            var dx = ax / 10f * room; var dy = -ay / 10f * room
            val far = kotlin.math.hypot(dx, dy); if (far > room) { dx *= room / far; dy *= room / far }
            p.color = main; c.drawCircle(x + dx, y + dy, look.dp(26).toFloat(), p)
            p.style = Paint.Style.STROKE; p.strokeWidth = look.dp(2).toFloat(); p.color = look.muted; c.drawCircle(x, y, look.dp(30).toFloat(), p)
        } else {
            p.style = Paint.Style.STROKE; p.strokeWidth = look.dp(2).toFloat(); p.color = look.muted
            c.drawLine(x - r, y, x + r, y, p); c.drawLine(x, y - r, x, y + r, p)
            c.save(); c.rotate(turn, x, y); p.strokeWidth = look.dp(5).toFloat(); p.color = main; c.drawLine(x - r, y, x + r, y, p); c.restore()
        }
    }
}

@SuppressLint("ViewConstructor")
private class Ruler(c: Context, val look: Look) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        val dpi = resources.displayMetrics.ydpi
        p.strokeWidth = look.dp(1).toFloat(); p.textSize = look.dp(16).toFloat(); p.color = look.text
        val mm = dpi / 25.4f
        val top = look.dp(8).toFloat()
        var n = 0
        p.textAlign = Paint.Align.LEFT
        while (top + n * mm < height) { val y = top + n * mm; val w = look.dp(if (n % 10 == 0) 44 else if (n % 5 == 0) 30 else 18); c.drawLine(0f, y, w.toFloat(), y, p); if (n % 10 == 0) c.drawText("${n / 10}", w + look.dp(6).toFloat(), y + look.dp(6), p); n++ }
        n = 0
        p.textAlign = Paint.Align.RIGHT
        while (top + n * dpi / 16 < height) { val y = top + n * dpi / 16; val w = look.dp(if (n % 16 == 0) 44 else if (n % 8 == 0) 32 else if (n % 4 == 0) 24 else 14); c.drawLine(width - w.toFloat(), y, width.toFloat(), y, p); if (n % 16 == 0) c.drawText("${n / 16}", width - w - look.dp(6).toFloat(), y + look.dp(6), p); n++ }
    }
}
