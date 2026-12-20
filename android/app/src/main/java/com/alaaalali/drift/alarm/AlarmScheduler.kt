package com.alaaalali.drift.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.alaaalali.drift.MainActivity
import com.alaaalali.drift.R
import com.alaaalali.drift.data.AlarmDays
import com.alaaalali.drift.data.Alarms
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
    private const val REQ_ALARM = 4101
    private const val REQ_SNOOZE = 4301
    private const val URI_ALARM = "drift://alarm/"
    private const val URI_SNOOZE = "drift://snooze/"

    suspend fun smartCapable(context: Context): Boolean {
        if (!HealthReader.available(context)) return false
        return HealthReader.hasSleepPermission(context)
    }

    // Last time each alarm actually rang. A re-arm may only skip a window that is
    // really done; a window that merely started must keep its remaining edge.
    private val lastRingMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun ringKey(alarmId: String) = "alarm_last_ring_$alarmId"

    fun markRang(context: Context, alarmId: String) {
        val now = System.currentTimeMillis()
        lastRingMs[alarmId] = now
        // Persisted: a reboot or update inside the window must not re-arm a dismissed alarm.
        DriftStore.set(context, ringKey(alarmId), now.toString())
    }

    private fun lastRing(context: Context, alarmId: String): Long =
        lastRingMs[alarmId] ?: DriftStore.get(context, ringKey(alarmId))?.toLongOrNull() ?: 0L

    /** Last ring time of [alarmId] in epoch ms (0 = never), for callers that preload it off-main. */
    fun lastRingOf(context: Context, alarmId: String): Long = lastRing(context, alarmId)

    // App-level scope: a re-arm must survive the screen or service that triggered it.
    private val schedulerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // One cancel-and-arm pass at a time: two passes interleaving could arm an old time
    // over a newer one.
    private val rearmMutex = Mutex()

    /** Fire-and-forget re-arm; safe from UI, receivers and services. */
    fun scheduleNextAsync(context: Context, skipAlarmId: String? = null) {
        val app = context.applicationContext
        schedulerScope.launch { scheduleNext(app, skipAlarmId) }
    }

    /** Re-arms every enabled alarm; [skipAlarmId] is used after that alarm rang. */
    suspend fun scheduleNext(context: Context, skipAlarmId: String? = null) = rearmMutex.withLock {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val all = DriftStore.alarms(context) ?: return@withLock
        for (a in all) {
            am.cancel(checkIntent(context, a.id))
            am.cancel(ringIntent(context, a.id, ""))
        }
        val now = System.currentTimeMillis()
        val smartCapable = smartCapable(context)
        for (a in all) {
            if (!a.enabled) continue
            var w = Alarms.nextWindow(a, now)
            val alreadyRang = lastRing(context, a.id) >= w.startMs
            // A one-time alarm that already rang is done, even if disabling it failed to save.
            if (a.days == AlarmDays.ONCE && alreadyRang) continue
            when {
                // Rang already (or just did): the window is done, arm the next one.
                a.id == skipAlarmId || alreadyRang -> w = Alarms.nextWindow(a, now, skipCurrent = true)
                // Window is running but never rang: keep today's alarm, don't push it to tomorrow.
                w.startMs <= now -> {
                    setExact(context, w.latestMs, ringIntent(context, a.id, context.getString(R.string.alarm_reason_latest)))
                    continue
                }
            }
            if (a.smart && smartCapable) {
                setExact(context, w.startMs, checkIntent(context, a.id))
            } else {
                setExact(context, w.latestMs, ringIntent(context, a.id, context.getString(R.string.alarm_reason_latest)))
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
        am.cancel(snoozeIntent(context, alarmId))
    }

    /** Drops a pending snooze; the user disabled, edited or deleted that alarm. */
    fun cancelSnooze(context: Context, alarmId: String) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(snoozeIntent(context, alarmId))
    }

    fun cancel(context: Context) {
        val all = DriftStore.alarms(context) ?: return
        for (a in all) cancelAlarm(context, a.id)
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

    // PendingIntents are identified by action + data URI, so every alarm gets its own stable URI.
    private fun baseIntent(context: Context, action: String, uri: String): Intent =
        Intent(context, AlarmReceiver::class.java).setAction(action).setData(Uri.parse(uri))

    private fun checkIntent(context: Context, alarmId: String): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_ALARM,
        baseIntent(context, ACTION_CHECK, "$URI_ALARM$alarmId").putExtra(EXTRA_ALARM_ID, alarmId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun ringIntent(context: Context, alarmId: String, reason: String): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_ALARM,
        baseIntent(context, ACTION_RING, "$URI_ALARM$alarmId")
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_REASON, reason),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun snoozeIntent(context: Context, alarmId: String?): PendingIntent = PendingIntent.getBroadcast(
        context, alarmId?.hashCode() ?: REQ_SNOOZE,
        baseIntent(context, ACTION_RING, "$URI_SNOOZE$alarmId")
            .putExtra(EXTRA_ALARM_ID, alarmId)
            .putExtra(EXTRA_SNOOZE, true)
            .putExtra(EXTRA_REASON, context.getString(R.string.alarm_snooze_reason)),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
