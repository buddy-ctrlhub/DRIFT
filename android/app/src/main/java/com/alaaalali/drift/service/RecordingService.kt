package com.alaaalali.drift.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.alaaalali.drift.DriftApp
import com.alaaalali.drift.MainActivity
import com.alaaalali.drift.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.drift_core.DriftException
import uniffi.drift_core.currentStatus
import uniffi.drift_core.driftInit
import uniffi.drift_core.feedPcm
import uniffi.drift_core.startSession
import uniffi.drift_core.stopSession

class RecordingService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var recordJob: Job? = null
    private var audioRecord: AudioRecord? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startRecording()
            ACTION_STOP -> stopRecording()
            // Restarted by the system without a command: nothing to resume, don't stay alive.
            else -> if (recordJob == null) stopSelf()
        }
        return START_STICKY
    }

    private fun startRecording() {
        if (recordJob != null || stopping) return
        storageWarned = false
        ensureChannel()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIF_ID, buildNotification())
            }
        } catch (_: Throwable) {
            // Mic permission revoked or background start denied: stop instead of crashing.
            stopSelf()
            return
        }

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "drift:recording").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_MS)
        }

        recordJob = scope.launch {
            val dataDir = java.io.File(filesDir, "drift").absolutePath
            // If the native core cannot be loaded, stop instead of running a zombie service.
            val coreReady = try {
                driftInit(dataDir)
                currentStatus()
                true
            } catch (_: Throwable) {
                false
            }
            if (!coreReady) {
                failAndStop()
                return@launch
            }
            try {
                startSession()
            } catch (_: DriftException.AlreadyRecording) {
                // may already be recording (started by the UI); proceed to capture
            } catch (e: Throwable) {
                // Anything else (storage, DB) must stop the service instead of
                // recording into nothing.
                failAndStop()
                return@launch
            }

            // AudioRecord needs RECORD_AUDIO: lint requires the explicit check, and a
            // revoked permission must stop the service instead of killing it silently.
            if (ContextCompat.checkSelfPermission(this@RecordingService, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                failAndStop()
                return@launch
            }

            try {
                val sampleRate = 16000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )
                val bufSize = maxOf(minBuf, sampleRate / 2) // >= 0.5s
                val recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufSize
                )
                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    recorder.release()
                    failAndStop()
                    return@launch
                }
                audioRecord = recorder
                val buf = ShortArray(3200) // 200ms chunks
                try {
                    recorder.startRecording()
                    while (isActive) {
                        // The WakeLock has a timed acquire; renew it silently before
                        // it expires, or a long night loses the lock mid-recording.
                        if (wakeLock?.isHeld != true) wakeLock?.acquire(WAKE_LOCK_MS)
                        val n = recorder.read(buf, 0, buf.size)
                        if (n < 0) break // mic lost / audio server died: stop instead of spinning
                        if (n > 0) {
                            try {
                                feedPcm(buf.copyOf(n).toList())
                            } catch (_: Throwable) {
                                // The core reports storage errors once; warn instead of
                                // recording into nothing, and keep the loop alive.
                                warnStorage()
                            }
                        }
                    }
                } finally {
                    try { recorder.stop() } catch (_: Throwable) {}
                    try { recorder.release() } catch (_: Throwable) {}
                    audioRecord = null
                }
            } catch (_: Throwable) {
                // creation/start failed; shut down below instead of leaving a zombie service
            }
            // Unexpected end (not a deliberate stop): end the session and the service.
            if (isActive) {
                try { stopSession() } catch (_: Throwable) {}
                failAndStop()
            }
        }
    }

    private fun stopRecording() {
        if (stopping) return
        stopping = true
        recordJob?.cancel()
        recordJob = null
        scope.launch {
            val sessionId = try { stopSession().sessionId } catch (_: Throwable) { null }
            // The session ended outside the UI: let the recording bar notice.
            val repo = (application as DriftApp).repo
            repo.refreshAsync()
            // Same as the in-app stop: transcribe right away instead of waiting for the report.
            if (sessionId != null) repo.transcribeMissing(sessionId)
            cleanup()
            stopping = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun failAndStop() {
        cleanup()
        stopForeground(STOP_FOREGROUND_REMOVE)
        (application as DriftApp).repo.refreshAsync()
        stopSelf()
    }

    private fun cleanup() {
        recordJob?.cancel()
        recordJob = null
        try { audioRecord?.stop() } catch (_: Throwable) {}
        try { audioRecord?.release() } catch (_: Throwable) {}
        audioRecord = null
        try { if (wakeLock?.isHeld == true) wakeLock?.release() } catch (_: Throwable) {}
        wakeLock = null
    }

    override fun onDestroy() {
        cleanup()
        scope.cancel()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep service alive; do not stop recording on task swipe.
        super.onTaskRemoved(rootIntent)
    }

    private fun ensureChannel() {
        val mgr = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        mgr.createNotificationChannel(ch)
    }

    private fun buildNotification(text: String = getString(R.string.recording_hint)): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, RecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_drift)
            .setContentTitle(getString(R.string.notif_recording))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, getString(R.string.notif_action_stop), stopIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    @Volatile private var storageWarned = false

    private fun warnStorage() {
        if (storageWarned) return
        storageWarned = true
        try {
            val mgr = getSystemService(NotificationManager::class.java)
            mgr.notify(NOTIF_ID, buildNotification(getString(R.string.service_storage_full)))
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val ACTION_START = "com.alaaalali.drift.action.START"
        const val ACTION_STOP = "com.alaaalali.drift.action.STOP"
        private const val CHANNEL_ID = "drift_recording"
        private const val NOTIF_ID = 1001
        // Renewed by the capture loop; a single acquire would expire mid-night.
        private const val WAKE_LOCK_MS = 60 * 60 * 1000L

        fun start(context: Context) {
            val i = Intent(context, RecordingService::class.java).setAction(ACTION_START)
            context.startForegroundService(i)
        }

        fun stop(context: Context) {
            val i = Intent(context, RecordingService::class.java).setAction(ACTION_STOP)
            context.startService(i)
        }
    }
}
