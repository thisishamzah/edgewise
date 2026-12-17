package app.edgewise

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.util.Log

object Reminders {
    const val PERMISSION = "android.permission.POST_NOTIFICATIONS"

    private fun nm(c: Context) = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private fun am(c: Context) = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    fun allowed(c: Context): Boolean = nm(c).areNotificationsEnabled()

    fun add(app: App, text: String, at: Long, repeat: String = "") {
        schedule(app, app.store.newReminder(text, at, repeat))
        app.index.refreshNotes()
    }

    fun remove(app: App, id: Int) {
        app.store.reminders = app.store.reminders.filter { it.id != id }
        am(app).cancel(alarm(app, id))
        app.index.refreshNotes()
    }

    /** Alarms don't survive a restart or update. Anything missed while the phone was off fires right away. */
    fun scheduleAll(app: App) = app.store.reminders.forEach { schedule(app, it) }

    private fun alarm(c: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(c, id,
        Intent(c, ReminderReceiver::class.java).setAction("fire").putExtra("id", id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun schedule(c: Context, r: Reminder) {
        val go = alarm(c, r.id)
        try {
            if (am(c).canScheduleExactAlarms()) am(c).setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, go)
            else am(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, go)
        } catch (e: SecurityException) {
            Log.w("Edgewise", "Exact alarm refused", e)
            am(c).setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.at, go)
        }
    }

    fun notify(c: Context, r: Reminder) {
        val ch = NotificationChannel("reminders", "Reminders", 4) // 4: high importance
        nm(c).createNotificationChannel(ch)
        val later = PendingIntent.getBroadcast(c, r.id, Intent(c, ReminderReceiver::class.java).setAction("later").putExtra("id", r.id).putExtra("text", r.text),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(c, 4, PanelActivity.intent(c, false, false), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm(c).notify(1000 + r.id, Notification.Builder(c, "reminders").setSmallIcon(R.drawable.ic_alarm).setContentTitle(r.text)
            .setContentText("Reminder").setContentIntent(open).setAutoCancel(true).setWhen(r.at).setShowWhen(true)
            .addAction(Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_alarm), "In 1 hour", later).build()).build())
    }

    fun clearNotification(c: Context, id: Int) = nm(c).cancel(1000 + id)
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val app = c.edgewise
        val id = i.getIntExtra("id", -1)
        if (i.action == "later") {
            Reminders.clearNotification(c, id)
            Reminders.add(app, i.getStringExtra("text") ?: return, System.currentTimeMillis() + 3_600_000)
            return
        }
        val r = app.store.reminders.firstOrNull { it.id == id } ?: return
        if (r.at > System.currentTimeMillis() + 60_000) { Reminders.scheduleAll(app); return } // stale alarm from before a restore
        // Without permission the alert would vanish silently, so keep the reminder in the list instead.
        if (Reminders.allowed(c)) {
            Reminders.notify(c, r)
            val next = Actions.next(r, System.currentTimeMillis())
            Reminders.remove(app, id)
            if (next != null) Reminders.add(app, r.text, next, r.repeat)
        }
    }
}
