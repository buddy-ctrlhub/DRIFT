package com.alaaalali.drift.data

data class UiSession(
    val id: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val status: String,
)

data class UiNight(
    val id: String,
    val startedAtMs: Long,
    val endedAtMs: Long,
    val status: String,
    val notes: String,
    val snoreCount: Int,
    val speechCount: Int,
    val noiseCount: Int,
    val snoreMs: Long,
    val speechMs: Long,
    val transcriptsOk: Int,
)

data class UiEvent(
    val id: String,
    val sessionId: String,
    val type: String,
    val tStartMs: Long,
    val tEndMs: Long,
    val confidence: Double,
    val intensity: Double,
    val clipPath: String,
    val transcriptText: String?,
    val transcriptStatus: String,
    val transcriptLang: String,
) {
    val label: String get() = eventLabel(type)
}

/** German name of an event type; the one mapping used by cards, legend and share text. */
fun eventLabel(type: String): String = when (type) {
    "snore" -> "Schnarchen"
    "speech" -> "Sprechen"
    else -> "Geräusch"
}

sealed class HomeUiState {
    data object Idle : HomeUiState()
    data class Recording(val sessionId: String, val startedAtMs: Long) : HomeUiState()
    data class Ready(val nights: List<UiNight>) : HomeUiState() {
        val lastNight: UiNight? get() = nights.firstOrNull()
    }
    data class Error(val message: String) : HomeUiState()
}
