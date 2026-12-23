package app.edgewise

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** Keeps the thin swipe bars on the screen edges. */
class EdgeService : Service() {
    private val bars = ArrayList<Bar>()
    private lateinit var wm: WindowManager

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        live = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel("edge", "Edge bar is on", NotificationManager.IMPORTANCE_MIN)
        ch.setShowBadge(false)
        nm.createNotificationChannel(ch)
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val pause = PendingIntent.getService(this, 2, Intent(this, EdgeService::class.java).setAction(PAUSE), PendingIntent.FLAG_IMMUTABLE)
        startForeground(1, Notification.Builder(this, "edge").setSmallIcon(R.drawable.ic_search)
            .setContentTitle("Edge bar is on").setContentText("Tap to change it").setContentIntent(open)
            .addAction(Notification.Action.Builder(null, "Hide for a minute", pause).build()).build())
        // The bar drawn through accessibility would also show on the lock screen, so it waits for the unlock.
        val f = android.content.IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON); addAction(Intent.ACTION_USER_PRESENT) }
        registerReceiver(screen, f) // system broadcasts only, so no exported flag is needed
    }

    private val screen = object : BroadcastReceiver() { override fun onReceive(c: Context, i: Intent) { place() } }
    private val main = Handler(Looper.getMainLooper())
    private val back = Runnable { pausedUntil = 0L; place() }
    private var pausedUntil = 0L

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (!edgewise.store.edgeOn || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (i?.action == PAUSE) { pausedUntil = System.currentTimeMillis() + 60_000; main.removeCallbacks(back); main.postDelayed(back, 60_000) }
        place()
        return START_STICKY
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        place()
    }

    override fun onDestroy() {
        remove()
        status = "Off"
        main.removeCallbacks(back)
        main.removeCallbacks(unlocked)
        try { unregisterReceiver(screen) } catch (e: IllegalArgumentException) { }
        if (live === this) live = null
        super.onDestroy()
    }

    private fun remove() {
        bars.forEach { try { it.via.removeViewImmediate(it) } catch (e: Exception) { } }
        bars.clear()
    }

    private fun place() {
        remove()
        val s = edgewise.store
        if (!s.edgeOn) return
        if (s.hideLandscape && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) return
        if (System.currentTimeMillis() < pausedUntil) { status = "Hidden for a minute"; return }
        main.removeCallbacks(unlocked)
        if (trusted() != null && (getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager).isKeyguardLocked) {
            // Look again shortly too, in case the phone doesn't announce the unlock.
            status = "Waiting for you to unlock"
            if ((getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive) main.postDelayed(unlocked, 2000)
            return
        }
        if (s.left) add(true)
        if (s.right) add(false)
    }

    private val unlocked = Runnable { place() }
    /** Set when drawing through Edgewise gestures didn't work; then the bar uses Edgewise's own window until the service restarts. */
    private var trustFailed = false

    private fun fallBack(why: String, e: Throwable? = null) {
        Log.w("Edgewise", "Bar through accessibility failed: $why", e)
        trustFailed = true
        failure = why
        place()
    }

    /**
     * Apps such as Chrome refuse taps on their permission questions while another app's window is on screen.
     * A window from the accessibility service counts as trusted, so with it the bar no longer gets in the way.
     */
    private fun trusted(): ReachService? = if (edgewise.store.trustedBar && !trustFailed) ReachService.service else null

    private fun add(left: Boolean) {
        val s = edgewise.store
        val reach = trusted()
        val via = (reach?.getSystemService(Context.WINDOW_SERVICE) as? WindowManager) ?: wm
        val look = Look(this)
        val h = look.dp(s.heightDp)
        val lp = WindowManager.LayoutParams(
            maxOf(look.dp(maxOf(s.touchDp, s.barDp + s.gapDp)), if (s.overBack) minOf(backZone(left) + look.dp(6), look.dp(48)) else 0), h,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, // set again below once it is known whose window this is
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        lp.type = if (reach != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        lp.gravity = Gravity.TOP or (if (left) Gravity.LEFT else Gravity.RIGHT)
        lp.y = (room(h) * (if (left) s.posL else s.posR) / 100f).toInt()
        lp.layoutInDisplayCutoutMode = 3 // always: sit against the physical edge
        lp.setFitInsetsTypes(0) // own the exact edge instead of being pushed in by the system bars
        lp.title = "Edgewise bar"
        val v = Bar(this, left, look, lp)
        v.via = via
        try {
            via.addView(v, lp)
            v.post { v.claimEdge() } // again once attached and measured
            bars += v
            status = if (reach != null) "Drawn through Edgewise gestures" else if (failure != null) "Edgewise's own window, because drawing through Edgewise gestures didn't work ($failure)" else "Edgewise's own window"
            // A window that never appears is as bad as an error: check, and fall back to Edgewise's own window.
            if (reach != null) main.postDelayed({ if (v in bars && (!v.isAttachedToWindow || v.windowVisibility != View.VISIBLE)) fallBack("the window didn't appear") }, 1500)
        } catch (e: Exception) {
            if (reach != null) return fallBack(e.javaClass.simpleName, e)
            status = "Not shown: ${e.javaClass.simpleName}"
            Log.w("Edgewise", "Could not show the bar", e)
        }
    }

    /** How far from the edge Android listens for the back swipe on this phone. A finger that lands outside our bar but inside this zone goes back. */
    private fun backZone(left: Boolean): Int = try {
        val i = wm.currentWindowMetrics.windowInsets.getInsets(android.view.WindowInsets.Type.systemGestures())
        if (left) i.left else i.right
    } catch (e: Exception) {
        Look(this).dp(30)
    }

    private fun room(h: Int) = (resources.displayMetrics.heightPixels - h).coerceAtLeast(1)

    @SuppressLint("ViewConstructor")
    private class Bar(val svc: EdgeService, val left: Boolean, val look: Look, val lp: WindowManager.LayoutParams) : View(svc) {
        /** The window manager that holds this bar: Edgewise's own, or the accessibility service's. */
        lateinit var via: WindowManager
        private val store = svc.edgewise.store
        private val main = Handler(Looper.getMainLooper())
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (placing) look.accent else Colours.bar(look, store.barColor)
            alpha = if (placing) 255 else store.opacityPct * 255 / 100
        }
        /** New colour without rebuilding the bar, so it can follow a finger on the colour wheel. */
        fun recolour() { if (!placing) { val a = paint.alpha; paint.color = Colours.bar(look, store.barColor); paint.alpha = a; invalidate() } }
        private val zone = Paint().apply { color = look.fade(look.accent, 25) }
        private var x0 = 0f
        private var y0 = 0f
        private var startY = 0
        private var armed = false
        private var lastTap = 0L
        private val hold = Runnable { fire("hold") }
        private val press = Runnable { if (armed) { armed = false; fire("press") } }

        override fun onLayout(ch: Boolean, l: Int, t: Int, r: Int, b: Int) {
            super.onLayout(ch, l, t, r, b)
            claimEdge()
        }

        /** Ask Android not to treat swipes that start here as "back" (it honours up to 200dp per edge). */
        fun claimEdge() {
            if (width > 0 && height > 0) setSystemGestureExclusionRects(listOf(Rect(0, 0, width, height)))
        }

        override fun onDraw(c: Canvas) {
            if (placing) c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), zone) // shows how far the touch area reaches
            val w = look.dp(store.barDp).toFloat()
            val gap = look.dp(store.gapDp).toFloat()
            val a = if (left) gap else width - gap - w
            c.drawRoundRect(a, 0f, a + w, height.toFloat(), w / 2, w / 2, paint)
        }

        private fun set(dir: String) = store.gesture(dir) != EdgeAction.NONE.name

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (placing) return drag(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x0 = e.rawX; y0 = e.rawY; armed = true; moved = false; reached = 0f
                    // The touch area is wide to catch swipes, but a tap only counts close to the edge, where the bar is.
                    val fromEdge = if (left) e.x else width - e.x
                    onBar = fromEdge <= look.dp(maxOf(24, store.barDp + store.gapDp + 12))
                    if (set("press")) main.postDelayed(press, 450)
                }
                MotionEvent.ACTION_MOVE -> if (armed) {
                    val inward = if (left) e.rawX - x0 else x0 - e.rawX
                    val dy = e.rawY - y0
                    if (hypot(inward, dy) > look.dp(10)) { moved = true; main.removeCallbacks(press) }
                    reached = maxOf(reached, inward)
                    if (hypot(inward, dy) > look.dp(store.swipeDp)) {
                        armed = false
                        val dir = if (abs(dy) <= inward * 0.8f) "in" else if (dy < 0) "up" else "down"
                        if (dir == "in" && set("hold")) { waiting = true; main.postDelayed(hold, 320) } else fire(dir)
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(press)
                    if (waiting) { main.removeCallbacks(hold); fire("in") }
                    else if (armed && !moved && onBar) when {
                        !set("tap2") -> fire("tap")
                        e.eventTime - lastTap < 320 -> { lastTap = 0; main.removeCallbacks(single); fire("tap2") }
                        else -> { lastTap = e.eventTime; main.postDelayed(single, 330) }
                    }
                    else if (armed && reached > look.dp(10)) fire("in") // a quick flick that was let go early
                    armed = false
                }
                MotionEvent.ACTION_CANCEL -> {
                    // The home screen or the system took the touch over halfway. The finger started on the bar, so finish what it meant.
                    val meant = waiting || armed && reached > look.dp(10)
                    main.removeCallbacks(press); main.removeCallbacks(hold); armed = false; waiting = false
                    if (meant) fire("in")
                }
            }
            return true
        }

        private var waiting = false
        private var moved = false
        private var onBar = false
        private var reached = 0f
        private val single = Runnable { fire("tap") }

        private fun drag(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { y0 = e.rawY; startY = lp.y }
                MotionEvent.ACTION_MOVE -> {
                    lp.y = (startY + e.rawY - y0).roundToInt().coerceIn(0, svc.room(lp.height))
                    try { via.updateViewLayout(this, lp) } catch (x: Exception) { }
                }
                MotionEvent.ACTION_UP -> {
                    val pct = (lp.y * 100f / svc.room(lp.height)).roundToInt()
                    if (left) store.posL = pct else store.posR = pct
                }
            }
            return true
        }

        private fun fire(dir: String) {
            waiting = false
            val a = store.gesture(dir)
            if (a == EdgeAction.NONE.name) return
            if (store.haptics) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            svc.edgewise.act(a, left)
        }
    }

    companion object {
        private var live: EdgeService? = null
        const val PAUSE = "app.edgewise.PAUSE"

        /** The accessibility service came or went: draw the bar again through the right window manager. */
        fun reachChanged() { Handler(Looper.getMainLooper()).post { live?.let { it.trustFailed = false; it.place() } } }

        /** How the bar is shown right now, for the Bar settings page. */
        var status = "Off"
        private var failure: String? = null

        /** While true, the bars are highlighted and can be dragged up and down instead of swiped. */
        var placing = false
            set(v) { if (field != v) { field = v; live?.place() } }

        /** Takes the bars away, does [then], and puts them back a moment later. */
        fun hideBriefly(then: () -> Unit) {
            val s = live
            s?.remove()
            val main = Handler(Looper.getMainLooper())
            main.postDelayed({ then() }, if (s == null) 0 else 120)
            if (s != null) main.postDelayed({ if (live === s) s.place() }, 1500)
        }

        fun recolour() { live?.bars?.forEach { it.recolour() } }

        fun sync(ctx: Context) {
            val running = live
            if (running != null && ctx.edgewise.store.edgeOn && Settings.canDrawOverlays(ctx)) return running.place()
            val i = Intent(ctx, EdgeService::class.java)
            try {
                if (ctx.edgewise.store.edgeOn && Settings.canDrawOverlays(ctx)) ctx.startForegroundService(i) else ctx.stopService(i)
            } catch (e: Exception) {
                Log.w("Edgewise", "Could not start the edge service", e)
            }
        }
    }
}

/** Optional. Presses Back, Home and so on for a gesture. It is not given any screen content or events. */
class ReachService : AccessibilityService() {
    override fun onServiceConnected() { live = this; EdgeService.reachChanged() }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onUnbind(i: Intent?): Boolean { live = null; EdgeService.reachChanged(); return super.onUnbind(i) }

    companion object {
        private var live: ReachService? = null
        val on get() = live != null
        val service get() = live
        fun global(action: Int): Boolean = live?.performGlobalAction(action) ?: false
        fun act(a: EdgeAction): Boolean = live?.performGlobalAction(when (a) {
            EdgeAction.BACK -> 1; EdgeAction.HOME -> 2; EdgeAction.RECENTS -> 3; EdgeAction.NOTIFICATIONS -> 4; EdgeAction.QUICK_SETTINGS -> 5
            EdgeAction.LOCK -> 8; else -> 9 // 9: screenshot
        }) ?: false
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        EdgeService.sync(c)
        Reminders.scheduleAll(c.edgewise)
    }
}
