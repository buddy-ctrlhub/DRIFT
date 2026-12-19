package com.alaaalali.drift.service

import com.alaaalali.drift.data.UiEvent

/**
 * Intent and broadcast contract between the app process and [WhisperService].
 * Plain values only, so the rules stay testable on the JVM without a device.
 */
object WhisperProtocol {
    const val ACTION_TRANSCRIBE = "com.alaaalali.drift.action.WHISPER_TRANSCRIBE"
    const val ACTION_RESULT = "com.alaaalali.drift.action.WHISPER_RESULT"

    const val EXTRA_EVENT_IDS = "event_ids"
    const val EXTRA_EVENT_ID = "event_id"
    const val EXTRA_RESULT = "result"
    const val EXTRA_MESSAGE = "message"

    const val RESULT_OK = "ok"
    const val RESULT_ERROR = "error"

    /** Event ids of a transcribe intent; empty for anything the service must ignore. */
    fun eventIdsFor(action: String?, ids: List<String>?): List<String> =
        if (action != ACTION_TRANSCRIBE) {
            emptyList()
        } else {
            ids.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        }

    /**
     * Speech events with a clip and without a transcript row that this app process
     * has not sent to :whisper yet, oldest first. Sending each clip at most once per
     * process keeps a clip that crashes the native code from being retried in a loop.
     */
    fun pendingSpeechEventIds(events: List<UiEvent>, attempted: Set<String>): List<String> =
        events
            .filter { it.type == "speech" && it.clipPath.isNotEmpty() && it.transcriptStatus.isEmpty() && it.id !in attempted }
            .map { it.id }
}
