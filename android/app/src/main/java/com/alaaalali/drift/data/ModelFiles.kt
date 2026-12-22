package com.alaaalali.drift.data

/**
 * Files the bundled-model copy may delete: only our own incomplete downloads.
 * A ggml-*.bin the user placed there (another Whisper model) must never be removed.
 */
fun leftoverModelFiles(names: List<String>, current: String): List<String> =
    names.filter { it != current && it.endsWith(".part") }
