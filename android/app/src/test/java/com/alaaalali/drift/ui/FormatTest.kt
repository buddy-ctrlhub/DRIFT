package com.alaaalali.drift.ui

import java.util.Calendar
import java.util.Locale
import org.junit.Assert.assertEquals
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
    fun `distinct days keep the plain short date`() {
        val labels = chartDayLabels(listOf(at(2026, 12, 18, 23), at(2026, 12, 19, 22)), Locale.GERMAN)
        assertEquals(listOf("18.12.", "19.12."), labels)
    }

    @Test
    fun `repeated day gets weekday and start time`() {
        val labels = chartDayLabels(
            listOf(at(2026, 12, 19, 1), at(2026, 12, 19, 23), at(2026, 12, 18, 22)),
            Locale.GERMAN,
        )
        assertEquals(listOf("Sa\n01:00", "Sa\n23:00", "18.12."), labels)
    }
}
