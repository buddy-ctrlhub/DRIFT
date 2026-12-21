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
            p.setOnPreparedListener { mp ->
                // Stopped or replaced while preparing: never start playback from a stale callback.
                if (player !== mp) return@setOnPreparedListener
                mp.start()
                currentPath = path
                onState(path)
            }
            p.setOnCompletionListener {
                stop()
                onState(null)
            }
            p.setOnErrorListener { _, _, _ ->
                stop()
                onState(null)
                true
            }
            player = p
            // Decoding a clip can take longer than a frame: never block the UI thread.
            p.prepareAsync()
        } catch (_: Throwable) {
            stop()
            onState(null)
        }
    }

    fun stop() {
        player?.setOnPreparedListener(null)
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
