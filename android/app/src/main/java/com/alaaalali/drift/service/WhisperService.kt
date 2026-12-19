package com.alaaalali.drift.service

import android.app.Service
import android.content.Intent
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import uniffi.drift_core.driftInitWorker
import uniffi.drift_core.transcribeEvent
import java.io.File

/**
 * Runs whisper transcription in the private ":whisper" process. ggml can die
 * natively (SIGSEGV/SIGABRT) on some devices; isolated here that only ends this
 * process, the app survives and the event keeps its empty transcript status.
 *
 * Results are written to the shared SQLite store by the Rust bridge (WAL allows
 * several processes) and announced with [WhisperProtocol.ACTION_RESULT].
 */
class WhisperService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val mutex = Mutex()
    // Queued batches can finish out of order; stop only when all are done.
    private val inFlight = java.util.concurrent.atomic.AtomicInteger(0)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val eventIds = WhisperProtocol.eventIdsFor(
            intent?.action,
            intent?.getStringArrayListExtra(WhisperProtocol.EXTRA_EVENT_IDS),
        )
        if (eventIds.isEmpty()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        inFlight.incrementAndGet()
        scope.launch {
            try {
                // One native run at a time: ggml is not safe to use from two threads.
                mutex.withLock { transcribeAll(eventIds) }
            } finally {
                // stopSelf(startId) would let a newer batch stop an older one mid-run.
                if (inFlight.decrementAndGet() == 0) stopSelf()
            }
        }
        // Never let the system restart this service after a native crash: that would be a crash loop.
        return START_NOT_STICKY
    }

    private fun transcribeAll(eventIds: List<String>) {
        val initError: String? = try {
            // Worker init: never repair sessions here, a live recording may be running.
            driftInitWorker(File(filesDir, "drift").absolutePath)
            null
        } catch (e: Throwable) {
            e.message ?: "Init fehlgeschlagen"
        }
        for (eventId in eventIds) {
            if (initError != null) {
                publish(eventId, WhisperProtocol.RESULT_ERROR, initError)
                continue
            }
            val error = try {
                transcribeEvent(eventId)
                null
            } catch (e: Throwable) {
                e.message ?: "Transkription fehlgeschlagen"
            }
            publish(eventId, if (error == null) WhisperProtocol.RESULT_OK else WhisperProtocol.RESULT_ERROR, error)
        }
    }

    private fun publish(eventId: String, result: String, message: String?) {
        sendBroadcast(
            Intent(WhisperProtocol.ACTION_RESULT)
                .setPackage(packageName)
                .putExtra(WhisperProtocol.EXTRA_EVENT_ID, eventId)
                .putExtra(WhisperProtocol.EXTRA_RESULT, result)
                .putExtra(WhisperProtocol.EXTRA_MESSAGE, message),
        )
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
