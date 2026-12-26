package com.alaaalali.drift.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AlarmsTest {

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis

    private fun cal(ms: Long): Calendar = Calendar.getInstance().apply { timeInMillis = ms }

    private fun alarm(
        start: Int = 390,
        window: Int = 20,
        days: AlarmDays = AlarmDays.DAILY,
        enabled: Boolean = true,
        smart: Boolean = true,
    ) = Alarm(
        id = "a1",
        startMinute = start,
        windowMinutes = window,
        days = days,
        tone = "alarm",
        enabled = enabled,
        smart = smart,
    )

    // 2026-12-19 is a Saturday.
    @Test
    fun dailyUsesTodayWhenWindowIsAhead() {
        val w = Alarms.nextWindow(alarm(), at(2026, 12, 19, 5, 0))
        val c = cal(w.startMs)
        assertEquals(19, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(6, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(30, c.get(Calendar.MINUTE))
        assertEquals(20 * 60_000L, w.latestMs - w.startMs)
    }

    @Test
    fun dailyKeepsWindowAtItsStart() {
        val w = Alarms.nextWindow(alarm(), at(2026, 12, 19, 6, 30))
        assertEquals(19, cal(w.startMs).get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun dailyRollsOverWhenWindowIsOver() {
        val w = Alarms.nextWindow(alarm(), at(2026, 12, 19, 7, 0))
        val c = cal(w.startMs)
        assertEquals(20, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(6, c.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun weekdaysSkipTheWeekend() {
        val w = Alarms.nextWindow(alarm(days = AlarmDays.WEEKDAYS), at(2026, 12, 19, 8, 0))
        val c = cal(w.startMs)
        assertEquals(Calendar.MONDAY, c.get(Calendar.DAY_OF_WEEK))
        assertEquals(21, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(6, c.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun weekendSkipsTheWeekdays() {
        val w = Alarms.nextWindow(alarm(days = AlarmDays.WEEKEND), at(2026, 12, 14, 8, 0))
        val c = cal(w.startMs)
        assertEquals(Calendar.SATURDAY, c.get(Calendar.DAY_OF_WEEK))
        assertEquals(19, c.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun onceUsesTheNextOccurrenceWithoutDayMask() {
        val w = Alarms.nextWindow(alarm(days = AlarmDays.ONCE), at(2026, 12, 19, 8, 0))
        val c = cal(w.startMs)
        assertEquals(20, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(Calendar.SUNDAY, c.get(Calendar.DAY_OF_WEEK))
    }

    @Test
    fun windowAcrossMidnightEndsOnTheNextDay() {
        val w = Alarms.nextWindow(alarm(start = 23 * 60 + 50), at(2026, 12, 19, 23, 55))
        val c = cal(w.latestMs)
        assertEquals(20, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(10, c.get(Calendar.MINUTE))
    }

    @Test
    fun windowAcrossMidnightIsStillFoundJustAfterMidnight() {
        val w = Alarms.nextWindow(alarm(start = 23 * 60 + 50), at(2026, 12, 20, 0, 5))
        val c = cal(w.startMs)
        assertEquals(19, c.get(Calendar.DAY_OF_MONTH))
        assertEquals(23, c.get(Calendar.HOUR_OF_DAY))
        assertEquals(50, c.get(Calendar.MINUTE))
    }

    @Test
    fun skipCurrentMovesToTheNextDay() {
        val now = at(2026, 12, 19, 6, 35)
        assertEquals(19, cal(Alarms.nextWindow(alarm(), now).startMs).get(Calendar.DAY_OF_MONTH))
        assertEquals(20, cal(Alarms.nextWindow(alarm(), now, skipCurrent = true).startMs).get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun lateCheckStillFindsTheWindowThatJustPassed() {
        val grace = 10 * 60_000L
        assertNull(Alarms.justPassedWindow(alarm(), at(2026, 12, 19, 6, 35), grace))
        val late = Alarms.justPassedWindow(alarm(), at(2026, 12, 19, 6, 53), grace)
        assertEquals(19, cal(late!!.startMs).get(Calendar.DAY_OF_MONTH))
        assertNull(Alarms.justPassedWindow(alarm(), at(2026, 12, 19, 7, 5), grace))
    }

    @Test
    fun queuedEditsApplyToTheLatestList() {
        val a = alarm().copy(id = "a", enabled = false)
        val b = alarm().copy(id = "b", enabled = false)
        // Two taps in flight both start from the same captured list.
        var latest = listOf(a, b)
        latest = Alarms.applyEdit(latest, AlarmEdit.Toggle("a", true))
        latest = Alarms.applyEdit(latest, AlarmEdit.Toggle("b", true))
        assertTrue(latest.first { it.id == "a" }.enabled)
        assertTrue(latest.first { it.id == "b" }.enabled)
    }

    @Test
    fun upsertReplacesByIdAndAppendsNew() {
        val a = alarm().copy(id = "a", startMinute = 400)
        val b = alarm().copy(id = "b")
        val replaced = Alarms.applyEdit(listOf(a, b), AlarmEdit.Upsert(a.copy(startMinute = 500)))
        assertEquals(2, replaced.size)
        assertEquals(500, replaced.first { it.id == "a" }.startMinute)
        val added = Alarms.applyEdit(listOf(a), AlarmEdit.Upsert(b))
        assertEquals(listOf("a", "b"), added.map { it.id })
    }

    @Test
    fun deleteRemovesOnlyThatAlarm() {
        val a = alarm().copy(id = "a")
        val b = alarm().copy(id = "b")
        assertEquals(listOf("b"), Alarms.applyEdit(listOf(a, b), AlarmEdit.Delete("a")).map { it.id })
    }

    @Test
    fun springDstKeepsTheAlarmTime() {
        val original = java.util.TimeZone.getDefault()
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Berlin"))
            // 2026-03-29 02:00 -> 03:00 in Europe/Berlin; 2026-03-30 is after the change.
            val w = Alarms.nextWindow(alarm(start = 2 * 60 + 30), at(2026, 3, 30, 10, 0))
            val c = cal(w.startMs)
            assertEquals(31, c.get(Calendar.DAY_OF_MONTH))
            assertEquals(2, c.get(Calendar.HOUR_OF_DAY))
            assertEquals(30, c.get(Calendar.MINUTE))
        } finally {
            java.util.TimeZone.setDefault(original)
        }
    }

    @Test
    fun aLateLoadDoesNotOverwriteANewerSave() {
        assertTrue(Alarms.isLoadFresh(loadStarted = 2, saveGeneration = 2))
        // The load started before the save: its result is outdated.
        assertFalse(Alarms.isLoadFresh(loadStarted = 1, saveGeneration = 2))
    }

    @Test
    fun decodeOrNullRejectsAPartiallyCorruptList() {
        // One bad entry must not silently drop an alarm on the next save.
        assertNull(Alarms.decodeOrNull("[{\"id\":\"a\",\"startMinute\":390},{\"id\":\"b\",\"startMinute\":\"nope\"}]"))
        assertNull(Alarms.decodeOrNull("[{\"id\":\"a\",\"startMinute\":390},42]"))
    }

    @Test
    fun latestMinuteWrapsAroundMidnight() {
        assertEquals(10, Alarm(id = "x", startMinute = 1430, windowMinutes = 20).latestMinute)
    }

    @Test
    fun normalizeWindowOnlyAllowsTenTwentyThirty() {
        assertEquals(listOf(10, 20, 30), Alarms.WINDOWS)
        assertEquals(10, Alarms.normalizeWindow(12))
        assertEquals(20, Alarms.normalizeWindow(18))
        assertEquals(30, Alarms.normalizeWindow(27))
        for (m in -5..100) assertTrue(Alarms.normalizeWindow(m) in Alarms.WINDOWS)
    }

    @Test
    fun encodeDecodeRoundtrip() {
        val input = listOf(
            alarm(),
            Alarm(
                id = "id-\"x\"",
                startMinute = 1310,
                windowMinutes = 30,
                days = AlarmDays.WEEKEND,
                tone = "a\"b\\c\n",
                enabled = false,
                smart = false,
            ),
        )
        assertEquals(input, Alarms.decode(Alarms.encode(input)))
    }

    @Test
    fun daysUseStableKeysIndependentOfEnumNames() {
        val json = Alarms.encode(listOf(alarm(days = AlarmDays.WEEKDAYS)))
        assertTrue(json.contains("\"days\":\"mo_fr\""))
        assertEquals(AlarmDays.WEEKDAYS, Alarms.decode(json).single().days)
        assertEquals(AlarmDays.ONCE, Alarms.decode("[{\"id\":\"x\",\"startMinute\":1,\"days\":\"once\"}]").single().days)
    }

    @Test
    fun decodeEmptyOrGarbageReturnsEmptyList() {
        assertEquals(emptyList<Alarm>(), Alarms.decode(null))
        assertEquals(emptyList<Alarm>(), Alarms.decode(""))
        assertEquals(emptyList<Alarm>(), Alarms.decode("not json"))
        assertEquals(emptyList<Alarm>(), Alarms.decode("{}"))
        assertEquals(emptyList<Alarm>(), Alarms.decode("[1,2]"))
        assertEquals(emptyList<Alarm>(), Alarms.decode("[{\"id\":\"x\",\"startMinute\":\"nope\"}]"))
    }

    @Test
    fun decodeOrNullDistinguishesCorruptFromEmpty() {
        assertNull(Alarms.decodeOrNull(null))
        assertNull(Alarms.decodeOrNull("not json"))
        assertEquals(emptyList<Alarm>(), Alarms.decodeOrNull("[]"))
    }

    @Test
    fun decodeClampsInvalidFieldsAndDefaultsFlagsToOff() {
        val raw = "[{\"id\":\"x\",\"startMinute\":5000,\"windowMinutes\":25,\"days\":\"UNKNOWN\",\"enabled\":\"ja\"}]"
        val a = Alarms.decode(raw).single()
        assertEquals(1439, a.startMinute)
        assertEquals(20, a.windowMinutes)
        assertEquals(AlarmDays.DAILY, a.days)
        assertEquals("alarm", a.tone)
        assertFalse(a.enabled)
        assertFalse(a.smart)
    }

    @Test
    fun legacyMigrationMapsOneDailyAlarm() {
        val a = Alarms.fromLegacy(enabled = true, startMinute = 390, latestMinute = 420, smart = false)
        assertEquals(390, a.startMinute)
        assertEquals(30, a.windowMinutes)
        assertEquals(AlarmDays.DAILY, a.days)
        assertTrue(a.enabled)
        assertEquals(false, a.smart)
        assertTrue(a.id.isNotBlank())
    }

    @Test
    fun legacyMigrationNormalisesZeroLengthWindow() {
        val a = Alarms.fromLegacy(enabled = false, startMinute = 390, latestMinute = 390, smart = true)
        assertEquals(30, a.windowMinutes)
        assertEquals(false, a.enabled)
    }

    @Test
    fun nextAlarmPicksSoonestEnabledAlarmInsteadOfFirst() {
        val later = alarm(start = 8 * 60, enabled = true).copy(id = "later")
        val disabled = alarm(start = 5 * 60, enabled = false).copy(id = "off")
        val sooner = alarm(start = 6 * 60 + 30, enabled = true).copy(id = "sooner")
        val picked = Alarms.nextAlarm(listOf(later, disabled, sooner), at(2026, 12, 19, 4, 0))
        assertEquals("sooner", picked?.id)
    }

    @Test
    fun nextAlarmSkipsAlreadyRungOnceAlarm() {
        val now = at(2026, 12, 19, 6, 35)
        val once = alarm(start = 6 * 60 + 30, days = AlarmDays.ONCE, enabled = true).copy(id = "once")
        val daily = alarm(start = 8 * 60, days = AlarmDays.DAILY, enabled = true).copy(id = "daily")
        val picked = Alarms.nextAlarm(listOf(once, daily), now, lastRings = mapOf("once" to now))
        assertEquals("daily", picked?.id)
    }
}
