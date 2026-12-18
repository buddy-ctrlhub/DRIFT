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
import com.alaaalali.drift.data.DriftStore
import com.alaaalali.drift.health.HealthReader
import kotlinx.coroutines.runBlocking
import uniffi.drift_core.enforceRetention

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AlarmScheduler.ACTION_RING -> {
                val reason = intent.getStringExtra(AlarmScheduler.EXTRA_REASON) ?: "Wecker"
                AlarmController.startRinging(context, reason)
            }
            AlarmScheduler.ACTION_CHECK -> handleCheck(context)
        }
    }

    private fun handleCheck(context: Context) {
        val cfg = DriftStore.alarmConfig(context)
        if (!cfg.enabled) return
        val now = System.currentTimeMillis()
        val w = AlarmScheduler.nextWindow(cfg, now)
        // Stale check outside the current window: just arm the next one.
        if (now < w.startMs - 5 * 60_000L || now > w.latestMs + 5 * 60_000L) {
            AlarmScheduler.scheduleNext(context)
            return
        }
        if (!cfg.smart || !AlarmScheduler.smartCapable(context)) {
            // Honest fallback: never fake a light-sleep wake-up; ring at latest.
            if (now < w.latestMs - 30_000L) {
                AlarmScheduler.scheduleRingAt(context, w.latestMs, "Wecker · Spätestens-Zeit")
            } else {
                AlarmController.startRinging(context, "Wecker · Spätestens-Zeit")
            }
            return
        }
        val stage = runBlocking { HealthReader.latestStage(context) }
        if (stage == null) {
            // No fresh Health Connect signal -> fall back to the latest time.
            if (now < w.latestMs - 30_000L) {
                AlarmScheduler.scheduleCheckAt(context, w.latestMs)
            } else {
                AlarmController.startRinging(context, "Wecker · kein frisches Health-Connect-Signal")
            }
            return
        }
        if (stage.stage == "Tiefschlaf" && now + 10 * 60_000L < w.latestMs) {
            AlarmScheduler.scheduleCheckAt(context, now + 10 * 60_000L)
            return
        }
        AlarmController.startRinging(context, "Geweckt im ${stage.stage} · Health Connect")
    }
}

/** Re-arms the alarm after reboot / clock changes and enforces retention. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.intent.action.QUICKBOOT_POWERON" -> {
                AlarmScheduler.scheduleNext(context)
                if (DriftStore.ensureInit(context)) {
                    try {
                        enforceRetention(DriftStore.retentionDays(context).toLong())
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }
}

/** Starts the ringing screen and posts a full-screen alarm notification as backup. */
object AlarmController {
    const val CHANNEL_ID = "drift_alarm"
    const val NOTIF_ID = 2001
    const val EXTRA_REASON = "reason"

    fun startRinging(context: Context, reason: String) {
        val full = Intent(context, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra(EXTRA_REASON, reason)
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
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("DRIFT – Wecker")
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
        val ch = NotificationChannel(CHANNEL_ID, "Wecker", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "DRIFT Wecker"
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
