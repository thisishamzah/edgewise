package app.edgewise

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ComponentName
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.text.format.DateFormat
import android.util.Log
import android.widget.Toast
import java.util.Calendar
import java.util.TimeZone

/** An app, or a calendar, that can receive a reminder, event, note or timer. */
class Dest(val id: String, val label: String, val detail: String)

object Dests {
    private val taskApps = listOf("com.samsung.android.app.reminder", "com.google.android.apps.tasks", "com.microsoft.todos", "com.todoist", "com.ticktick.task", "com.anydo", "notion.id")
    private val noteApps = listOf("com.samsung.android.app.notes", "com.google.android.keep", "com.microsoft.office.onenote", "md.obsidian", "notion.id", "com.evernote", "com.automattic.simplenote", "com.standardnotes")
    val own = Dest("own", "Edgewise", "Kept in this app")
    const val NOTE = "com.google.android.gms.actions.CREATE_NOTE"

    private fun find(c: Context, i: Intent): List<ComponentName> = c.packageManager.queryIntentActivities(i, PackageManager.MATCH_DEFAULT_ONLY)
        .map { it.activityInfo }.filter { it.exported && it.packageName != c.packageName && (it.permission == null || c.checkSelfPermission(it.permission) == PackageManager.PERMISSION_GRANTED) }
        .map { ComponentName(it.packageName, it.name) }.distinctBy { it.packageName }

    private fun name(c: Context, pkg: String) = try { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (e: Exception) { pkg }
    private fun send() = Intent(Intent.ACTION_SEND).setType("text/plain")

    fun canCalendar(c: Context) = c.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
        c.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun calendars(c: Context): List<Dest> {
        if (!canCalendar(c)) return emptyList()
        val out = ArrayList<Dest>()
        try {
            c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf("_id", "calendar_displayName", "account_name"),
                "calendar_access_level >= 500 AND visible = 1", null, "isPrimary DESC, _id")?.use { q ->
                while (q.moveToNext()) {
                    val n = q.getString(1) ?: "Calendar"
                    val account = q.getString(2) ?: ""
                    out += Dest("cal:${q.getLong(0)}", n, if (account.isEmpty() || account == n) "Calendar, saved straight away" else "Calendar, $account")
                }
            }
        } catch (e: Exception) {
            Log.w("Edgewise", "Calendars not readable", e)
        }
        return out
    }

    /** Every calendar the phone shows, also the ones that can only be read, such as holidays: id, name and account. */
    fun everyCalendar(c: Context): List<Triple<String, String, String>> {
        if (c.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val out = ArrayList<Triple<String, String, String>>()
        try {
            c.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, arrayOf("_id", "calendar_displayName", "account_name"), "visible = 1", null, "isPrimary DESC, _id")?.use { q ->
                while (q.moveToNext()) out += Triple(q.getLong(0).toString(), q.getString(1) ?: "Calendar", (q.getString(2) ?: "").let { if (it == q.getString(1)) "" else it })
            }
        } catch (e: Exception) {
            Log.w("Edgewise", "Calendars not readable", e)
        }
        return out
    }

