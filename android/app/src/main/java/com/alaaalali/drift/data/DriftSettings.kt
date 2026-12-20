package com.alaaalali.drift.data

import android.content.Context
import uniffi.drift_core.driftInit
import uniffi.drift_core.getSetting
import uniffi.drift_core.setSetting

data class AlarmConfig(
    val enabled: Boolean = false,
    val startMinute: Int = 390, // 06:30
    val latestMinute: Int = 420, // 07:00
    val smart: Boolean = true,
) {
    /** Window length in minutes, also correct across midnight. */
    val windowMinutes: Int
        get() {
            val d = latestMinute - startMinute
            return if (d <= 0) d + 1440 else d
        }
}

/** Thin settings layer on the Rust SQLite store so UI and receivers share one source of truth. */
object DriftStore {
    const val KEY_RETENTION_DAYS = "retention_days"
    const val KEY_ALARM_ENABLED = "alarm_enabled"
    const val KEY_ALARM_START = "alarm_start_min"
    const val KEY_ALARM_LATEST = "alarm_latest_min"
    const val KEY_ALARM_SMART = "alarm_smart"
    const val KEY_WHISPER_LANG = "whisper_lang"
    const val DEFAULT_RETENTION_DAYS = 14

    fun dataDir(context: Context) = java.io.File(context.filesDir, "drift").absolutePath

    @Synchronized
    fun ensureInit(context: Context): Boolean = try {
        driftInit(dataDir(context))
        true
    } catch (_: Throwable) {
        false
    }

    fun get(context: Context, key: String): String? {
        if (!ensureInit(context)) return null
        return try {
            getSetting(key)
        } catch (_: Throwable) {
            null
        }
    }

    fun set(context: Context, key: String, value: String) {
        if (!ensureInit(context)) return
        try {
            setSetting(key, value)
        } catch (_: Throwable) {
        }
    }

    fun retentionDays(context: Context): Int =
        get(context, KEY_RETENTION_DAYS)?.toIntOrNull()?.coerceIn(1, 365) ?: DEFAULT_RETENTION_DAYS

    fun setRetentionDays(context: Context, days: Int) {
        set(context, KEY_RETENTION_DAYS, days.coerceIn(1, 365).toString())
    }

    /** "" means whisper detects the language itself; nothing stored follows the phone language. */
    fun whisperLang(context: Context): String = WhisperLanguages.normalize(get(context, KEY_WHISPER_LANG))

    fun setWhisperLang(context: Context, code: String) {
        set(context, KEY_WHISPER_LANG, code)
    }

    fun alarmConfig(context: Context): AlarmConfig {
        val start = get(context, KEY_ALARM_START)?.toIntOrNull()?.coerceIn(0, 1439) ?: 390
        var latest = get(context, KEY_ALARM_LATEST)?.toIntOrNull()?.coerceIn(0, 1439) ?: 420
        // A zero-length window is never intended: normalise to 30 minutes.
        if (latest == start) latest = (start + 30) % 1440
        return AlarmConfig(
            enabled = get(context, KEY_ALARM_ENABLED) == "1",
            startMinute = start,
            latestMinute = latest,
            smart = get(context, KEY_ALARM_SMART) != "0",
        )
    }

    fun saveAlarmConfig(context: Context, cfg: AlarmConfig) {
        set(context, KEY_ALARM_ENABLED, if (cfg.enabled) "1" else "0")
        set(context, KEY_ALARM_START, cfg.startMinute.toString())
        set(context, KEY_ALARM_LATEST, cfg.latestMinute.toString())
        set(context, KEY_ALARM_SMART, if (cfg.smart) "1" else "0")
    }
}
