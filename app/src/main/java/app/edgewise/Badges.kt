package app.edgewise

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telecom.TelecomManager
import android.util.Log

/** How many notifications each app, and each chat, has waiting. Only counts are kept, never the text. */
object Badges {
    private var counts: Map<String, Int> = emptyMap()
    var on = false
    /** False only when notification access is on and no missed-call or phone notification is showing. */
    var callNotice = true

    fun update(app: App, now: Map<String, Int>, calls: Boolean = true) {
        if (now == counts && calls == callNotice) return
        counts = now
        callNotice = calls
        app.index.touch()
    }

    val phoneApps = setOf("com.android.server.telecom", "com.android.phone", "com.samsung.android.dialer", "com.samsung.android.incallui", "com.google.android.dialer")

    fun dialer(c: Context): String? = try { (c.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).defaultDialerPackage } catch (e: Exception) { null }

    fun of(app: App, i: Item): Int {
        if (!app.store.badges) return 0
        return when (i.kind) {
            Kind.APP -> {
                val n = counts["${i.pkg}${i.key.substring(i.key.lastIndexOf('#'))}"] ?: 0
                // Missed calls come from the call log as well, so they show without notification access.
                if (i.pkg == app.index.dialer && i.user == android.os.Process.myUserHandle() && callNotice) maxOf(n, app.index.missedCount) else n
            }
            Kind.SHORTCUT -> counts[i.key] ?: 0
            else -> 0
        }
    }

    fun allowed(c: Context): Boolean = (android.provider.Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners") ?: "")
        .split(':').any { ComponentName.unflattenFromString(it)?.packageName == c.packageName }
}

class BadgeService : NotificationListenerService() {
    private val main = Handler(Looper.getMainLooper())
    private val count = Runnable { recount() }

    override fun onListenerConnected() { Badges.on = true; later() }
    override fun onListenerDisconnected() { Badges.on = false; main.post { Badges.update(edgewise, emptyMap(), true) } }
    // Music, downloads and navigation update their notification all the time and never count, so they don't wake anything here.
    override fun onNotificationPosted(s: StatusBarNotification) { if (s.isClearable) later() }
    override fun onNotificationRemoved(s: StatusBarNotification) { if (s.isClearable) later() }

    /** Almost at once while the panel is open. Otherwise wait for a burst to end. */
    private fun later() { main.removeCallbacks(count); main.postDelayed(count, if (edgewise.index.onChange != null) 200 else 1500) }

    private fun recount() {
        val all = try { activeNotifications } catch (e: Exception) { Log.w("Edgewise", "Notifications not readable", e); null } ?: return
        val users = getSystemService(Context.USER_SERVICE) as UserManager
        val dialer = Badges.dialer(this)
        val ranks = try { currentRanking } catch (e: Exception) { null }
        val rank = Ranking()
        val out = HashMap<String, Int>()
        val summaries = HashSet<String>()
        var calls = false
        for (s in all) {
            val n = s.notification
            if (!s.isClearable || s.packageName == packageName) continue
            // Leans towards showing: any notification from the phone side keeps missed calls on the panel.
            if (n.category == "missed_call" || s.packageName == dialer || s.packageName in Badges.phoneApps) calls = true
            if (ranks != null && ranks.getRanking(s.key, rank) && !rank.canShowBadge()) continue
            val tail = "#${users.getSerialNumberForUser(s.user)}"
            // On many phones the system, not the dialler, posts the missed call.
            val pkg = if (n.category == "missed_call" && dialer != null) dialer else s.packageName
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) { summaries += pkg + tail; continue }
            out[pkg + tail] = (out[pkg + tail] ?: 0) + 1
            val chat = n.shortcutId
            if (chat != null) { val k = "sc:${s.packageName}/$chat$tail"; out[k] = (out[k] ?: 0) + 1 }
        }
        for (k in summaries) if (k !in out) out[k] = 1
        Badges.update(edgewise, out, calls)
    }
}
