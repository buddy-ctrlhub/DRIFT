package com.alaaalali.drift.data

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.drift_core.EngineStatus
import uniffi.drift_core.EventRow
import uniffi.drift_core.SessionOverview
import uniffi.drift_core.currentStatus
import uniffi.drift_core.deleteAllData
import uniffi.drift_core.deleteSession
import uniffi.drift_core.driftInit
import uniffi.drift_core.enforceRetention
import uniffi.drift_core.listEvents
import uniffi.drift_core.listSessionOverviews
import uniffi.drift_core.startSession
import uniffi.drift_core.stopSession
import uniffi.drift_core.transcribeEvent
import uniffi.drift_core.updateSessionNotes
import java.io.File

class DriftRepository(private val appContext: Context) {
    val dataDir: String = File(appContext.filesDir, "drift").absolutePath
    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Ready(emptyList()))
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
    private val _revision = MutableStateFlow(0)

    /** Bumped after background transcriptions so open screens reload events. */
    val revision: StateFlow<Int> = _revision.asStateFlow()
    private val bg = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlight = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var initialized = false

    suspend fun init() = withContext(Dispatchers.IO) {
        try {
            driftInit(dataDir)
            initialized = true
            copyModelIfNeeded()
            try {
                enforceRetention(DriftStore.retentionDays(appContext).toLong())
            } catch (_: Throwable) {
            }
            refresh()
            // Pick up transcriptions interrupted by a killed process.
            (listSessionOverviews().firstOrNull()?.id)?.let { transcribeMissing(it) }
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: "Init fehlgeschlagen")
        }
    }

    /** Copies the bundled whisper model out of the APK assets once (AssetManager streams it). */
    private fun copyModelIfNeeded() {
        try {
            val dest = File(dataDir, "models/${MODEL_FILE}")
            if (dest.exists() && dest.length() > MODEL_MIN_BYTES) return
            dest.parentFile?.mkdirs()
            val tmp = File(dest.parentFile, "$MODEL_FILE.part")
            appContext.assets.open("models/$MODEL_FILE").use { input ->
                tmp.outputStream().use { out -> input.copyTo(out, 1 shl 20) }
            }
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                tmp.copyTo(dest, overwrite = true)
                tmp.delete()
            }
        } catch (e: Throwable) {
            Log.w("Drift", "model asset copy failed: ${e.message}")
        }
    }

    fun modelReady(): Boolean {
        val f = File(dataDir, "models/$MODEL_FILE")
        return f.exists() && f.length() > MODEL_MIN_BYTES
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        try {
            when (val s = currentStatus()) {
                is EngineStatus.Recording -> _state.value = HomeUiState.Recording(s.sessionId, s.startedAtMs)
                is EngineStatus.Stopping -> { /* keep */ }
                is EngineStatus.Idle -> {
                    val nights = listSessionOverviews().map { it.toUi() }
                    _state.value = HomeUiState.Ready(nights)
                }
            }
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: "Status fehlgeschlagen")
        }
    }

    suspend fun start(): Result<String> = withContext(Dispatchers.IO) {
        try {
            if (!initialized) {
                driftInit(dataDir)
                initialized = true
            }
            val id = startSession()
            val s = currentStatus()
            if (s is EngineStatus.Recording) {
                _state.value = HomeUiState.Recording(s.sessionId, s.startedAtMs)
            }
            Result.success(id)
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: "Start fehlgeschlagen")
            Result.failure(e)
        }
    }

    suspend fun stop(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val summary = stopSession()
            refresh()
            transcribeMissing(summary.sessionId)
            Result.success(Unit)
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: "Stopp fehlgeschlagen")
            Result.failure(e)
        }
    }

    suspend fun events(sessionId: String): Result<List<UiEvent>> = withContext(Dispatchers.IO) {
        try {
            Result.success(listEvents(sessionId).map { it.toUi() })
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun nightList(): Result<List<UiNight>> = withContext(Dispatchers.IO) {
        try {
            Result.success(listSessionOverviews().map { it.toUi() })
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun overview(sessionId: String): UiNight? = withContext(Dispatchers.IO) {
        try {
            listSessionOverviews().firstOrNull { it.id == sessionId }?.toUi()
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun saveNotes(sessionId: String, notes: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            updateSessionNotes(sessionId, notes)
            refresh()
            Result.success(Unit)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun deleteNight(sessionId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            deleteSession(sessionId)
            refresh()
            Result.success(Unit)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun deleteAll(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            deleteAllData()
            _revision.value++
            refresh()
            Result.success(Unit)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun enforceRetention(keepDays: Int): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val deleted = enforceRetention(keepDays.toLong()).toInt()
            if (deleted > 0) {
                _revision.value++
                refresh()
            }
            Result.success(deleted)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Transcribes speech events of a night that have no transcript yet, one by one
     * in the background so the UI stays responsive. Failures are stored as
     * "unclear" by the core, so nothing is retried implicitly in a loop.
     */
    fun transcribeMissing(sessionId: String) {
        bg.launch {
            val pending = try {
                listEvents(sessionId).filter { it.eventType == "speech" && it.transcriptStatus.isEmpty() }
            } catch (_: Throwable) {
                return@launch
            }
            for (ev in pending) {
                if (!inFlight.add(ev.id)) continue
                try {
                    transcribeEvent(ev.id)
                } catch (e: Throwable) {
                    Log.w("Drift", "transcribe ${ev.id}: ${e.message}")
                } finally {
                    inFlight.remove(ev.id)
                    _revision.value++
                }
            }
        }
    }

    /** Explicit user retry for a speech clip whose transcript is missing or unclear. */
    fun retranscribe(eventId: String) {
        if (!inFlight.add(eventId)) return
        bg.launch {
            try {
                transcribeEvent(eventId)
            } catch (e: Throwable) {
                Log.w("Drift", "retranscribe $eventId: ${e.message}")
            } finally {
                inFlight.remove(eventId)
                _revision.value++
            }
        }
    }

    private fun SessionOverview.toUi() = UiNight(
        id = id,
        startedAtMs = startedAtMs,
        endedAtMs = endedAtMs,
        status = status,
        notes = notes,
        snoreCount = snoreCount.toInt(),
        speechCount = speechCount.toInt(),
        noiseCount = noiseCount.toInt(),
        snoreMs = snoreMs,
        speechMs = speechMs,
        transcriptsOk = transcriptsOk.toInt(),
    )

    private fun EventRow.toUi() = UiEvent(
        id = id,
        sessionId = sessionId,
        type = eventType,
        tStartMs = tStartMs,
        tEndMs = tEndMs,
        confidence = confidence,
        intensity = intensity,
        clipPath = clipPath,
        transcriptText = transcriptText,
        transcriptStatus = transcriptStatus,
        transcriptLang = transcriptLang,
    )

    companion object {
        const val MODEL_FILE = "ggml-base-q5_1.bin"
        private const val MODEL_MIN_BYTES = 10_000_000L
    }
}
