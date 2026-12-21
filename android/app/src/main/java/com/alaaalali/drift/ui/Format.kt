package com.alaaalali.drift.ui

import android.content.Context
import com.alaaalali.drift.R
import com.alaaalali.drift.data.UiNight
import java.text.DateFormat
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun fmtMinuteOfDay(minute: Int): String {
    val m = ((minute % 1440) + 1440) % 1440
    return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
}

fun fmtTime(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

/** Short date in the UI locale: day/month order follows the language, not a fixed pattern. */
fun fmtDate(ms: Long, locale: Locale = Locale.getDefault()): String =
    DateFormat.getDateInstance(DateFormat.SHORT, locale).format(Date(ms))

fun fmtDateTime(ms: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, Locale.getDefault()).format(Date(ms))

/** Short weekday in [locale] order (Monday first), so the chart follows the UI language. */
fun fmtWeekdayShort(ms: Long, locale: Locale = Locale.getDefault()): String {
    val day = Calendar.getInstance().apply { timeInMillis = ms }.get(Calendar.DAY_OF_WEEK)
    // German CLDR data has "Mo."; the chart wants "Mo".
    return DateFormatSymbols(locale).shortWeekdays[day].removeSuffix(".")
}

/**
 * One axis label per day: the short date, replaced by weekday plus start time
 * when the same date appears more than once, so labels stay distinguishable.
 */
fun chartDayLabels(daysMs: List<Long>, locale: Locale = Locale.getDefault()): List<String> {
    val dates = daysMs.map { fmtDate(it, locale) }
    val repeated = dates.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
    return daysMs.mapIndexed { i, ms ->
        if (dates[i] in repeated) "${fmtWeekdayShort(ms, locale)}\n${fmtTime(ms)}" else dates[i]
    }
}

/** Chart input: finished nights only, newest seven, oldest first. */
fun chartNights(nights: List<UiNight>): List<UiNight> =
    nights.filter { it.status == "done" }.take(7).reversed()

/** "1 Std 5 Min", "42 Min" or "< 1 Min", in the UI language. */
fun fmtDurationMs(context: Context, ms: Long): String {
    val mins = ms.coerceAtLeast(0L) / 60_000L
    return when {
        mins >= 60 -> context.getString(R.string.format_duration_hours, (mins / 60).toInt(), (mins % 60).toInt())
        mins >= 1 -> context.getString(R.string.format_duration_minutes, mins.toInt())
        else -> context.getString(R.string.format_duration_under_minute)
    }
}

/** Compact form for tight spots, with the units of the UI language: "7 h 12" or "42 min". */
fun fmtDurationShort(context: Context, ms: Long): String {
    val h = ms.coerceAtLeast(0L) / 3_600_000
    val m = (ms.coerceAtLeast(0L) % 3_600_000) / 60_000
    return if (h > 0) context.getString(R.string.format_short_hours, h.toInt(), m.toInt())
    else context.getString(R.string.format_short_minutes, m.toInt())
}

fun fmtOffset(ms: Long): String {
    val s = ms.coerceAtLeast(0L) / 1000L
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, sec)
    else String.format(Locale.US, "%02d:%02d", m, sec)
}

fun fmtPercent(context: Context, x: Double): String =
    context.getString(R.string.format_percent, (x.coerceIn(0.0, 1.0) * 100).toInt())

fun fmtSeconds(ms: Long): String = String.format(Locale.getDefault(), "%.1f s", ms.coerceAtLeast(0L) / 1000.0)
