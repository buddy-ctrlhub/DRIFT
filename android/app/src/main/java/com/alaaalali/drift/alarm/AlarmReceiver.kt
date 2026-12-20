package com.alaaalali.drift.alarm

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.os.Build
import androidx.core.app.NotificationCompat
import com.alaaalali.drift.R
import com.alaaalali.drift.data.Alarm
import com.alaaalali.drift.data.AlarmDays
import com.alaaalali.drift.data.Alarms
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import com.alaaalali.drift.ui.fmtMinuteOfDay
import com.alaaalali.drift.ui.phaseNameRes
import kotlinx.coroutines.runBlocking
import uniffi.drift_core.enforceRetention

// How late a doze-delayed check may still ring for the window that just passed.
private const val LATE_GRACE_MS = 10 * 60_000L

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != AlarmScheduler.ACTION_RING && action != AlarmScheduler.ACTION_CHECK) return
        // Both paths touch SQLite and Health Connect (a separate process): never
        // block the receiver's main thread, do the work on a worker instead.
        val pending = goAsync()
        Thread {
            try {
                when (action) {
                    AlarmScheduler.ACTION_RING -> handleRing(context, intent)
                    AlarmScheduler.ACTION_CHECK -> handleCheck(context, intent)
                }
            } finally {
                pending.finish()
            }
        }.start()
    }

    // Only called from the worker thread above (runBlocking is fine there);
    // Compose callers must use Dispatchers.IO.
    private fun scheduleNextBlocking(context: Context, skipAlarmId: String? = null) {
        runBlocking { AlarmScheduler.scheduleNext(context, skipAlarmId) }
    }

    private fun smartCapableBlocking(context: Context): Boolean =
        runBlocking { AlarmScheduler.smartCapable(context) }

    private fun handleRing(context: Context, intent: Intent) {
        val reason = intent.getStringExtra(AlarmScheduler.EXTRA_REASON) ?: context.getString(R.string.alarm_reason_default)
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
        if (id == null) {
            // Ring intent from before the multi-alarm update: re-arm instead of dropping it silently.
            scheduleNextBlocking(context)
            return
        }
        val snooze = intent.getBooleanExtra(AlarmScheduler.EXTRA_SNOOZE, false)
        val all = DriftStore.alarms(context)
        val alarm = all?.firstOrNull { it.id == id }
        when {
            // Deleted while scheduled: the stale intent must not ring.
            all != null && alarm == null -> Unit
            // A disabled (or already-rung one-time) alarm only rings for a snooze.
            alarm != null && !alarm.enabled && !snooze -> Unit
            // all == null: ring anyway - a store error must never silence the alarm.
            else -> ring(context, id, reason, all)
        }
    }

    /** Starts ringing and consumes a one-time alarm, whichever path triggered it. */
    private fun ring(context: Context, alarmId: String?, reason: String, all: List<Alarm>?) {
        val alarm = all?.firstOrNull { it.id == alarmId }
        if (alarm != null && alarm.enabled && alarm.days == AlarmDays.ONCE) {
            // Reuse the list read by the caller: a second read could fail and wipe the store.
            DriftStore.saveAlarms(context, all.map { if (it.id == alarm.id) it.copy(enabled = false) else it })
        }
        AlarmController.startRinging(context, reason, alarmId)
        // Record the ring so a later re-arm (edit, another alarm) skips this window
        // instead of ringing it again - or pushing it to tomorrow.
        if (alarmId != null) AlarmScheduler.markRang(context, alarmId)
        scheduleNextBlocking(context, skipAlarmId = alarmId)
    }

    private fun handleCheck(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AlarmScheduler.EXTRA_ALARM_ID)
        val all = DriftStore.alarms(context)
        if (all == null) {
            // Unreadable store: do not drop the check, ring honestly.
            ring(context, id, context.getString(R.string.alarm_reason_latest), null)
            return
        }
        val alarm = all.firstOrNull { it.id == id }
        if (alarm == null || !alarm.enabled) {
            scheduleNextBlocking(context)
            return
        }
        val now = System.currentTimeMillis()
        val w = Alarms.nextWindow(alarm, now)
        val reason = { suffix: String -> context.getString(R.string.alarm_reason_with_time, fmtMinuteOfDay(alarm.startMinute), suffix) }
        // Stale check outside the current window. nextWindow already rolled over, so a
        // check delayed by doze (no exact-alarm permission) looks one grace back and
        // rings instead of silently skipping the whole day.
        if (now < w.startMs - 5 * 60_000L || now > w.latestMs + 5 * 60_000L) {
            if (Alarms.justPassedWindow(alarm, now, LATE_GRACE_MS) != null) {
                ring(context, alarm.id, reason(context.getString(R.string.alarm_latest_time)), all)
            } else {
                scheduleNextBlocking(context)
            }
            return
        }
        if (!alarm.smart || !smartCapableBlocking(context)) {
            // Honest fallback: never fake a light-sleep wake-up; ring at latest.
            if (now < w.latestMs - 30_000L) {
                AlarmScheduler.scheduleRingAt(context, alarm.id, w.latestMs, reason(context.getString(R.string.alarm_latest_time)))
            } else {
                ring(context, alarm.id, reason(context.getString(R.string.alarm_latest_time)), all)
            }
            return
        }
        val stage = runBlocking { HealthReader.latestStage(context) }
        if (stage == null) {
            // No fresh Health Connect signal -> fall back to the latest time.
            if (now < w.latestMs - 30_000L) {
                // Must fire before the latest edge: at latestMs nextWindow already rolls to tomorrow.
                AlarmScheduler.scheduleCheckAt(context, alarm.id, w.latestMs - 30_000L)
            } else {
                ring(context, alarm.id, reason(context.getString(R.string.alarm_reason_no_signal)), all)
            }
            return
        }
        if (stage.stage == "deep" && now + 10 * 60_000L < w.latestMs) {
            AlarmScheduler.scheduleCheckAt(context, alarm.id, now + 10 * 60_000L)
            return
        }
        ring(context, alarm.id, context.getString(R.string.alarm_reason_woken_phase, context.getString(phaseNameRes(stage.stage))), all)
    }
}

