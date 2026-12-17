package app.edgewise

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast

/** Asks for permission to record the screen. Android shows its own question every time. */
class RecordActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        if (b != null) return
        if (edgewise.store.recordSound && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) else ask()
    }

    override fun onRequestPermissionsResult(code: Int, perms: Array<String>, results: IntArray) { super.onRequestPermissionsResult(code, perms, results); ask() } // without the microphone it records silently

    private fun ask() = try {
        startActivityForResult((getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).createScreenCaptureIntent(), 1)
    } catch (e: Exception) {
        Toast.makeText(this, "Screen recording isn't available on this phone", Toast.LENGTH_LONG).show()
        finish()
    }

    override fun onActivityResult(code: Int, result: Int, data: Intent?) {
        super.onActivityResult(code, result, data)
        if (result == RESULT_OK && data != null) startForegroundService(Intent(this, RecordService::class.java).putExtra("code", result).putExtra("data", data))
        finish()
    }
}

/** Records the screen into Movies/Edgewise until it is stopped. */
class RecordService : Service() {
    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var screen: VirtualDisplay? = null
    private var file: ParcelFileDescriptor? = null
    private var uri: Uri? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "stop") { end(); return START_NOT_STICKY }
        if (on || i == null) { if (!on) stopSelf(); return START_NOT_STICKY }
        var mic = edgewise.store.recordSound && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel("record", "Screen recorder", 3))
        val stop = PendingIntent.getService(this, 7, Intent(this, RecordService::class.java).setAction("stop"), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val note = Notification.Builder(this, "record").setSmallIcon(R.drawable.ic_t_record).setContentTitle("Recording your screen").setContentText("Tap to stop").setContentIntent(stop).setUsesChronometer(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_t_record), "Stop", stop).build()).build()
        try {
            startForeground(2, note, if (mic) 0x20 or 0x80 else 0x20) // 0x20: screen, 0x80: microphone
        } catch (e: RuntimeException) { // Android may refuse the microphone to an app that is no longer in front
            Log.w("Edgewise", "Recording without sound", e)
            mic = false
            startForeground(2, note, 0x20)
        }
        val sound = mic
        @Suppress("DEPRECATION") val data = i.getParcelableExtra<Intent>("data")
        val code = i.getIntExtra("code", 0)
        on = true
        edgewise.index.refreshTools()
        main.postDelayed({ if (on) begin(code, data, sound) }, 700) // lets Android's question and the panel disappear first
        return START_NOT_STICKY
    }

    private fun begin(code: Int, data: Intent?, mic: Boolean) = try {
        val p = (getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager).getMediaProjection(code, data!!)!!
        projection = p
        p.registerCallback(object : MediaProjection.Callback() { override fun onStop() = end() }, main)
        val m = android.util.DisplayMetrics().also { @Suppress("DEPRECATION") (getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay.getRealMetrics(it) }
        // Full detail up to 1080 wide is plenty, and every encoder wants even numbers.
        val scale = minOf(1.0, 1080.0 / minOf(m.widthPixels, m.heightPixels))
        val w = (m.widthPixels * scale).toInt() / 2 * 2
        val h = (m.heightPixels * scale).toInt() / 2 * 2
        val name = "Screen " + java.text.SimpleDateFormat("yyyy-MM-dd HH.mm.ss", java.util.Locale.ENGLISH).format(java.util.Date()) + ".mp4"
        uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, ContentValues().apply { put("_display_name", name); put("mime_type", "video/mp4"); put("relative_path", "Movies/Edgewise"); put("is_pending", 1) })
        val f = contentResolver.openFileDescriptor(uri!!, "rw")!!
        file = f
        @Suppress("DEPRECATION") val r = MediaRecorder()
        recorder = r
        if (mic) r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        r.setVideoSize(w, h)
        r.setVideoFrameRate(30)
        r.setVideoEncodingBitRate(w * h * 4)
        if (mic) { r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC); r.setAudioSamplingRate(44100); r.setAudioEncodingBitRate(128_000) }
        r.setOutputFile(f.fileDescriptor)
        r.prepare()
        screen = p.createVirtualDisplay("Edgewise", w, h, m.densityDpi, 16, r.surface, null, null) // 16: mirror the screen
        r.start()
    } catch (e: Exception) {
        Log.w("Edgewise", "Recording didn't start", e)
        Toast.makeText(this, "Couldn't start recording", Toast.LENGTH_LONG).show()
        end(failed = true)
    }

    private fun end(failed: Boolean = false) {
        if (!on) { stopSelf(); return }
        on = false
        var ok = !failed && recorder != null
        try { if (ok) recorder?.stop() } catch (e: RuntimeException) { ok = false } // stopped before there was a picture
        recorder?.release(); recorder = null
        screen?.release(); screen = null
        projection?.stop(); projection = null
        try { file?.close() } catch (e: java.io.IOException) { }
        file = null
        val u = uri
        uri = null
        if (u != null) try {
            if (ok) { contentResolver.update(u, ContentValues().apply { put("is_pending", 0) }, null, null); saved(u) } else contentResolver.delete(u, null, null)
        } catch (e: Exception) { Log.w("Edgewise", "Recording not finished", e) }
        @Suppress("DEPRECATION") stopForeground(true)
        stopSelf()
        edgewise.index.refreshTools()
    }

    private fun saved(u: Uri) {
        Toast.makeText(this, "Saved in Movies, Edgewise", Toast.LENGTH_LONG).show()
        val play = PendingIntent.getActivity(this, 8, Intent(Intent.ACTION_VIEW).setDataAndType(u, "video/mp4").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(3, Notification.Builder(this, "record").setSmallIcon(R.drawable.ic_t_record).setContentTitle("Screen recording saved").setContentText("Tap to play").setContentIntent(play).setAutoCancel(true).build())
    }

    override fun onDestroy() { if (on) end(); super.onDestroy() }

    companion object {
        var on = false
            private set

        fun stop(c: Context) { c.startService(Intent(c, RecordService::class.java).setAction("stop")) }
    }
}
