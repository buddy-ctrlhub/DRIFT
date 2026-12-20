package com.alaaalali.drift.data

import android.content.Context
import com.alaaalali.drift.R
import uniffi.drift_core.driftInit
import uniffi.drift_core.getSetting
import uniffi.drift_core.setSetting

/** Thin settings layer on the Rust SQLite store so UI and receivers share one source of truth. */
object DriftStore {
    const val KEY_RETENTION_DAYS = "retention_days"
    const val KEY_ALARMS = "alarms"
    const val KEY_PALETTE = "palette"
    const val KEY_WHISPER_LANG = "whisper_lang"
    const val KEY_DONATE = "donate_url"
    const val DEFAULT_RETENTION_DAYS = 14

    // Unreadable alarm JSON is copied here before anything can overwrite it.
    private const val KEY_ALARMS_BACKUP = "alarms_corrupt"

    // Old single-alarm keys: read once for migration, then cleared.
    private const val LEGACY_ALARM_ENABLED = "alarm_enabled"
    private const val LEGACY_ALARM_START = "alarm_start_min"
    private const val LEGACY_ALARM_LATEST = "alarm_latest_min"
    private const val LEGACY_ALARM_SMART = "alarm_smart"
    private val LEGACY_ALARM_KEYS = listOf(LEGACY_ALARM_ENABLED, LEGACY_ALARM_START, LEGACY_ALARM_LATEST, LEGACY_ALARM_SMART)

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

    /** Returns false when the value could not be stored. */
    fun set(context: Context, key: String, value: String): Boolean {
        if (!ensureInit(context)) return false
        return try {
            setSetting(key, value)
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Like [get], but a failed DB call throws instead of looking like a missing key. */
    private fun getStrict(context: Context, key: String): String? {
        check(ensureInit(context)) { context.getString(R.string.store_unavailable) }
        return getSetting(key)
    }

    /**
     * Throws when the store cannot be read: the retention cleanup must never run
     * on a guessed default, or a busy lock would delete real nights.
     */
    fun retentionDays(context: Context): Int {
        val raw = getStrict(context, KEY_RETENTION_DAYS) ?: return DEFAULT_RETENTION_DAYS
        return raw.toIntOrNull()?.coerceIn(1, 365) ?: DEFAULT_RETENTION_DAYS
    }

    fun setRetentionDays(context: Context, days: Int): Boolean =
        set(context, KEY_RETENTION_DAYS, days.coerceIn(1, 365).toString())

    fun palette(context: Context): String = get(context, KEY_PALETTE) ?: "mond"

    fun setPalette(context: Context, id: String) {
        set(context, KEY_PALETTE, id)
    }

    /** "" means whisper detects the language itself; nothing stored follows the phone language. */
    fun whisperLang(context: Context): String = WhisperLanguages.normalize(get(context, KEY_WHISPER_LANG))

    fun setWhisperLang(context: Context, code: String): Boolean = set(context, KEY_WHISPER_LANG, code)

    /**
     * All alarms, or null when the store could not be read – a failed read must
     * never look like "no alarms", or the next save erases them. Migrates the old
     * single alarm on first read.
     */
    @Synchronized
    fun alarms(context: Context): List<Alarm>? {
        val raw = try {
            getStrict(context, KEY_ALARMS)
        } catch (_: Throwable) {
            return null
        }
        if (raw != null) {
            val decoded = Alarms.decodeOrNull(raw)
            if (decoded == null) {
                // Keep unreadable data instead of overwriting it with an empty list on the next save.
                if (get(context, KEY_ALARMS_BACKUP) == null) set(context, KEY_ALARMS_BACKUP, raw)
                return emptyList()
            }
            return decoded
        }
        val migrated = try {
            readLegacyAlarm(context)
        } catch (_: Throwable) {
            return null
        }
        if (set(context, KEY_ALARMS, Alarms.encode(migrated))) {
            // Clear the old keys only after the new list is stored, so nothing is lost.
            LEGACY_ALARM_KEYS.forEach { set(context, it, "") }
        }
        return migrated
    }

    /** For read-only callers that only display alarms. */
    fun alarmsOrEmpty(context: Context): List<Alarm> = alarms(context).orEmpty()

    /** Returns false when the list could not be stored. */
    fun saveAlarms(context: Context, alarms: List<Alarm>): Boolean =
        set(context, KEY_ALARMS, Alarms.encode(alarms))

    private fun readLegacyAlarm(context: Context): List<Alarm> {
        if (LEGACY_ALARM_KEYS.none { getStrict(context, it) != null }) return emptyList()
        return listOf(
            Alarms.fromLegacy(
                enabled = getStrict(context, LEGACY_ALARM_ENABLED) == "1",
                startMinute = getStrict(context, LEGACY_ALARM_START)?.toIntOrNull()?.coerceIn(0, 1439) ?: 390,
                latestMinute = getStrict(context, LEGACY_ALARM_LATEST)?.toIntOrNull()?.coerceIn(0, 1439) ?: 420,
                smart = getStrict(context, LEGACY_ALARM_SMART) != "0",
            )
        )
    }
}
