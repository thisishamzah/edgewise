package app.edgewise

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import java.io.File
import kotlin.system.exitProcess

class App : Application() {
    lateinit var store: Store
        private set
    lateinit var index: Index
        private set
    val crashFile: File get() = File(filesDir, "last-crash.txt")

    private var config = android.content.res.Configuration()

    override fun onConfigurationChanged(c: android.content.res.Configuration) {
        super.onConfigurationChanged(c)
        val what = c.diff(config)
        config = android.content.res.Configuration(c)
        if (what and (0x200 or 0x1000 or Int.MIN_VALUE) != 0) IconLoader.clear() // dark mode, display size or theme; turning the phone keeps the icons
        if (what and 0x4 != 0) index.refresh(true) // language
    }

    override fun onCreate() {
        super.onCreate()
        config = android.content.res.Configuration(resources.configuration)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try {
                crashFile.writeText("Android ${android.os.Build.VERSION.RELEASE}, ${android.os.Build.MODEL}\n" + Log.getStackTraceString(e))
            } catch (ignored: Exception) {
            }
            if (previous != null) previous.uncaughtException(t, e) else exitProcess(1)
        }
        store = Store(this)
        index = Index(this)
        index.refresh()
        Reminders.scheduleAll(this) // a force stop also cancels alarms
    }

    /** Launches an item and remembers the choice. Returns false if the target refused. */
    fun run(item: Item, from: Context, query: String = ""): Boolean = try {
        item.launch(from)
        if (item.kind != Kind.ANSWER && !item.key.startsWith("engine:")) { store.record(item.key, Search.norm(query)); index.learn(item) }
        val q = query.trim()
        if (store.keepRecent && q.length >= 2 && !item.key.startsWith("do:")) store.recent = listOf(q) + store.recent.filter { !it.equals(q, true) }
        true
    } catch (e: Exception) {
        Log.w("Edgewise", "Could not open ${item.key}", e)
        Toast.makeText(this, "Couldn't open ${item.title}", Toast.LENGTH_SHORT).show()
        false
    }

    /** [what] is an [EdgeAction] name or "item:" plus a key. */
    fun act(what: String, leftSide: Boolean) {
        if (what.startsWith("item:")) {
            val i = index[what.removePrefix("item:")]
            if (i != null) run(i, this) else say("That item is no longer there. Choose another in Settings, Gestures.")
            return
        }
        val a = EdgeAction.values().firstOrNull { it.name == what } ?: return
        if (a.reach) {
            if (!ReachService.on) needsReach(a.label)
            else if (a == EdgeAction.SCREENSHOT) EdgeService.hideBriefly { ReachService.act(a) } // keeps the edge bar out of the picture
            else ReachService.act(a)
            return
        }
        when (a) {
            EdgeAction.PANEL -> open(PanelActivity.intent(this, false, leftSide))
            EdgeAction.SEARCH -> open(PanelActivity.intent(this, true, leftSide))
            EdgeAction.NOTE -> open(PanelActivity.intent(this, true, leftSide).putExtra("text", "note "))
            EdgeAction.REMIND -> open(PanelActivity.intent(this, true, leftSide).putExtra("text", "remind me to "))
            EdgeAction.FINDER -> open(index.finderIntent() ?: PanelActivity.intent(this, true, leftSide))
            EdgeAction.FLASHLIGHT -> torch()
            EdgeAction.FIRST_PIN -> {
                val pin = store.pins.mapNotNull { index[it] }.firstOrNull()
                if (pin != null) run(pin, this) else open(PanelActivity.intent(this, false, leftSide))
            }
            else -> Unit
        }
    }

    fun needsReach(what: String) {
        say("Turn on Edgewise under Accessibility to use $what")
        open(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun say(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun open(i: Intent) = try { startActivity(i) } catch (e: Exception) {
        Log.w("Edgewise", "Edge action failed", e)
        say("Couldn't open that")
    }

    private var torchOn = false
    private var torchWatched = false
    private fun torch() = try {
        val cm = getSystemService(Context.CAMERA_SERVICE) as android.hardware.camera2.CameraManager
        val id = cm.cameraIdList.first { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        val flip = { cm.setTorchMode(id, !torchOn) }
        if (torchWatched) flip() else {
            // The first callback reports the current state, so a light switched on elsewhere is switched off, not on.
            torchWatched = true
            var first = true
            cm.registerTorchCallback(object : android.hardware.camera2.CameraManager.TorchCallback() {
                override fun onTorchModeChanged(c: String, on: Boolean) {
                    if (c != id) return
                    torchOn = on
                    if (first) { first = false; try { flip() } catch (e: Exception) { say("The flashlight is in use") } }
                }
            }, Handler(Looper.getMainLooper()))
        }
    } catch (e: Exception) {
        say("The flashlight isn't available right now")
    }

    /** Puts the first pins on our own icon's long-press menu, where launchers and searches can find them. */
    fun publishPins() {
        Handler(Looper.getMainLooper()).post {
            try {
                val sm = getSystemService(ShortcutManager::class.java) ?: return@post
                sm.setDynamicShortcuts(store.pins.mapNotNull { index[it] }.take(4).mapIndexed { n, i ->
                    val go = Intent(this, PanelActivity::class.java).setAction(Intent.ACTION_VIEW).putExtra("run", i.key)
                    ShortcutInfo.Builder(this, i.key).setShortLabel(i.title)
                        .setIcon(Icon.createWithResource(this, R.drawable.ic_pin_round)).setIntent(go).setRank(n).build()
                })
            } catch (e: Exception) {
                Log.w("Edgewise", "Publishing pins failed", e)
            }
        }
    }
}

val Context.edgewise: App get() = applicationContext as App
