package app.edgewise

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Environment

/** A recent screenshot, as the clipboard list shows it. */
class Shot(val uri: Uri, val id: String, val at: Long, val pinned: Boolean)

/** What the clipboard list holds besides copied text: screenshots, read from the phone's pictures. */
object Clipboard {
    const val DAYS = 2
    const val MOST = 8
    private const val IMAGES = "content://media/external/images/media"

    /** Pinned screenshots, then the newest ones of the last two days that weren't removed or cleared. */
    fun shots(c: Context, st: Store, now: Long = System.currentTimeMillis()): List<Shot> {
        if (!st.clipShots || !Environment.isExternalStorageManager()) return emptyList()
        val pinned = st.shotsPinned.toSet()
        val gone = st.shotsGone
        val since = maxOf(now - DAYS * 86_400_000L, st.shotsClearedAt)
        val out = ArrayList<Shot>()
        try {
            c.contentResolver.query(Uri.parse(IMAGES), arrayOf("_id", "date_added", "relative_path"),
                "relative_path LIKE ?", arrayOf("%Screenshots%"), "date_added DESC")?.use { k ->
                var loose = 0
                var found = 0
                while (k.moveToNext()) {
                    val id = k.getString(0) ?: continue
                    val at = k.getLong(1) * 1000
                    if (id in pinned) { found++; out += Shot(Uri.parse("$IMAGES/$id"), id, at, true) }
                    else if (loose < MOST && at >= since && id !in gone) { loose++; out += Shot(Uri.parse("$IMAGES/$id"), id, at, false) }
                    else if (at < since && found >= pinned.size) break // newest first, so nothing more to show
                }
            }
        } catch (e: RuntimeException) {
            android.util.Log.w("Edgewise", "Screenshots not readable", e)
        }
        return out.sortedByDescending { it.pinned }
    }

    /** The latest screenshot, however old. */
    fun newest(c: Context): Uri? = try {
        c.contentResolver.query(Uri.parse(IMAGES), arrayOf("_id"), "relative_path LIKE ?", arrayOf("%Screenshots%"), "date_added DESC")?.use { if (it.moveToFirst()) Uri.parse("$IMAGES/${it.getString(0)}") else null }
    } catch (e: RuntimeException) {
        null
    }

    /** A square, centred piece of the picture, small enough for a list. */
    fun thumb(c: Context, uri: Uri, px: Int): Drawable? {
        val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) } ?: return null
        var step = 1
        while (size.outWidth / (step * 2) >= px && size.outHeight / (step * 2) >= px) step *= 2
        val b = c.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = step }) } ?: return null
        val side = minOf(b.width, b.height)
        if (side <= 0) return null
        val square = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        return BitmapDrawable(c.resources, Bitmap.createScaledBitmap(square, px, px, true))
    }

    fun copyText(c: Context, text: String) = manager(c).setPrimaryClip(ClipData.newPlainText(Index.OWN_CLIP, text))
    fun copyPicture(c: Context, uri: Uri) = manager(c).setPrimaryClip(ClipData.newUri(c.contentResolver, Index.OWN_CLIP, uri))

    /** Empties the phone's clipboard as well, where Android allows it. */
    fun clearPhone(c: Context) = try { manager(c).clearPrimaryClip() } catch (e: Throwable) { android.util.Log.w("Edgewise", "Clipboard not cleared", e) }

    private fun manager(c: Context) = c.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    /** "Just now", "5 min ago", "3 h ago", "yesterday", "4 days ago". */
    fun ago(at: Long, now: Long = System.currentTimeMillis()): String {
        val m = (now - at) / 60_000
        return when {
            m < 1 -> "Just now"
            m < 60 -> "$m min ago"
            m < 24 * 60 -> "${m / 60} h ago"
            m < 48 * 60 -> "Yesterday"
            else -> "${m / 1440} days ago"
        }
    }
}
