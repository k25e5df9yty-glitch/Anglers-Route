package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTideClockTest {
    @Test
    fun alignsCurrentTimeWithTheEntireJapaneseDay() {
        val midnight = 1_797_865_200_000L
        assertEquals(0f, liveTideDayFraction(midnight, midnight), 0f)
        assertEquals(.5f, liveTideDayFraction(midnight + 43_200_000, midnight), 0f)
        val elevenPm = liveTideDayFraction(midnight + 82_800_000, midnight)
        val lastMinute = liveTideDayFraction(midnight + 86_340_000, midnight)
        assertTrue(lastMinute > elevenPm && lastMinute < 1f)
        assertEquals(1f, liveTideDayFraction(midnight + 86_400_000, midnight), 0f)
    }
}
