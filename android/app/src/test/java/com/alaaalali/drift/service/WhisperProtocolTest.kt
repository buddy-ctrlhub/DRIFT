package com.alaaalali.drift.service

import com.alaaalali.drift.data.UiEvent
import org.junit.Assert.assertEquals
import org.junit.Test

class WhisperProtocolTest {

    private fun event(
        id: String,
        type: String = "speech",
        status: String = "",
        clipPath: String = "/clips/$id.wav",
    ) = UiEvent(
        id = id,
        sessionId = "s1",
        type = type,
        tStartMs = 0,
        tEndMs = 1000,
        confidence = 0.9,
        intensity = 0.5,
        clipPath = clipPath,
        transcriptText = null,
        transcriptStatus = status,
        transcriptLang = "",
    )

    @Test
    fun eventIdsForAcceptsOnlyTranscribeIntents() {
        val ids = listOf("a")
        assertEquals(ids, WhisperProtocol.eventIdsFor(WhisperProtocol.ACTION_TRANSCRIBE, ids))
        assertEquals(emptyList<String>(), WhisperProtocol.eventIdsFor(null, ids))
        assertEquals(emptyList<String>(), WhisperProtocol.eventIdsFor("something.else", ids))
        assertEquals(emptyList<String>(), WhisperProtocol.eventIdsFor(WhisperProtocol.ACTION_TRANSCRIBE, null))
    }

    @Test
    fun eventIdsForDropsBlankAndDuplicateIds() {
        assertEquals(
            listOf("a", "b"),
            WhisperProtocol.eventIdsFor(WhisperProtocol.ACTION_TRANSCRIBE, listOf("a", " ", "b", "a", "")),
        )
    }

    @Test
    fun pendingSkipsNonSpeechTranscribedCliplessAndAttemptedEvents() {
        val events = listOf(
            event("speech-1"),
            event("snore-1", type = "snore"),
            event("speech-done", status = "ok"),
            event("speech-unclear", status = "unclear"),
            event("speech-no-clip", clipPath = ""),
            event("speech-attempted"),
        )
        assertEquals(
            listOf("speech-1"),
            WhisperProtocol.pendingSpeechEventIds(events, setOf("speech-attempted")),
        )
    }

    @Test
    fun pendingRetriesUnclearEventsOnlyAfterAnError() {
        val events = listOf(event("speech-unclear", status = "unclear"))
        // A genuinely unclear transcript stays as it is: no automatic loop.
        assertEquals(emptyList<String>(), WhisperProtocol.pendingSpeechEventIds(events, emptySet()))
        // A failed run announced itself as retryable: the next trigger picks it up again.
        assertEquals(listOf("speech-unclear"), WhisperProtocol.pendingSpeechEventIds(events, emptySet(), setOf("speech-unclear")))
        // Already running/attempted wins over retryable, so nothing is sent twice.
        assertEquals(
            emptyList<String>(),
            WhisperProtocol.pendingSpeechEventIds(events, setOf("speech-unclear"), setOf("speech-unclear")),
        )
    }

    @Test
    fun pendingKeepsEventOrder() {
        val events = listOf(event("b"), event("a"), event("c"))
        assertEquals(listOf("b", "a", "c"), WhisperProtocol.pendingSpeechEventIds(events, emptySet()))
    }
}
