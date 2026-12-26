package app.edgewise

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ClipData
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import java.io.File

/** Google offers no public way to open Lens' camera from another app. Edgewise uses the Google app's own Lens screen, and other ways in only if that one is missing. */
object Lens {
    const val GOOGLE = "com.google.android.googlequicksearchbox"
    private const val APP = "com.google.ar.lens"

    class Way(val id: String, val label: String)

    /** Something the Lens button can do. */
    class Choice(val id: String, val label: String, val detail: String, val icon: Int)

    val choices = listOf(
        Choice("lens", "Google Lens", "The live Lens camera", R.drawable.ic_lens),
        Choice("snap", "Photo, then Lens", "Take a photo with your own camera and search it", R.drawable.ic_camera),
        Choice("pick", "Picture, then Lens", "Search a picture you already have", R.drawable.ic_image),
        Choice("shot", "Last screenshot", "Search your newest screenshot. Needs all files access.", R.drawable.ic_t_shot),
        Choice("cam", "Camera", "Opens your camera app, without Lens", R.drawable.ic_camera),
        Choice("ask", "Ask each time", "Choose when you press the button", R.drawable.ic_lens))
    val settings = Choice("settings", "Lens settings", "Opens these settings", R.drawable.ic_gear)

    fun choice(id: String) = (choices + settings).firstOrNull { it.id == id } ?: choices[0]
    fun label(id: String) = choice(id).label
    fun icon(id: String) = choice(id).icon