    private fun editors(c: Context) = find(c, Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI))
        .map { Dest("ins:${it.flattenToString()}", name(c, it.packageName), "Opens the event so you can check it first") }

    private fun calendarOptions(c: Context) = if (canCalendar(c)) calendars(c) else listOf(Dest("cal:?", "Calendar", "Saved straight away, with an alert"))

    fun reminders(c: Context): List<Dest> {
        val direct = find(c, Intent("android.intent.action.CREATE_REMINDER"))
        val share = find(c, send()).filter { it.packageName in taskApps && direct.none { d -> d.packageName == it.packageName } }
        return calendarOptions(c) + direct.map { Dest("rem:${it.flattenToString()}", name(c, it.packageName), "Opens with the text and time filled in") } +
            share.map { Dest("send:${it.flattenToString()}", name(c, it.packageName), "Shares the text. You may need to set the time there.") } + editors(c) + own
    }

    fun events(c: Context): List<Dest> = calendarOptions(c) + editors(c)

    fun notes(c: Context, all: Boolean = false): List<Dest> {
        val direct = find(c, Intent(NOTE).setType("text/plain"))
        val share = find(c, send()).filter { direct.none { d -> d.packageName == it.packageName } }
        return direct.map { Dest("note:${it.flattenToString()}", name(c, it.packageName), "New note") } +
            share.filter { all || it.packageName in noteApps }.map { Dest("send:${it.flattenToString()}", name(c, it.packageName), if (it.packageName in noteApps) "New note" else "Shares the text") } + own
    }

    fun clocks(c: Context): List<Dest> = (find(c, Intent(AlarmClock.ACTION_SET_TIMER)) + find(c, Intent(AlarmClock.ACTION_SET_ALARM))).distinctBy { it.packageName }
        .map { Dest("pkg:${it.packageName}", name(c, it.packageName), "Timers and alarms") }

    fun component(id: String): ComponentName? = ComponentName.unflattenFromString(id.substringAfter(':'))

    fun icon(c: Context, id: String): android.graphics.drawable.Drawable? {
        val pkg = when {
            id.isEmpty() -> return null
            id == "own" -> c.packageName
            id.startsWith("cal:") -> find(c, Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI)).firstOrNull()?.packageName
            id.startsWith("pkg:") -> id.removePrefix("pkg:")
            else -> component(id)?.packageName
        } ?: return null
        return try { c.packageManager.getApplicationIcon(pkg) } catch (e: Exception) { null }
    }

    fun label(c: Context, id: String): String = when {
        id.isEmpty() -> "Ask the first time"
        id == "own" -> "Edgewise"
        id.startsWith("cal:") -> calendars(c).firstOrNull { it.id == id }?.let { "${it.label} (calendar)" } ?: "Calendar"
        id.startsWith("pkg:") -> name(c, id.removePrefix("pkg:"))
        else -> name(c, component(id)?.packageName ?: "")
    }

    /** False once the chosen app or calendar is gone, so the question is asked again. */
    fun valid(c: Context, id: String): Boolean = when {
        id.isEmpty() || id == "cal:?" -> false
        id == "own" -> true
        id.startsWith("cal:") -> !canCalendar(c) || calendars(c).any { it.id == id }
        id.startsWith("pkg:") -> isThere(c, id.removePrefix("pkg:"))
        else -> try { c.packageManager.getActivityInfo(component(id)!!, 0).exported } catch (e: Exception) { false }
    }

    private fun isThere(c: Context, pkg: String) = try { c.packageManager.getApplicationInfo(pkg, 0).enabled } catch (e: PackageManager.NameNotFoundException) { false }
}

/** An activity that can ask for a permission and stay open while it does. */
interface Asker {
    fun ask(permissions: Array<String>, then: (Boolean) -> Unit)
}

/** Carries out typed actions, asking only for what is still missing. */
class Actions(private val a: Activity, private val asker: Asker, private val done: () -> Unit) {
    private val store = a.edgewise.store
    private val look = Look(a)

    private fun say(s: String) = Toast.makeText(a.applicationContext, s, Toast.LENGTH_LONG).show()

    private fun open(i: Intent, then: String? = null) = try {
        a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (then != null) say(then)
        done()
    } catch (e: Exception) {
        Log.w("Edgewise", "Action failed", e)
        say("That app didn't accept it. You can choose another in Settings, Typed actions.")
    }

    fun run(c: Command) {
        when (c) {
            is Command.Timer -> clock { pkg ->
                open(Intent(AlarmClock.ACTION_SET_TIMER).setPackage(pkg).putExtra(AlarmClock.EXTRA_LENGTH, c.seconds).putExtra(AlarmClock.EXTRA_MESSAGE, c.label).putExtra(AlarmClock.EXTRA_SKIP_UI, true), "Timer started")
            }
            is Command.Alarm -> clock { pkg ->
                val i = Intent(AlarmClock.ACTION_SET_ALARM).setPackage(pkg).putExtra(AlarmClock.EXTRA_HOUR, c.hour).putExtra(AlarmClock.EXTRA_MINUTES, c.minute)
                    .putExtra(AlarmClock.EXTRA_MESSAGE, c.label).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
                if (c.days.isNotEmpty()) i.putExtra(AlarmClock.EXTRA_DAYS, ArrayList(c.days))
                open(i, "Alarm set for %02d:%02d".format(c.hour, c.minute))
            }
            is Command.Note -> choose("Save notes in", store.destNote, { Dests.notes(a) }, { store.destNote = it }) { note(c.text, it) }
            is Command.Remind -> if (c.at == null) pickTime(c.text) { remind(c.copy(at = it)) } else remind(c)
            is Command.Event -> choose("Add events to", store.destEvent, { Dests.events(a) }, { store.destEvent = it }) { d ->
                calendar(d, { store.destEvent = it }, c.text, c.at, c.minutes, c.allDay, c.repeat, 15)
            }
            else -> Unit
        }
    }

