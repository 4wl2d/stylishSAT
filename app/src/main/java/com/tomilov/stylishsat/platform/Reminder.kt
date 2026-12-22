package com.tomilov.stylishsat.platform

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.tomilov.stylishsat.R
import com.tomilov.stylishsat.data.Settings
import com.tomilov.stylishsat.data.UserSettings
import com.tomilov.stylishsat.domain.Attempt
import com.tomilov.stylishsat.domain.Language
import com.tomilov.stylishsat.domain.StudyRhythm
import com.tomilov.stylishsat.ui.screens.label
import java.io.IOException
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The next local time of day [minute] after [now]. A time that a clock change skips moves to just after the gap. */
internal fun nextReminder(now: ZonedDateTime, minute: Int): ZonedDateTime {
    val time = LocalTime.of(minute / 60, minute % 60)
    val today = now.toLocalDate().atTime(time).atZone(now.zone)
    return if (today.isAfter(now)) today else now.toLocalDate().plusDays(1).atTime(time).atZone(now.zone)
}

/** Android may deliver a late-evening alarm after midnight. It still belongs to the evening it was set for. */
internal fun shouldRemind(now: ZonedDateTime, minute: Int, lastStudyDay: Long?): Boolean {
    val today = now.toLocalDate().toEpochDay()
    val planned = if (now.hour * 60 + now.minute >= minute) today else today - 1
    return lastStudyDay == null || lastStudyDay !in planned..today
}

/**
 * The latest studied day in any mode by the same rule as the week on Today: answers, and [otherDays] with unfinished work or a
 * finished course day. Days ahead of the clock are ignored.
 */
internal fun lastStudyDay(attempts: List<Attempt>, today: Long, zone: ZoneId, otherDays: Collection<Long> = emptyList()): Long? =
    StudyRhythm.secondsByDay(attempts, zone, courseDays = otherDays).keys.filter { it <= today }.maxOrNull()

/** One optional quiet notification a day. A single inexact alarm is set again after each delivery and after clock changes. */
internal object Reminder {
    const val DEFAULT_MINUTE = 19 * 60
    const val CHANNEL = "daily_reminder"
    const val NOTIFICATION = 1
    const val DUE = "com.tomilov.stylishsat.REMINDER_DUE"

    /** Replaces the pending alarm; without a reminder time it is removed. */
    fun schedule(context: Context, settings: Settings, now: ZonedDateTime = ZonedDateTime.now()) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val minute = settings.reminderMinute
        if (minute == null) {
            alarm(context, PendingIntent.FLAG_NO_CREATE)?.let { alarms.cancel(it); it.cancel() }
            return
        }
        nameChannel(context, settings.language)
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextReminder(now, minute).toInstant().toEpochMilli(),
            alarm(context, PendingIntent.FLAG_UPDATE_CURRENT)!!)
    }

    fun isScheduled(context: Context) = alarm(context, PendingIntent.FLAG_NO_CREATE) != null

    private fun alarm(context: Context, flag: Int): PendingIntent? =
        PendingIntent.getBroadcast(context, 0, Intent(DUE, null, context, ReminderReceiver::class.java), flag or PendingIntent.FLAG_IMMUTABLE)

    /** False while the learner has notifications off for the app or for this channel. */
    fun allowed(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.areNotificationsEnabled() && manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    fun remind(context: Context, settings: Settings, now: ZonedDateTime) {
        val minute = settings.reminderMinute ?: return
        if (!shouldRemind(now, minute, settings.lastStudyDay)) return
        nameChannel(context, settings.language)
        val open = PendingIntent.getActivity(context, 0, launchIntent(context), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        context.getSystemService(NotificationManager::class.java).notify(NOTIFICATION, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(settings.language.label("Time for a short practice", "Время короткой практики"))
            .setCategory(Notification.CATEGORY_REMINDER)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build())
    }

    fun dismiss(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)

    /** Creating a channel again only renames it, so its name follows the app language and the learner's own settings stay. */
    private fun nameChannel(context: Context, l: Language) = context.getSystemService(NotificationManager::class.java)
        .createNotificationChannel(NotificationChannel(CHANNEL, l.label("Daily reminder", "Ежедневное напоминание"), NotificationManager.IMPORTANCE_LOW))
}

/** Not exported: only this app's alarm and the system reach it. System events set the alarm again, the alarm itself also reminds. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val due = intent.action == Reminder.DUE
        val result = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val settings = UserSettings(app).flow.first()
                val now = ZonedDateTime.now()
                if (due) Reminder.remind(app, settings, now)
                Reminder.schedule(app, settings, now)
            } catch (_: IOException) {
                // Settings could not be read now. The next start of the app or the device sets the alarm again.
            } finally {
                result.finish()
            }
        }
    }
}
