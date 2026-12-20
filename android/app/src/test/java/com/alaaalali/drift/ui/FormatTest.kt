package com.alaaalali.drift.ui

import java.util.Calendar
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormatTest {
    private fun at(year: Int, month: Int, day: Int, hour: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, 0)
        }.timeInMillis

    @Test
    fun `weekday mapping starts on monday`() {
        assertEquals("Mo", fmtWeekdayShort(at(2026, 12, 14, 12), Locale.GERMAN))
        assertEquals("Sa", fmtWeekdayShort(at(2026, 12, 19, 12), Locale.GERMAN))
    }

    @Test
    fun `short date follows the locale order`() {
        val ms = at(2026, 12, 18, 23)
        assertTrue(fmtDate(ms, Locale.GERMAN).startsWith("18.12"))
        assertTrue(fmtDate(ms, Locale.US).startsWith("12/18"))
    }

    @Test
    fun `distinct days keep the plain short date`() {
        val labels = chartDayLabels(listOf(at(2026, 12, 18, 23), at(2026, 12, 19, 22)), Locale.GERMAN)
        assertTrue(labels[0].startsWith("18.12"))
        assertTrue(labels[1].startsWith("19.12"))
    }

    @Test
    fun `repeated day gets weekday and start time`() {
        val labels = chartDayLabels(
            listOf(at(2026, 12, 19, 1), at(2026, 12, 19, 23), at(2026, 12, 18, 22)),
            Locale.GERMAN,
        )
        assertEquals("Sa\n01:00", labels[0])
        assertEquals("Sa\n23:00", labels[1])
        assertTrue(labels[2].startsWith("18.12"))
    }
}
