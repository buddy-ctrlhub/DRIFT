package com.alaaalali.drift.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.alaaalali.drift.MainActivity
import com.alaaalali.drift.data.AlarmConfig
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import java.util.Calendar
import kotlinx.coroutines.runBlocking

/**
 * Exact alarm scheduling via setAlarmClock (shows in the status bar and is
 * exempt from battery optimization / exact-alarm gating). With smart waking
 * and Health Connect available the first check fires at window start;
 * otherwise the honest fallback fires at the latest time.
 */
object AlarmScheduler {
    const val ACTION_CHECK = "com.alaaalali.drift.alarm.CHECK"
    const val ACTION_RING = "com.alaaalali.drift.alarm.RING"
    const val EXTRA_REASON = "reason"
    private const val REQ_CHECK = 4101
    private const val REQ_RING = 4102

    fun smartCapable(context: Context): Boolean {
        if (!HealthReader.available(context)) return false
        return runBlocking { HealthReader.hasPermissions(context) }
    }

    data class Window(val startMs: Long, val latestMs: Long)

    /** Current running window, or the next one if today's window is already over. */
    fun nextWindow(cfg: AlarmConfig, nowMs: Long): Window {
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            set(Calendar.HOUR_OF_DAY, cfg.startMinute / 60)
            set(Calendar.MINUTE, cfg.startMinute % 60)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var start = cal.timeInMillis
        var latest = start + cfg.windowMinutes * 60_000L
        if (nowMs >= latest) {
            start += 24 * 3600_000L
            latest = start + cfg.windowMinutes * 60_000L
        }
        return Window(start, latest)
    }

    fun nextTriggerMs(context: Context, cfg: AlarmConfig = DriftStore.alarmConfig(context), nowMs: Long = System.currentTimeMillis()): Long {
        val w = nextWindow(cfg, nowMs)
        return if (cfg.smart && smartCapable(context)) w.startMs else w.latestMs
    }

    fun scheduleNext(context: Context) {
        val cfg = DriftStore.alarmConfig(context)
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(checkIntent(context))
        am.cancel(ringIntent(context))
        if (!cfg.enabled) return
        val w = nextWindow(cfg, System.currentTimeMillis())
        if (cfg.smart && smartCapable(context)) {
            setExact(context, w.startMs, checkIntent(context))
        } else {
            setExact(context, w.latestMs, ringIntent(context, "Wecker · Spätestens-Zeit"))
        }
    }

    fun scheduleCheckAt(context: Context, atMs: Long) {
        setExact(context, atMs, checkIntent(context))
    }

    fun scheduleRingAt(context: Context, atMs: Long, reason: String) {
        setExact(context, atMs, ringIntent(context, reason))
    }

    fun cancel(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(checkIntent(context))
        am.cancel(ringIntent(context))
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

    private fun checkIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_CHECK,
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_CHECK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun ringIntent(context: Context, reason: String = "Wecker"): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_RING,
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING).putExtra(EXTRA_REASON, reason),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}