/** Re-arms the alarms after reboot / clock changes and enforces retention. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                // ANR-Falle: Health-Connect-IPC und DB-Reads dürfen nicht auf dem Main-Thread laufen.
                val pending = goAsync()
                Thread {
                    try {
                        runBlocking { AlarmScheduler.scheduleNext(context) }
                        if (DriftStore.ensureInit(context)) {
                            try {
                                enforceRetention(DriftStore.retentionDays(context).toLong())
                            } catch (_: Throwable) {
                            }
                        }
                    } finally {
                        pending.finish()
                    }
                }.start()
            }
        }
    }
}

/** Starts the ringing screen and posts a full-screen alarm notification as backup. */
object AlarmController {
    const val CHANNEL_ID = "drift_alarm"
    const val NOTIF_ID = 2001
    const val EXTRA_REASON = "reason"

    fun startRinging(context: Context, reason: String, alarmId: String?) {
        val full = Intent(context, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_REASON, reason)
            .putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
        try {
            context.startActivity(full)
        } catch (_: Throwable) {
        }
        try {
            ensureChannel(context)
            val pi = PendingIntent.getActivity(
                context, 7, full,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_drift)
                .setContentTitle(context.getString(R.string.alarm_notif_title))
                .setContentText(reason)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOngoing(true)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .build()
            if (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
                (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, notif)
            }
        } catch (_: Throwable) {
        }
    }

    fun cancelNotification(context: Context) {
        try {
            (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).cancel(NOTIF_ID)
        } catch (_: Throwable) {
        }
    }

    private fun ensureChannel(context: Context) {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (mgr.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(CHANNEL_ID, context.getString(R.string.alarm_notif_channel), NotificationManager.IMPORTANCE_HIGH).apply {
            description = context.getString(R.string.alarm_notif_channel_desc)
            setBypassDnd(false)
            enableVibration(true)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            setSound(null, AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build())
        }
        mgr.createNotificationChannel(ch)
    }
}