    private fun remind(c: Command.Remind) {
        val at = c.at ?: return
        choose("Send reminders to", store.destRemind, { Dests.reminders(a) }, { store.destRemind = it }) { d ->
            when {
                d.startsWith("cal:") || d.startsWith("ins:") -> calendar(d, { store.destRemind = it }, c.text, at, 15, false, c.repeat, 0)
                d.startsWith("rem:") -> open(Intent("android.intent.action.CREATE_REMINDER").setComponent(Dests.component(d)).putExtra(Intent.EXTRA_TITLE, c.text)
                    .putExtra(Intent.EXTRA_TEXT, c.text).putExtra("android.intent.extra.TIME", at))
                d.startsWith("send:") -> open(share(d, c.text + "\n" + Tools.moment(at, false) + if (c.repeat.isEmpty()) "" else ", " + repeatText(c.repeat)).putExtra(Intent.EXTRA_SUBJECT, c.text))
                else -> {
                    Reminders.add(a.edgewise, c.text, at, c.repeat)
                    say("Reminder set for ${Tools.moment(at, false)}")
                    if (Reminders.allowed(a)) done() else asker.ask(arrayOf(Reminders.PERMISSION)) { ok ->
                        if (!ok) say("Reminders can't alert you until notifications are allowed in Settings, Permissions")
                        done()
                    }
                }
            }
        }
    }

    private fun share(d: String, text: String) = Intent(Intent.ACTION_SEND).setType("text/plain").setComponent(Dests.component(d)).putExtra(Intent.EXTRA_TEXT, text)

    private fun note(text: String, d: String) = when {
        d.startsWith("note:") -> open(Intent(Dests.NOTE).setType("text/plain").setComponent(Dests.component(d)).putExtra(Intent.EXTRA_TEXT, text))
        d.startsWith("send:") -> open(share(d, text))
        else -> {
            store.notes = listOf(Note(java.util.UUID.randomUUID().toString(), text)) + store.notes
            a.edgewise.index.refreshNotes()
            say("Note saved")
            done()
        }
    }

    private fun clock(then: (String?) -> Unit) {
        if (Dests.clocks(a).isEmpty()) return say("No clock app accepts timers or alarms from other apps")
        choose("Set timers and alarms in", store.destClock, { Dests.clocks(a) }, { store.destClock = it }) { then(it.removePrefix("pkg:")) }
    }

    /** Uses the saved choice; otherwise asks once when there is more than one option. */
    private fun choose(title: String, saved: String, options: () -> List<Dest>, save: (String) -> Unit, then: (String) -> Unit) {
        if (Dests.valid(a, saved)) return then(saved)
        val list = options()
        if (list.size == 1) { save(list[0].id); return then(list[0].id) }
        look.pick(a, "$title", list.map { it.label to it.detail }, -1, "You can change this later in Settings, Typed actions.", { n -> Dests.icon(a, list[n].id) }) { save(list[it].id); then(list[it].id) }
    }

