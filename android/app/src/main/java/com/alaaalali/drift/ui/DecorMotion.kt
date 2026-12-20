package com.alaaalali.drift.ui

/**
 * Amplitude of the voice wave. Calm mode and the system's reduced-motion setting
 * keep it still; otherwise it breathes (idle) or pulses (recording) with [phase].
 */
fun waveAmplitude(calm: Boolean, active: Boolean, phase: Float, reducedMotion: Boolean): Float = when {
    calm || reducedMotion -> if (active) 0.9f else 0.96f
    active -> 0.55f + 0.55f * phase
    else -> 0.92f + 0.08f * phase
}
