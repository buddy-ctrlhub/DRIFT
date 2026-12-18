package com.alaaalali.drift.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import uniffi.drift_core.DriftException
import uniffi.drift_core.EngineStatus
import uniffi.drift_core.SessionRow
import uniffi.drift_core.currentStatus
import uniffi.drift_core.deleteAllData
import uniffi.drift_core.driftInit
import uniffi.drift_core.listEvents
import uniffi.drift_core.listSessions
import uniffi.drift_core.startSession
import uniffi.drift_core.stopSession

class DriftRepository(private val dataDir: String) {
    private val _state = MutableStateFlow<HomeUiState>(HomeUiState.Ready(null))
    val state: StateFlow<HomeUiState> = _state.asStateFlow()
    private var initialized = false

    suspend fun init() = withContext(Dispatchers.IO) {
        try {
            driftInit(dataDir)
            initialized = true
            refresh()
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: "Init fehlgeschlagen")
        }
    }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        try {
            when (val s = currentStatus()) {
                is EngineStatus.Recording -> _state.value = HomeUiState.Recording(s.sessionId, s.startedAtMs)
                is EngineStatus.Stopping -> { /* keep */ }
                is EngineStatus.Idle -> {
                    val last = listSessions().firstOrNull()?.toUi()
                    _state.value = HomeUiState.Ready(last)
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
        } catch (e: DriftException) {
            _state.value = HomeUiState.Error(e.message ?: "Start fehlgeschlagen")
            Result.failure(e)
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: "Start fehlgeschlagen")
            Result.failure(e)
        }
    }

    suspend fun stop(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            stopSession()
            refresh()
            Result.success(Unit)
        } catch (e: Throwable) {
            _state.value = HomeUiState.Error(e.message ?: "Stopp fehlgeschlagen")
            Result.failure(e)
        }
    }

    suspend fun deleteAll(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            deleteAllData()
            refresh()
            Result.success(Unit)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun SessionRow.toUi() = UiSession(id = id, startedAtMs = startedAtMs, endedAtMs = endedAtMs, status = status)
}