    private fun calendar(d: String, save: (String) -> Unit, title: String, at: Long, minutes: Int, allDay: Boolean, repeat: String, alert: Int) {
        if (d.startsWith("ins:")) {
            return open(Intent(Intent.ACTION_INSERT).setData(CalendarContract.Events.CONTENT_URI).setComponent(Dests.component(d)).putExtra("title", title)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, at).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, at + minutes * 60_000L)
                .putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, allDay).apply { if (repeat.isNotEmpty()) putExtra("rrule", repeat) })
        }
        if (!Dests.canCalendar(a)) {
            return asker.ask(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)) { ok ->
                if (ok) calendar(d, save, title, at, minutes, allDay, repeat, alert) else say("Not saved: Edgewise needs calendar access for this")
            }
        }
        val all = Dests.calendars(a)
        if (all.isEmpty()) return say("No calendar on this phone can be written to")
        val use = all.firstOrNull { it.id == d } ?: all.singleOrNull()
        if (use == null) {
            look.pick(a, "Which calendar?", all.map { it.label to it.detail }, -1, null, { n -> Dests.icon(a, all[n].id) }) { save(all[it].id); calendar(all[it].id, save, title, at, minutes, allDay, repeat, alert) }
            return
        }
        save(use.id)
        if (insert(use.id.removePrefix("cal:").toLong(), title, at, minutes, allDay, repeat, alert)) {
            say("${if (allDay) Tools.day(at) else Tools.moment(at, false)}: $title\nAdded to ${use.label}")
            a.edgewise.index.refreshEvents()
            done()
        } else say("The calendar refused this event")
    }

    private fun insert(calendar: Long, title: String, at: Long, minutes: Int, allDay: Boolean, repeat: String, alert: Int): Boolean = try {
        var start = at
        val v = ContentValues()
        if (allDay) { // all-day events are stored as midnight UTC
            val c = Calendar.getInstance().apply { timeInMillis = at }
            start = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { clear(); set(c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DATE)) }.timeInMillis
            v.put("allDay", 1)
        }
        v.put("calendar_id", calendar)
        v.put("title", title)
        v.put("dtstart", start)
        v.put("eventTimezone", if (allDay) "UTC" else TimeZone.getDefault().id)
        if (repeat.isEmpty()) v.put("dtend", start + minutes * 60_000L)
        else { v.put("rrule", repeat); v.put("duration", if (allDay) "P1D" else "PT${minutes}M") } // repeating events take a duration instead of an end
        v.put("hasAlarm", 1)
        val id = ContentUris.parseId(a.contentResolver.insert(CalendarContract.Events.CONTENT_URI, v)!!)
        try {
            a.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply { put("event_id", id); put("minutes", alert); put("method", 1) })
        } catch (e: Exception) {
            Log.w("Edgewise", "Event saved without an alert", e)
        }
        true
    } catch (e: Exception) {
        Log.w("Edgewise", "Event not saved", e)
        false
    }

    private fun pickTime(text: String, then: (Long) -> Unit) {
        val now = Calendar.getInstance()
        fun at(days: Int, hour: Int) = (now.clone() as Calendar).apply { add(Calendar.DATE, days); set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
        val options = listOf("In 1 hour" to now.timeInMillis + 3_600_000, "This evening" to at(0, 20), "Tomorrow morning" to at(1, 9), "In a week" to at(7, 9)).filter { it.second > now.timeInMillis }
        look.pick(a, "When?", options.map { it.first to Tools.moment(it.second, false) } + ("Pick a date and time" to ""), -1, text) { n ->
            if (n < options.size) return@pick then(options[n].second)
            val theme = look.dialogTheme
            DatePickerDialog(a, theme, { _, y, m, d ->
                TimePickerDialog(a, theme, { _, h, min ->
                    val t = Calendar.getInstance().apply { set(y, m, d, h, min, 0) }.timeInMillis
                    if (t > System.currentTimeMillis()) then(t) else say("That time has passed")
                }, 9, 0, DateFormat.is24HourFormat(a)).show()
            }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DATE)).show()
        }
    }

    companion object {
        private val short = listOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        fun daysText(d: List<Int>) = when { d.isEmpty() -> ""; d.size == 7 -> "every day"; d == listOf(2, 3, 4, 5, 6) -> "weekdays"; else -> "every " + d.joinToString(", ") { short[it] } }
        fun repeatText(r: String): String = when {
            r.contains("BYDAY=") -> daysText(r.substringAfter("BYDAY=").split(',').map { listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA").indexOf(it) + 1 })
            else -> "every " + when (r.substringAfter("FREQ=")) { "DAILY" -> "day"; "WEEKLY" -> "week"; "MONTHLY" -> "month"; else -> "year" }
        }

        /** Next time for a repeating reminder kept in Edgewise. */
        fun next(r: Reminder, after: Long): Long? {
            if (r.repeat.isEmpty()) return null
            val start = Calendar.getInstance().apply { timeInMillis = r.at }
            val days = if (r.repeat.contains("BYDAY=")) r.repeat.substringAfter("BYDAY=").split(',').map { listOf("SU", "MO", "TU", "WE", "TH", "FR", "SA").indexOf(it) + 1 } else emptyList()
            for (n in 1..4000) {
                val c = start.clone() as Calendar
                when {
                    days.isNotEmpty() || r.repeat == "FREQ=DAILY" -> c.add(Calendar.DATE, n)
                    r.repeat == "FREQ=WEEKLY" -> c.add(Calendar.DATE, 7 * n)
                    r.repeat == "FREQ=MONTHLY" -> c.add(Calendar.MONTH, n)
                    else -> c.add(Calendar.YEAR, n)
                }
                if (c.timeInMillis > after && (days.isEmpty() || c.get(Calendar.DAY_OF_WEEK) in days)) return c.timeInMillis
            }
            return null
        }
    }
}
