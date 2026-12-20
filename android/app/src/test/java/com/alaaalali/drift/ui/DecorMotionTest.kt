package com.alaaalali.drift.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DecorMotionTest {

    @Test
    fun calmKeepsTheWaveStill() {
        for (active in listOf(false, true)) {
            assertEquals(
                waveAmplitude(calm = true, active = active, phase = 0.1f, reducedMotion = false),
                waveAmplitude(calm = true, active = active, phase = 0.9f, reducedMotion = false),
                0f,
            )
        }
    }

    @Test
    fun fullEffectsFollowThePhase() {
        assertTrue(
            waveAmplitude(calm = false, active = false, phase = 0.1f, reducedMotion = false) !=
                waveAmplitude(calm = false, active = false, phase = 0.9f, reducedMotion = false),
        )
        assertTrue(
            waveAmplitude(calm = false, active = true, phase = 0.1f, reducedMotion = false) !=
                waveAmplitude(calm = false, active = true, phase = 0.9f, reducedMotion = false),
        )
    }

    @Test
    fun reducedMotionWinsOverFullEffects() {
        assertEquals(
            waveAmplitude(calm = false, active = false, phase = 0.1f, reducedMotion = true),
            waveAmplitude(calm = false, active = false, phase = 0.9f, reducedMotion = true),
            0f,
        )
    }
}