    /** Does what the user chose. [done] runs once nothing more is needed from the screen that asked. */
    fun run(a: Activity, look: Look, id: String, done: () -> Unit) {
        when (id) {
            "ask" -> {
                val list = choices.filter { it.id != "ask" }
                look.pick(a, "Lens", list.map { it.label to it.detail }, -1, null, { n -> a.getDrawable(list[n].icon)?.mutate()?.apply { setTint(look.text) }?.let { android.graphics.drawable.InsetDrawable(it, look.dp(6)) } }) { run(a, look, list[it].id, done) }
                return
            }
            "settings" -> a.startActivity(PageActivity.open(a, "lens"))
            "snap", "pick" -> if (receiver(a) == null) store(a) else a.startActivity(Intent(a, LensActivity::class.java).putExtra("way", if (id == "snap") "camera" else "photo").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "shot" -> {
                val shot = Clipboard.newest(a)
                if (receiver(a) == null) store(a)
                else if (shot != null) send(a, shot, a.contentResolver.getType(shot) ?: "image/png")
                else tell(a, if (android.os.Environment.isExternalStorageManager()) "No screenshot found" else "Turn on all files access under Permissions first")
            }
            "cam" -> try { a.startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { tell(a, "No camera app answered") }
            else -> open(a)
        }
        done()
    }

    private fun tell(c: Context, s: String) = Toast.makeText(c.applicationContext, s, Toast.LENGTH_LONG).show()

    private fun store(c: Context) = try {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$GOOGLE")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { tell(c, "Install or turn on the Google app first") }

    private fun installed(c: Context, pkg: String) = try { c.packageManager.getApplicationInfo(pkg, 0).enabled } catch (e: PackageManager.NameNotFoundException) { false }

    /** Where the Google app accepts a shared picture. */
    private fun receiver(c: Context): ComponentName? = c.packageManager.queryIntentActivities(Intent(Intent.ACTION_SEND).setType("image/jpeg").setPackage(GOOGLE), 0).map { it.activityInfo }
        .filter { it.exported && it.permission == null }.let { l -> l.firstOrNull { it.name.contains("lens", true) } ?: l.firstOrNull() }?.let { ComponentName(it.packageName, it.name) }

    /** The Google app's widgets, the search bar first. */
    fun widgets(c: Context): List<ComponentName> = try {
        AppWidgetManager.getInstance(c).installedProviders.map { it.provider }.filter { it.packageName == GOOGLE }
            .sortedBy { val n = it.className.lowercase(); if (n.endsWith("searchwidgetprovider")) 0 else if (n.contains("search")) 1 else 2 }
    } catch (e: Exception) {
        emptyList()
    }

    private fun shortcut(c: Context) = c.edgewise.index.items.firstOrNull { it.kind == Kind.SHORTCUT && it.pkg == GOOGLE && it.title.contains("lens", true) }

    /** The screen in the Google app that opens the Lens camera and that other apps may start. */
    fun direct(c: Context): Way? = screens(c).firstOrNull { it.id.endsWith(".DirectLensYoutubeActivity") }

    private fun screens(c: Context): List<Way> = try {
        c.packageManager.getPackageInfo(GOOGLE, PackageManager.GET_ACTIVITIES).activities.orEmpty().filter { it.exported && it.enabled && it.permission == null && it.name.contains("lens", true) }
            .sortedBy { if (it.name.contains("DirectLens")) 0 else 1 }.map { Way("screen:${it.name}", it.name.substringAfterLast('.')) }
    } catch (e: PackageManager.NameNotFoundException) { emptyList() }

    /** Ways to the Lens camera, best first. The direct screen always leads; the others only stand in for it. */
    fun ways(c: Context): List<Way> {
        val first = direct(c)
        val out = ArrayList<Way>()
        if (first != null) out += first
        if (shortcut(c) != null) out += Way("shortcut", "The Google app's shortcut")
        if (installed(c, APP)) out += Way("app", "Separate Lens app")
        if (widgets(c).isNotEmpty() && !c.edgewise.store.lensNoWidget) out += Way("widget", "Google search bar's Lens button")
        out += screens(c).filter { it.id != first?.id }
        if (receiver(c) != null) out += Way("camera", "Photo, then Lens")
        return out
    }

    fun ready(c: Context) = ways(c).isNotEmpty()

    /** Opens the Lens camera, and moves on to the next way if the phone refuses one. */
    private fun open(c: Context) {
        for (way in ways(c)) try {
            if (way.id == "shortcut") { c.edgewise.run(shortcut(c) ?: continue, c); return }
            c.startActivity(when {
                way.id == "app" -> c.packageManager.getLaunchIntentForPackage(APP) ?: Intent(Intent.ACTION_MAIN).setClassName(APP, "com.google.vr.apps.ornament.app.lens.LensLauncherActivity")
                way.id.startsWith("screen:") -> Intent(Intent.ACTION_MAIN).setClassName(GOOGLE, way.id.removePrefix("screen:"))
                else -> Intent(c, LensActivity::class.java).putExtra("way", way.id)
            }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: Exception) {
            Log.w("Edgewise", "Lens didn't open through ${way.id}", e)
        }
        store(c)
    }

    fun send(c: Activity, picture: Uri, type: String) {
        val to = receiver(c)
        if (to == null) { Toast.makeText(c.applicationContext, "The Google app no longer accepts pictures", Toast.LENGTH_LONG).show(); return }
        val i = Intent(Intent.ACTION_SEND).setType(type).setComponent(to).putExtra(Intent.EXTRA_STREAM, picture)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        i.clipData = ClipData.newRawUri("", picture)
        try { c.startActivity(i) } catch (e: Exception) { Toast.makeText(c.applicationContext, "The Google app refused the picture", Toast.LENGTH_LONG).show() }
    }
}

/** Presses the Lens button on a hidden Google widget, or takes or picks a picture and passes it to Lens. It shows nothing itself. */
class LensActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private var host: AppWidgetHost? = null

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b != null) return // rebuilt while another screen was open; its answer still arrives below
        start(intent.getStringExtra("way") ?: "camera")
    }

    private fun start(way: String) {
        try {
            when (way) {
                "widget" -> widget()
                "photo" -> startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICK)
                else -> {
                    PhotoProvider.file(this).apply { parentFile?.mkdirs(); delete() }
                    val i = Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, PhotoProvider.uri(this)).addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    i.clipData = ClipData.newRawUri("", PhotoProvider.uri(this))
                    startActivityForResult(i, CAMERA)
                }
            }
        } catch (e: Exception) {
            Log.w("Edgewise", "Lens route $way failed", e)
            if (way == "widget") giveUp() else { say("No camera or photo app answered"); finish() }
        }
    }

    private fun say(s: String) = Toast.makeText(applicationContext, s, Toast.LENGTH_LONG).show()

    private fun widget() {
        val store = edgewise.store
        val m = AppWidgetManager.getInstance(this)
        val h = AppWidgetHost(applicationContext, 71)
        host = h
        if (store.lensWidget != 0 && m.getAppWidgetInfo(store.lensWidget) == null) { h.deleteAppWidgetId(store.lensWidget); store.lensWidget = 0 }
        if (store.lensWidget != 0) return press(h, m, store.lensWidget)
        val provider = Lens.widgets(this).firstOrNull() ?: return giveUp()
        val id = h.allocateAppWidgetId()
        store.lensWidget = id
        if (m.bindAppWidgetIdIfAllowed(id, provider)) press(h, m, id)
        else startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id).putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider), BIND)
    }

    private fun press(h: AppWidgetHost, m: AppWidgetManager, id: Int) {
        val info = m.getAppWidgetInfo(id) ?: return giveUp()
        h.startListening()
        val v = h.createView(this, id, info)
        val d = resources.displayMetrics
        val wide = (d.widthPixels / d.density).toInt() - 16
        @Suppress("DEPRECATION") v.updateAppWidgetSize(Bundle(), wide, 60, wide, 80) // wide enough for the widget to show all its buttons
        v.alpha = 0f
        val frame = FrameLayout(this)
        frame.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, (80 * d.density).toInt()))
        setContentView(frame)
        var tries = 0
        main.postDelayed(object : Runnable {
            override fun run() { // the widget's content can take a moment the first time
                val b = find(v)
                if (b != null && b.performClick()) main.postDelayed({ finish() }, 500)
                else if (++tries < 40) main.postDelayed(this, 100) else giveUp()
            }
        }, 50)
    }

    /** The button named Lens, or the nearest thing around it that can be pressed. */
    private fun find(v: View): View? {
        val named = v.contentDescription?.contains("lens", true) == true ||
            v.id != View.NO_ID && try { v.resources.getResourceEntryName(v.id).contains("lens", true) } catch (e: Exception) { false }
        if (named) {
            var x: View? = v
            while (x != null && x !is android.appwidget.AppWidgetHostView) { if (x.hasOnClickListeners()) return x; x = x.parent as? View }
        }
        if (v is ViewGroup) for (n in 0 until v.childCount) find(v.getChildAt(n))?.let { return it }
        return null
    }

    /** This phone's Google widget has no Lens button: remember that and use the camera route instead. */
    private fun giveUp() {
        val store = edgewise.store
        if (store.lensWidget != 0) { host?.deleteAppWidgetId(store.lensWidget); store.lensWidget = 0 }
        store.lensNoWidget = true
        say("The Google widget has no Lens button here, so take a photo for Lens instead")
        start("camera")
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        val picked = data?.data
        if (code == BIND) {
            val store = edgewise.store
            if (result == RESULT_OK) try { widget() } catch (e: Exception) { Log.w("Edgewise", "Lens widget failed", e); giveUp() }
            else { host?.deleteAppWidgetId(store.lensWidget); store.lensWidget = 0; say("Lens needs that permission"); finish() }
            return
        }
        if (code == CAMERA && PhotoProvider.file(this).length() > 0) Lens.send(this, PhotoProvider.uri(this), "image/jpeg")
        else if (code == PICK && result == RESULT_OK && picked != null) Lens.send(this, picked, contentResolver.getType(picked) ?: "image/*")
        finish()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        try { host?.stopListening() } catch (e: Exception) { }
        super.onDestroy()
    }

    private companion object { const val CAMERA = 1; const val PICK = 2; const val BIND = 3 }
}

