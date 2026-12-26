package com.alaaalali.drift.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import com.alaaalali.drift.R
import com.alaaalali.drift.service.WhisperProtocol
import com.alaaalali.drift.service.WhisperService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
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
    // Clips already sent to :whisper in this app process. Keeps a clip that crashes
    // the native code from being retried in a loop; an explicit retry bypasses it.
    private val attempted = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    // Clips whose last run errored (stored as "unclear"): retried on the next trigger
    // so the user never has to press retry for a transient failure.
    private val retryable = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private var resultReceiverRegistered = false
    private val resultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != WhisperProtocol.ACTION_RESULT) return
            val id = intent.getStringExtra(WhisperProtocol.EXTRA_EVENT_ID)
            if (id != null) {
                if (intent.getStringExtra(WhisperProtocol.EXTRA_RESULT) == WhisperProtocol.RESULT_ERROR) {
                    attempted.remove(id)
                    retryable.add(id)
                } else {
                    retryable.remove(id)
                }
            }
            _revision.update { it + 1 }
        }
    }
    private var initialized = false

    /** Restored screens can run before init(); the Rust engine must exist first. */
    @Synchronized
    private fun ensureInit() {
        if (initialized) return
        driftInit(dataDir)
        initialized = true
    }

    suspend fun init() = withContext(Dispatchers.IO) {
        try {
            ensureInit()
            if (DriftStore.get(appContext, DriftStore.KEY_WHISPER_LANG) == null) {
                DriftStore.setWhisperLang(appContext, WhisperLanguages.systemDefault())
            }
            copyModelIfNeeded()
            try {
                enforceRetention(DriftStore.retentionDays(appContext).toLong())
            } catch (_: Throwable) {
            }
            refresh()
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: appContext.getString(R.string.repo_init_failed))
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
            // Clean up only our own leftovers: a ggml-*.bin the user put there
            // (another Whisper model) must never be deleted.
            val modelDir = dest.parentFile
            if (modelDir != null) {
                leftoverModelFiles(modelDir.list()?.toList().orEmpty(), MODEL_FILE)
                    .forEach { File(modelDir, it).delete() }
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
            ensureInit()
            when (val s = currentStatus()) {
                is EngineStatus.Recording -> _state.value = HomeUiState.Recording(s.sessionId, s.startedAtMs)
                is EngineStatus.Stopping -> _state.value = HomeUiState.Error(appContext.getString(R.string.repo_stopping))
                is EngineStatus.Idle -> {
                    val nights = listSessionOverviews().map { it.toUi() }
                    _state.value = HomeUiState.Ready(nights)
                }
            }
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: appContext.getString(R.string.repo_status_failed))
        }
    }

    /** Fire-and-forget refresh for callers outside the UI (e.g. the recording service). */
    fun refreshAsync() {
        bg.launch { refresh() }
    }

    suspend fun start(): Result<String> = withContext(Dispatchers.IO) {
        try {
            ensureInit()
            val id = startSession()
            val s = currentStatus()
            if (s is EngineStatus.Recording) {
                _state.value = HomeUiState.Recording(s.sessionId, s.startedAtMs)
            }
            Result.success(id)
        } catch (e: Throwable) {
            // A second start while recording throws AlreadyRecording; never replace
            // the live Recording state with an error for that.
            val s = try { currentStatus() } catch (_: Throwable) { null }
            _state.value = when (s) {
                is EngineStatus.Recording -> HomeUiState.Recording(s.sessionId, s.startedAtMs)
                // The engine still finalizes the last night; the core refuses a start on purpose.
                is EngineStatus.Stopping -> HomeUiState.Error(appContext.getString(R.string.repo_stopping))
                else -> HomeUiState.Error(e.message ?: appContext.getString(R.string.repo_start_failed))
            }
            Result.failure(e)
        }
    }

    suspend fun stop(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val summary = stopSession()
            refresh()
            // Nach dem Stoppen direkt transkribieren, ohne dass der Bericht geöffnet werden muss.
            transcribeMissing(summary.sessionId)
            Result.success(Unit)
        } catch (e: Throwable) {
            // Already stopped elsewhere (notification action, double tap): keep the
            // real engine state instead of showing a raw English error.
            refresh()
            Result.failure(e)
        }
    }

    suspend fun events(sessionId: String): Result<List<UiEvent>> = withContext(Dispatchers.IO) {
        try {
            ensureInit()
            Result.success(listEvents(sessionId).map { it.toUi() })
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun nightList(): Result<List<UiNight>> = withContext(Dispatchers.IO) {
        try {
            ensureInit()
            Result.success(listSessionOverviews().map { it.toUi() })
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun overview(sessionId: String): UiNight? = withContext(Dispatchers.IO) {
        try {
            ensureInit()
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
            attempted.clear()
            retryable.clear()
            _revision.update { it + 1 }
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
                _revision.update { it + 1 }
                refresh()
            }
            Result.success(deleted)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Transcribes speech events of a night that have no transcript yet. The work
     * runs in the isolated :whisper process, so a native ggml crash there cannot
     * take the app down; the event simply keeps its empty transcript status.
     */
    fun transcribeMissing(sessionId: String) {
        bg.launch {
            // :whisper's driftInit marks a still-'recording' session as interrupted; never run it mid-recording.
            // The engine status is authoritative here: the UI state can be stale right after a stop.
            val events = try {
                ensureInit()
                if (currentStatus() is EngineStatus.Recording) return@launch
                listEvents(sessionId).map { it.toUi() }
            } catch (_: Throwable) {
                return@launch
            }
            dispatchWhisper(WhisperProtocol.pendingSpeechEventIds(events, attempted, retryable))
        }
    }

    /** Explicit user retry for a speech clip whose transcript is missing or unclear. */
    fun retranscribe(eventId: String) {
        if (_state.value is HomeUiState.Recording) return
        bg.launch {
            attempted.remove(eventId)
            retryable.remove(eventId)
            dispatchWhisper(listOf(eventId))
        }
    }

    /** Hands the clips to :whisper. Never touches the main process' native state. */
    private fun dispatchWhisper(eventIds: List<String>) {
        if (eventIds.isEmpty() || !modelReady()) return
        ensureResultReceiver()
        val intent = Intent(appContext, WhisperService::class.java)
            .setAction(WhisperProtocol.ACTION_TRANSCRIBE)
            .putStringArrayListExtra(WhisperProtocol.EXTRA_EVENT_IDS, ArrayList(eventIds))
        val started = try {
            appContext.startService(intent) != null
        } catch (e: Throwable) {
            // Background start restrictions: keep the clips pending instead of endangering the app.
            Log.w("Drift", "whisper service not started: ${e.message}")
            false
        }
        if (started) attempted.addAll(eventIds)
    }

    @Synchronized
    private fun ensureResultReceiver() {
        if (resultReceiverRegistered) return
        ContextCompat.registerReceiver(
            appContext,
            resultReceiver,
            IntentFilter(WhisperProtocol.ACTION_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        resultReceiverRegistered = true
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
        snoreEpisodes = snoreEpisodes.toInt(),
        speechEpisodes = speechEpisodes.toInt(),
        snoreEpisodeMs = snoreEpisodeMs,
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
        // base-q5_1 is ~57 MB; anything far below is a truncated copy, not the model.
        private const val MODEL_MIN_BYTES = 45_000_000L
    }
}
