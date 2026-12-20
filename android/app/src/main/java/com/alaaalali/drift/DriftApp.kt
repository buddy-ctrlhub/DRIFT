package com.alaaalali.drift

import android.app.Application
import com.alaaalali.drift.data.DriftRepository

/**
 * One repository per process: its background scope and the broadcast receiver for
 * :whisper results must outlive single activity instances (e.g. rotation).
 */
class DriftApp : Application() {
    val repo: DriftRepository by lazy { DriftRepository(this) }
}
