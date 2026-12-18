package com.alaaalali.drift.util

import android.media.MediaPlayer
import java.io.File

/** Plays one local event clip at a time; callbacks arrive on the calling (main) thread. */
class AudioClipPlayer {
    private var player: MediaPlayer? = null
    var currentPath: String? = null
        private set

    fun toggle(path: String, onState: (String?) -> Unit) {
        if (currentPath == path && player != null) {
            stop()
            onState(null)
            return
        }
        stop()
        if (path.isEmpty() || !File(path).exists()) {
            onState(null)
            return
        }
        try {
            val p = MediaPlayer()
            p.setDataSource(path)
            p.prepare()
            p.setOnCompletionListener {
                stop()
                onState(null)
            }
            p.setOnErrorListener { _, _, _ ->
                stop()
                onState(null)
                true
            }
            p.start()
            player = p
            currentPath = path
            onState(path)
        } catch (_: Throwable) {
            stop()
            onState(null)
        }
    }

    fun stop() {
        try {
            player?.stop()
        } catch (_: Throwable) {
        }
        try {
            player?.release()
        } catch (_: Throwable) {
        }
        player = null
        currentPath = null
    }
}
