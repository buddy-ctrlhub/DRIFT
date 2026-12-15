package com.alaaalali.drift.data

data class UiSession(
    val id: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val status: String,
)

sealed class HomeUiState {
    data object Idle : HomeUiState()
    data class Recording(val sessionId: String, val startedAtMs: Long) : HomeUiState()
    data class Ready(val lastSession: UiSession?) : HomeUiState()
    data class Error(val message: String) : HomeUiState()
}
