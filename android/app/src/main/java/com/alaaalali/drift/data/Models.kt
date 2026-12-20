package com.alaaalali.drift.data

import androidx.annotation.StringRes
import com.alaaalali.drift.R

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
    val snoreEpisodes: Int,
    val speechEpisodes: Int,
    val snoreEpisodeMs: Long,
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
)

/** Resource of an event type; the one mapping used by cards, legend and share text. */
@StringRes
fun eventLabelRes(type: String): Int = when (type) {
    "snore" -> R.string.event_snore
    "speech" -> R.string.event_speech
    else -> R.string.event_noise
}

sealed class HomeUiState {
    data class Recording(val sessionId: String, val startedAtMs: Long) : HomeUiState()
    data class Ready(val nights: List<UiNight>) : HomeUiState() {
        val lastNight: UiNight? get() = nights.firstOrNull()
    }
    data class Error(val message: String) : HomeUiState()
}
