package com.alaaalali.drift.data

import java.util.Calendar
import java.util.UUID
import kotlin.math.abs

/** Day masks. [key] is the persisted format and must stay stable. */
enum class AlarmDays(val key: String) {
    WEEKDAYS("mo_fr"),
    WEEKEND("sa_so"),
    DAILY("daily"),
    ONCE("once"),
}

data class Alarm(
    val id: String,
    val startMinute: Int,
    val windowMinutes: Int = 20,
    val days: AlarmDays = AlarmDays.DAILY,
    val tone: String = "alarm",
    val enabled: Boolean = true,
    val smart: Boolean = true,
) {
    val latestMinute: Int get() = (startMinute + windowMinutes) % 1440
}

/**
 * One alarm edit. Saves are async, so an edit is applied to the newest list
 * instead of the list captured when the row was composed.
 */
sealed interface AlarmEdit {
    data class Toggle(val id: String, val enabled: Boolean) : AlarmEdit
    data class Upsert(val alarm: Alarm) : AlarmEdit
    data class Delete(val id: String) : AlarmEdit
}

/**
 * Pure alarm logic: JSON codec, legacy migration and the day-masked next
 * window. No Android imports, so it runs as a JVM unit test.
 */
object Alarms {
    val WINDOWS = listOf(10, 20, 30)

    data class Window(val startMs: Long, val latestMs: Long)

    fun normalizeWindow(minutes: Int): Int =
        WINDOWS.minByOrNull { abs(it - minutes) } ?: 20

    fun matchesDay(days: AlarmDays, dayOfWeek: Int): Boolean = when (days) {
        AlarmDays.WEEKDAYS -> dayOfWeek in Calendar.MONDAY..Calendar.FRIDAY
        AlarmDays.WEEKEND -> dayOfWeek == Calendar.SATURDAY || dayOfWeek == Calendar.SUNDAY
        AlarmDays.DAILY, AlarmDays.ONCE -> true
    }

    /** Next window for one alarm, honouring its day mask. [skipCurrent] is used right after ringing. */
    fun nextWindow(alarm: Alarm, nowMs: Long, skipCurrent: Boolean = false): Window {
        val windowMs = normalizeWindow(alarm.windowMinutes) * 60_000L
        val hour = (alarm.startMinute / 60).coerceIn(0, 23)
        val minute = (alarm.startMinute % 60).coerceIn(0, 59)
        val cal = Calendar.getInstance().apply {
            timeInMillis = nowMs
            setAlarmTime(this, hour, minute)
        }
        // Start yesterday so a window that crosses midnight is still found just after 00:00.
        cal.add(Calendar.DAY_OF_YEAR, -1)
        setAlarmTime(cal, hour, minute)
        repeat(9) {
            val start = cal.timeInMillis
            val latest = start + windowMs
            val dayOk = matchesDay(alarm.days, cal.get(Calendar.DAY_OF_WEEK))
            val timeOk = if (skipCurrent) nowMs < start else nowMs < latest
            if (dayOk && timeOk) return Window(start, latest)
            cal.add(Calendar.DAY_OF_YEAR, 1)
            // DST: add() keeps the normalized time (02:30 becomes 03:30 on the
            // spring-forward day and would stay 03:30 for every later day).
            setAlarmTime(cal, hour, minute)
        }
        return Window(cal.timeInMillis, cal.timeInMillis + windowMs)
    }

    private fun setAlarmTime(cal: Calendar, hour: Int, minute: Int) {
        cal.set(Calendar.HOUR_OF_DAY, hour)
        cal.set(Calendar.MINUTE, minute)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
    }

    /** Next upcoming enabled alarm across [alarms], matching AlarmScreen and AlarmScheduler. */
    fun nextAlarm(
        alarms: List<Alarm>,
        nowMs: Long,
        lastRings: Map<String, Long> = emptyMap(),
        smartCapable: Boolean = false,
    ): Alarm? = alarms
        .filter { a ->
            if (!a.enabled) return@filter false
            val w = nextWindow(a, nowMs)
            !(a.days == AlarmDays.ONCE && (lastRings[a.id] ?: 0L) >= w.startMs)
        }
        .minByOrNull { a ->
            var w = nextWindow(a, nowMs)
            if ((lastRings[a.id] ?: 0L) >= w.startMs) w = nextWindow(a, nowMs, skipCurrent = true)
            if (a.smart && smartCapable) w.startMs else w.latestMs
        }

    /**
     * The window that ended at most [graceMs] ago, or null. [nextWindow] already
     * rolls over at the latest time, so a late check has to look one grace back.
     */
    fun justPassedWindow(alarm: Alarm, nowMs: Long, graceMs: Long): Window? {
        val w = nextWindow(alarm, nowMs - graceMs)
        return if (nowMs in w.latestMs..(w.latestMs + graceMs)) w else null
    }

    /** True when a load that started at [loadStarted] was not overtaken by a save. */
    fun isLoadFresh(loadStarted: Int, saveGeneration: Int): Boolean = loadStarted == saveGeneration

    /** Applies [edit] to [list]; callers pass the current list, so queued saves compose. */
    fun applyEdit(list: List<Alarm>, edit: AlarmEdit): List<Alarm> = when (edit) {
        is AlarmEdit.Toggle -> list.map { if (it.id == edit.id) it.copy(enabled = edit.enabled) else it }
        is AlarmEdit.Upsert ->
            if (list.any { it.id == edit.alarm.id }) list.map { if (it.id == edit.alarm.id) edit.alarm else it }
            else list + edit.alarm
        is AlarmEdit.Delete -> list.filterNot { it.id == edit.id }
    }

