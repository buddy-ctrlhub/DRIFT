package com.alaaalali.drift.health

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.alaaalali.drift.R
import java.time.Instant
import kotlin.math.roundToInt

data class HealthPhase(val startMs: Long, val endMs: Long, val stage: String)

data class HealthNight(
    val available: Boolean,
    val granted: Boolean,
    val phases: List<HealthPhase> = emptyList(),
    val avgHeartRate: Int? = null,
    val spo2: Double? = null,
    val respiratoryRate: Double? = null,
    val source: String? = null,
    /** Record types the user did not allow, by localized name. */
    val missing: List<String> = emptyList(),
)

data class SleepStageNow(val stage: String, val endMs: Long, val ageMinutes: Long)

/**
 * Read-only Health Connect access. Nothing is written to Health Connect and no
 * data leaves the device. When Health Connect or its data is missing the UI
 * shows that honestly instead of inventing phases or vitals.
 */
object HealthReader {
    const val SDK_UNAVAILABLE = 1
    const val SDK_UPDATE_REQUIRED = 2
    const val SDK_AVAILABLE = 3

    const val STAGE_AWAKE = 1
    const val STAGE_SLEEPING = 2
    const val STAGE_OUT_OF_BED = 3
    const val STAGE_LIGHT = 4
    const val STAGE_DEEP = 5
    const val STAGE_REM = 6

    private val SLEEP_PERMISSION: String get() = HealthPermission.getReadPermission(SleepSessionRecord::class)
    private val HEART_RATE_PERMISSION: String get() = HealthPermission.getReadPermission(HeartRateRecord::class)
    private val OXYGEN_PERMISSION: String get() = HealthPermission.getReadPermission(OxygenSaturationRecord::class)
    private val RESPIRATORY_PERMISSION: String get() = HealthPermission.getReadPermission(RespiratoryRateRecord::class)

    val permissions: Set<String>
        get() = setOf(
            SLEEP_PERMISSION,
            HEART_RATE_PERMISSION,
            OXYGEN_PERMISSION,
            RESPIRATORY_PERMISSION,
        )

    fun sdkStatus(context: Context): Int = try {
        HealthConnectClient.getSdkStatus(context)
    } catch (_: Throwable) {
        SDK_UNAVAILABLE
    }

    fun available(context: Context): Boolean = sdkStatus(context) == SDK_AVAILABLE

    private fun clientOrNull(context: Context): HealthConnectClient? =
        if (!available(context)) null else try {
            HealthConnectClient.getOrCreate(context)
        } catch (_: Throwable) {
            null
        }

    private suspend fun grantedAll(c: HealthConnectClient, perms: Set<String>): Boolean = try {
        c.permissionController.getGrantedPermissions().containsAll(perms)
    } catch (_: Throwable) {
        false
    }

    /** Smart wake only needs sleep stages; the vitals are report-only. */
    suspend fun hasSleepPermission(context: Context): Boolean {
        val c = clientOrNull(context) ?: return false
        return grantedAll(c, setOf(SLEEP_PERMISSION))
    }

    fun missingNames(context: Context, granted: Set<String>): List<String> = buildList {
        if (SLEEP_PERMISSION !in granted) add(context.getString(R.string.health_missing_sleep))
        if (HEART_RATE_PERMISSION !in granted) add(context.getString(R.string.health_missing_heart_rate))
        if (OXYGEN_PERMISSION !in granted) add(context.getString(R.string.health_missing_spo2))
        if (RESPIRATORY_PERMISSION !in granted) add(context.getString(R.string.health_missing_respiratory))
    }

    /** Granted subset of [permissions]; empty when nothing is allowed or readable. */
    suspend fun grantedPermissions(context: Context): Set<String> {
        val c = clientOrNull(context) ?: return emptySet()
        return try {
            c.permissionController.getGrantedPermissions().intersect(permissions)
        } catch (_: Throwable) {
            emptySet()
        }
    }

    /** Stable stage key; the UI maps it to the current language. */
    fun stageKey(stage: Int): String = when (stage) {
        STAGE_AWAKE -> "awake"
        STAGE_SLEEPING -> "sleep"
        STAGE_OUT_OF_BED -> "out_of_bed"
        STAGE_LIGHT -> "light"
        STAGE_DEEP -> "deep"
        STAGE_REM -> "rem"
        else -> "sleep"
    }

    private fun sourceLabel(origin: DataOrigin?): String? = try {
        origin?.packageName
    } catch (_: Throwable) {
        null
    }

