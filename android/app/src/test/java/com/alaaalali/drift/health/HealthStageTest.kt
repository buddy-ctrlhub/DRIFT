package com.alaaalali.drift.health

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pure mapping; runs on the JVM without Health Connect or a device. */
class HealthStageTest {

    @Test
    fun mapsEveryKnownStageToItsStableKey() {
        assertEquals("awake", HealthReader.stageKey(HealthReader.STAGE_AWAKE))
        assertEquals("sleep", HealthReader.stageKey(HealthReader.STAGE_SLEEPING))
        assertEquals("out_of_bed", HealthReader.stageKey(HealthReader.STAGE_OUT_OF_BED))
        assertEquals("light", HealthReader.stageKey(HealthReader.STAGE_LIGHT))
        assertEquals("deep", HealthReader.stageKey(HealthReader.STAGE_DEEP))
        assertEquals("rem", HealthReader.stageKey(HealthReader.STAGE_REM))
    }

    @Test
    fun unknownStageFallsBackToPlainSleep() {
        // Health Connect may add stages later; the report must not crash on them.
        assertEquals("sleep", HealthReader.stageKey(99))
    }
}