/** Serves exactly one file, the last photo taken for Lens, and only to the app it was handed to. */
class PhotoProvider : ContentProvider() {
    override fun onCreate() = true
    override fun getType(u: Uri) = "image/jpeg"

    override fun openFile(u: Uri, mode: String): ParcelFileDescriptor {
        if (u.path != "/lens.jpg") throw java.io.FileNotFoundException()
        return ParcelFileDescriptor.open(file(context!!), ParcelFileDescriptor.parseMode(mode))
    }

    override fun query(u: Uri, columns: Array<String>?, w: String?, a: Array<String>?, o: String?): Cursor {
        val cols = columns ?: arrayOf("_display_name", "_size")
        return MatrixCursor(cols).apply { addRow(cols.map { when (it) { "_display_name" -> "lens.jpg"; "_size" -> file(context!!).length(); else -> null } }) }
    }

    override fun insert(u: Uri, v: ContentValues?): Uri? = null
    override fun update(u: Uri, v: ContentValues?, w: String?, a: Array<String>?) = 0
    override fun delete(u: Uri, w: String?, a: Array<String>?) = 0

    companion object {
        fun file(c: Context) = File(File(c.cacheDir, "lens"), "lens.jpg")
        fun uri(c: Context): Uri = Uri.parse("content://${c.packageName}.photo/lens.jpg")
    }
}