    /** Reads Health Connect data around one recorded night. Missing data is reported, never faked. */
    suspend fun readNight(context: Context, startMs: Long, endMs: Long): HealthNight {
        if (!available(context)) return HealthNight(available = false, granted = false)
        if (endMs <= startMs) return HealthNight(available = true, granted = false)
        val c = clientOrNull(context) ?: return HealthNight(available = false, granted = false)
        val granted = try {
            c.permissionController.getGrantedPermissions()
        } catch (_: Throwable) {
            emptySet()
        }
        // Each record type is granted separately: read what is allowed instead of nothing.
        if (granted.none { it in permissions }) return HealthNight(available = true, granted = false)
        val missing = missingNames(context, granted)

        // Sleep sessions may start before the recording, but vitals must be
        // inside it: averaging an hour of data outside the night was wrong.
        val paddedFilter = TimeRangeFilter.between(
            Instant.ofEpochMilli(startMs - 60 * 60 * 1000L),
            Instant.ofEpochMilli(endMs + 60 * 60 * 1000L),
        )
        val sessionFilter = TimeRangeFilter.between(Instant.ofEpochMilli(startMs), Instant.ofEpochMilli(endMs))
        val phases = mutableListOf<HealthPhase>()
        var source: String? = null
        var avgHr: Int? = null
        var spo2: Double? = null
        var resp: Double? = null

        try {
            val sleep = c.readRecords(ReadRecordsRequest(recordType = SleepSessionRecord::class, timeRangeFilter = paddedFilter))
            for (rec in sleep.records) {
                if (source == null) source = sourceLabel(rec.metadata.dataOrigin)
                for (st in rec.stages) {
                    // Clip to the recorded night: the report must not show phases
                    // from outside it.
                    val from = maxOf(st.startTime.toEpochMilli(), startMs)
                    val to = minOf(st.endTime.toEpochMilli(), endMs)
                    if (to > from) phases += HealthPhase(from, to, stageKey(st.stage))
                }
            }
        } catch (_: Throwable) {
        }
        try {
            val hr = c.readRecords(ReadRecordsRequest(recordType = HeartRateRecord::class, timeRangeFilter = sessionFilter))
            if (source == null) source = hr.records.firstOrNull()?.let { sourceLabel(it.metadata.dataOrigin) }
            val bpm = hr.records.flatMap { it.samples }.map { it.beatsPerMinute }.filter { it in 25..220 }
            if (bpm.isNotEmpty()) avgHr = bpm.average().roundToInt()
        } catch (_: Throwable) {
        }
        try {
            val ox = c.readRecords(ReadRecordsRequest(recordType = OxygenSaturationRecord::class, timeRangeFilter = sessionFilter))
            if (source == null) source = ox.records.firstOrNull()?.let { sourceLabel(it.metadata.dataOrigin) }
            val vals = ox.records.map { it.percentage.value }.filter { it in 50.0..100.0 }
            if (vals.isNotEmpty()) spo2 = vals.average()
        } catch (_: Throwable) {
        }
        try {
            val rr = c.readRecords(ReadRecordsRequest(recordType = RespiratoryRateRecord::class, timeRangeFilter = sessionFilter))
            if (source == null) source = rr.records.firstOrNull()?.let { sourceLabel(it.metadata.dataOrigin) }
            val vals = rr.records.map { it.rate }.filter { it in 4.0..60.0 }
            if (vals.isNotEmpty()) resp = vals.average()
        } catch (_: Throwable) {
        }
        phases.sortBy { it.startMs }
        return HealthNight(
            available = true,
            granted = true,
            phases = phases,
            avgHeartRate = avgHr,
            spo2 = spo2,
            respiratoryRate = resp,
            source = source,
            missing = missing,
        )
    }

    /**
     * Latest sleep stage near now, used by the smart alarm. Returns null when
     * there is no permission or no fresh stage (older than 45 minutes).
     */
    suspend fun latestStage(context: Context): SleepStageNow? {
        val c = clientOrNull(context) ?: return null
        val granted = try {
            c.permissionController.getGrantedPermissions().contains(SLEEP_PERMISSION)
        } catch (_: Throwable) {
            false
        }
        if (!granted) return null
        val now = System.currentTimeMillis()
        return try {
            val res = c.readRecords(
                ReadRecordsRequest(
                    recordType = SleepSessionRecord::class,
                    timeRangeFilter = TimeRangeFilter.between(
                        Instant.ofEpochMilli(now - 6 * 3600_000L),
                        Instant.ofEpochMilli(now + 60_000L),
                    ),
                )
            )
            val stages = res.records.flatMap { it.stages }
                .filter { it.startTime.toEpochMilli() <= now + 60_000L }
                .sortedBy { it.endTime }
            val last = stages.lastOrNull() ?: return null
            val ageMs = now - last.endTime.toEpochMilli()
            if (ageMs > 45 * 60_000L) null else SleepStageNow(stageKey(last.stage), last.endTime.toEpochMilli(), ageMs / 60_000L)
        } catch (_: Throwable) {
            null
        }
    }
}
