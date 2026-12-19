package com.alaaalali.drift.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.alaaalali.drift.MainActivity
import com.alaaalali.drift.data.Alarm
import com.alaaalali.drift.data.Alarms
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import kotlinx.coroutines.runBlocking

/**
 * Exact alarm scheduling via setAlarmClock (shows in the status bar and is
 * exempt from battery optimization / exact-alarm gating). Every enabled alarm
 * gets its own PendingIntents keyed by its id. With smart waking and Health
 * Connect available the first check fires at window start; otherwise the
 * honest fallback fires at the latest time.
 */
object AlarmScheduler {
    const val ACTION_CHECK = "com.alaaalali.drift.alarm.CHECK"
    const val ACTION_RING = "com.alaaalali.drift.alarm.RING"
    const val EXTRA_REASON = "reason"
    const val EXTRA_ALARM_ID = "alarm_id"
    const val EXTRA_SNOOZE = "snooze"
    private const val REQ_SNOOZE = 4103

    fun smartCapable(context: Context): Boolean {
        if (!HealthReader.available(context)) return false
        return runBlocking { HealthReader.hasPermissions(context) }
    }

    fun nextTriggerMs(context: Context, alarm: Alarm, nowMs: Long = System.currentTimeMillis()): Long {
        val w = Alarms.nextWindow(alarm, nowMs)
        return if (alarm.smart && smartCapable(context)) w.startMs else w.latestMs
    }

    /** Re-arms every enabled alarm; [skipAlarmId] is used after that alarm rang. */
    fun scheduleNext(context: Context, skipAlarmId: String? = null) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val all = DriftStore.alarms(context)
        for (a in all) {
            am.cancel(checkIntent(context, a.id))
            am.cancel(ringIntent(context, a.id, ""))
        }
        val now = System.currentTimeMillis()
        val smartCapable = smartCapable(context)
        for (a in all) {
            if (!a.enabled) continue
            val w = Alarms.nextWindow(a, now, skipCurrent = a.id == skipAlarmId)
            if (a.smart && smartCapable) {
                setExact(context, w.startMs, checkIntent(context, a.id))
            } else {
                setExact(context, w.latestMs, ringIntent(context, a.id, "Wecker · Spätestens-Zeit"))
            }
        }
    }

    fun scheduleCheckAt(context: Context, alarmId: String, atMs: Long) {
        setExact(context, atMs, checkIntent(context, alarmId))
    }

    fun scheduleRingAt(context: Context, alarmId: String, atMs: Long, reason: String) {
        setExact(context, atMs, ringIntent(context, alarmId, reason))
    }

    fun scheduleSnoozeAt(context: Context, atMs: Long, alarmId: String?) {
        setExact(context, atMs, snoozeIntent(context, alarmId))
    }

    fun cancelAlarm(context: Context, alarmId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(checkIntent(context, alarmId))
        am.cancel(ringIntent(context, alarmId, ""))
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        for (a in DriftStore.alarms(context)) {
            am.cancel(checkIntent(context, a.id))
            am.cancel(ringIntent(context, a.id, ""))
        }
        am.cancel(snoozeIntent(context, null))
    }

    private fun setExact(context: Context, triggerAtMs: Long, pi: PendingIntent) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val show = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            am.setAlarmClock(AlarmManager.AlarmClockInfo(triggerAtMs, show), pi)
        } catch (_: Throwable) {
            try {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } catch (_: Throwable) {
            }
        }
    }

    // The action distinguishes check/ring/snooze, so the alarm id hash is enough as request code.
    private fun checkIntent(context: Context, alarmId: String): PendingIntent = PendingIntent.getBroadcast(
        context, alarmId.hashCode(),
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_CHECK).putExtra(EXTRA_ALARM_ID, alarmId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun ringIntent(context: Context, alarmId: String, reason: String): PendingIntent = PendingIntent.getBroadcast(
        context, alarmId.hashCode(),
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING)
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_REASON, reason),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun snoozeIntent(context: Context, alarmId: String?): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_SNOOZE,
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING)
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_SNOOZE, true)
            .putExtra(EXTRA_REASON, "Schlummern · 10 Min"),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