    /** Maps the old single-alarm settings to one daily alarm. */
    fun fromLegacy(enabled: Boolean, startMinute: Int, latestMinute: Int, smart: Boolean): Alarm {
        val start = startMinute.coerceIn(0, 1439)
        var latest = latestMinute.coerceIn(0, 1439)
        if (latest == start) latest = (start + 30) % 1440
        val window = if (latest > start) latest - start else latest - start + 1440
        return Alarm(
            id = UUID.randomUUID().toString(),
            startMinute = start,
            windowMinutes = normalizeWindow(window),
            days = AlarmDays.DAILY,
            enabled = enabled,
            smart = smart,
        )
    }

    fun encode(alarms: List<Alarm>): String = buildString {
        append('[')
        alarms.forEachIndexed { i, a ->
            if (i > 0) append(',')
            append("{\"id\":").append(quote(a.id))
            append(",\"startMinute\":").append(a.startMinute.coerceIn(0, 1439))
            append(",\"windowMinutes\":").append(normalizeWindow(a.windowMinutes))
            append(",\"days\":").append(quote(a.days.key))
            append(",\"tone\":").append(quote(a.tone))
            append(",\"enabled\":").append(a.enabled)
            append(",\"smart\":").append(a.smart)
            append('}')
        }
        append(']')
    }

    /** Never null: a missing or broken value means no alarms. */
    fun decode(raw: String?): List<Alarm> = decodeOrNull(raw) ?: emptyList()

    /** null when the stored value is not a readable alarm array, so callers can keep the raw data. */
    fun decodeOrNull(raw: String?): List<Alarm>? {
        if (raw == null) return null
        if (raw.isBlank()) return emptyList()
        return try {
            val root = Json.parse(raw) as? List<*> ?: return null
            // All or nothing: a partially readable list would silently drop the bad
            // entry on the next save instead of keeping the raw data as backup.
            root.map { item ->
                val map = item as? Map<*, *> ?: return null
                toAlarm(map) ?: return null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun toAlarm(m: Map<*, *>): Alarm? {
        val id = m["id"] as? String ?: return null
        val start = (m["startMinute"] as? Number)?.toInt()?.coerceIn(0, 1439) ?: return null
        val window = normalizeWindow((m["windowMinutes"] as? Number)?.toInt() ?: 20)
        val daysName = m["days"] as? String
        val days = AlarmDays.values().firstOrNull { it.key == daysName } ?: AlarmDays.DAILY
        return Alarm(
            id = id,
            startMinute = start,
            windowMinutes = window,
            days = days,
            tone = m["tone"] as? String ?: "alarm",
            // Unknown or missing flags must not silently enable an alarm.
            enabled = m["enabled"] as? Boolean ?: false,
            smart = m["smart"] as? Boolean ?: false,
        )
    }

    private fun quote(s: String): String = buildString {
        append('"')
        for (c in s) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append(String.format("\\u%04x", c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}

/** Minimal JSON reader for the alarm list; avoids an extra dependency. */
private object Json {
    fun parse(s: String): Any? = Parser(s).parse()

    private class Parser(private val s: String) {
        private var i = 0

        fun parse(): Any? {
            val v = value()
            ws()
            require(i == s.length) { "Trailing data at $i" }
            return v
        }

        private fun value(): Any? {
            ws()
            require(i < s.length) { "Unexpected end" }
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> array()
                '"' -> string()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> if (c == '-' || c.isDigit()) number() else fail()
            }
        }

        private fun obj(): Map<String, Any?> {
            val out = LinkedHashMap<String, Any?>()
            i++
            ws()
            if (peek() == '}') { i++; return out }
            while (true) {
                ws()
                val key = string()
                ws()
                require(s[i] == ':') { "Expected ':' at $i" }
                i++
                out[key] = value()
                ws()
                when (s[i]) {
                    ',' -> i++
                    '}' -> { i++; return out }
                    else -> fail()
                }
            }
        }

        private fun array(): List<Any?> {
            val out = mutableListOf<Any?>()
            i++
            ws()
            if (peek() == ']') { i++; return out }
            while (true) {
                out += value()
                ws()
                when (s[i]) {
                    ',' -> i++
                    ']' -> { i++; return out }
                    else -> fail()
                }
            }
        }

        private fun string(): String {
            require(peek() == '"') { "Expected string at $i" }
            i++
            val sb = StringBuilder()
            while (true) {
                require(i < s.length) { "Unterminated string" }
                when (val c = s[i++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(i < s.length) { "Unterminated escape" }
                        when (val e = s[i++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> {
                                require(i + 4 <= s.length) { "Bad unicode escape" }
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("Bad escape '$e' at $i")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun number(): Double {
            val start = i
            if (peek() == '-') i++
            while (i < s.length && (s[i].isDigit() || s[i] in ".eE+-")) i++
            return s.substring(start, i).toDoubleOrNull() ?: throw IllegalArgumentException("Bad number at $start")
        }

        private fun expect(word: String) {
            require(s.startsWith(word, i)) { "Expected $word at $i" }
            i += word.length
        }

        private fun peek(): Char = s[i]

        private fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        private fun fail(): Nothing = throw IllegalArgumentException("Unexpected '${s[i]}' at $i")
    }
}
