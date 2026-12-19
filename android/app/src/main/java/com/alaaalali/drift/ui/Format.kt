package com.alaaalali.drift.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun fmtMinuteOfDay(minute: Int): String {
    val m = ((minute % 1440) + 1440) % 1440
    return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
}

fun fmtTime(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

fun fmtDate(ms: Long): String = SimpleDateFormat("dd.MM.", Locale.getDefault()).format(Date(ms))

fun fmtDateTime(ms: Long): String = SimpleDateFormat("dd.MM., HH:mm", Locale.getDefault()).format(Date(ms))

private val WeekdaysShort = arrayOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

fun fmtWeekdayShort(ms: Long): String {
    val day = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_WEEK)
    return WeekdaysShort[(day + 5) % 7]
}

/**
 * One axis label per day: the short date, replaced by weekday plus start time
 * when the same date appears more than once, so labels stay distinguishable.
 */
fun chartDayLabels(daysMs: List<Long>): List<String> {
    val dates = daysMs.map { fmtDate(it) }
    val repeated = dates.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    return daysMs.mapIndexed { i, ms ->
        if (dates[i] in repeated) "${fmtWeekdayShort(ms)}\n${fmtTime(ms)}" else dates[i]
    }
}

/** "1 Std 5 Min", "42 Min" or "< 1 Min". */
fun fmtDurationMs(ms: Long): String {
    val mins = ms.coerceAtLeast(0L) / 60_000L
    return when {
        mins >= 60 -> "${mins / 60} Std ${mins % 60} Min"
        mins >= 1 -> "$mins Min"
        else -> "< 1 Min"
    }
}

/** Compact form for tight spots: "7 h 12" or "42 min". */
fun fmtDurationShort(ms: Long): String {
    val h = ms.coerceAtLeast(0L) / 3_600_000
    val m = (ms.coerceAtLeast(0L) % 3_600_000) / 60_000
    return if (h > 0) "$h h $m" else "$m min"
}

fun fmtOffset(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000L
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%02d:%02d", m, sec)
}

fun fmtPercent(x: Double): String = "${(x.coerceIn(0.0, 1.0) * 100).toInt()} %"

fun fmtSeconds(ms: Long): String = String.format(Locale.GERMAN, "%.1f s", ms.coerceAtLeast(0L) / 1000.0)
