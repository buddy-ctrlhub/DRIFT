package com.alaaalali.drift.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class BottomNavTest {
    @Test
    fun `every route maps to its section tab`() {
        assertEquals(NavTab.Home, navTabForRoute("home"))
        assertEquals(NavTab.Home, navTabForRoute("sleepSetup"))
        assertEquals(NavTab.Alarm, navTabForRoute("alarm"))
        assertEquals(NavTab.Trends, navTabForRoute("trends"))
        assertEquals(NavTab.Trends, navTabForRoute("report"))
        assertEquals(NavTab.More, navTabForRoute("settings"))
    }

    @Test
    fun `unknown route falls back to home`() {
        assertEquals(NavTab.Home, navTabForRoute("somethingElse"))
    }
}
