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

/** Google offers no public way to open Lens' camera from another app, so there are several routes through the Google app and the user can pick. */
object Lens {
    const val GOOGLE = "com.google.android.googlequicksearchbox"
    private const val APP = "com.google.ar.lens"

    class Way(val id: String, val label: String, val detail: String)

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

    /** Best first. */
    fun ways(c: Context): List<Way> {
        val out = ArrayList<Way>()
        shortcut(c)?.let { out += Way("shortcut", "Google app: ${it.title}", "The Google app's own shortcut") }
        if (widgets(c).isNotEmpty() && !c.edgewise.store.lensNoWidget) out += Way("widget", "Google app: Lens button", "Opens the Lens camera, as the Google search bar does")
        try {
            c.packageManager.getPackageInfo(GOOGLE, PackageManager.GET_ACTIVITIES).activities?.filter { it.exported && it.enabled && it.permission == null && it.name.contains("lens", true) }
                ?.sortedBy { if (isDirect(it.name)) 0 else if (it.name.contains("DirectLens")) 1 else 2 }?.forEach {
                    if (isDirect(it.name)) out.add(0, Way("screen:${it.name}", "Google app: Lens", "Opens the Lens camera directly"))
                    else out += Way("screen:${it.name}", "Google app: " + it.name.substringAfterLast('.'), "May open Lens directly. Try it.")
                }
        } catch (e: PackageManager.NameNotFoundException) { }
        if (receiver(c) != null) {
            out += Way("camera", "Google app: take a photo", "Your camera opens, then Lens searches the photo")
            out += Way("photo", "Google app: choose a photo", "Lens searches a picture you already have")
        }
        if (installed(c, APP)) out += Way("app", "Separate Lens app", "Opens the Lens camera")
        return out
    }

    /** The screen in the Google app that opens the Lens camera and that other apps may start. */
    private fun isDirect(name: String) = name.endsWith(".DirectLensYoutubeActivity")

    fun current(c: Context): Way? {
        val w = ways(c)
        val st = c.edgewise.store
        val direct = w.firstOrNull { it.id.startsWith("screen:") && isDirect(it.id) }
        if (direct != null && !st.lensDirect) { st.lensDirect = true; st.lensRoute = direct.id }
        return w.firstOrNull { it.id == st.lensRoute } ?: direct ?: w.firstOrNull { !it.id.startsWith("screen:") } ?: w.firstOrNull()
    }

    fun open(c: Context, way: Way?) {
        if (way?.id == "shortcut") { shortcut(c)?.let { c.edgewise.run(it, c) }; return }
        val i = when {
            way == null -> Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$GOOGLE"))
            way.id == "app" -> c.packageManager.getLaunchIntentForPackage(APP) ?: Intent(Intent.ACTION_MAIN).setClassName(APP, "com.google.vr.apps.ornament.app.lens.LensLauncherActivity")
            way.id.startsWith("screen:") -> Intent(Intent.ACTION_MAIN).setClassName(GOOGLE, way.id.removePrefix("screen:"))
            else -> Intent(c, LensActivity::class.java).putExtra("way", way.id)
        }
        try {
            c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Log.w("Edgewise", "Lens didn't open", e)
            Toast.makeText(c.applicationContext, "That didn't open Lens. Choose another way in Settings, Google Lens.", Toast.LENGTH_LONG).show()
        }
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
            else { host?.deleteAppWidgetId(store.lensWidget); store.lensWidget = 0; say("Lens needs that permission. You can choose another way in Settings, Google Lens."); finish() }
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
