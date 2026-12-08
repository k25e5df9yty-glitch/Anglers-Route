package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTideClockTest {
    @Test
    fun heightAxisCoversFractionalExtremesAndMatchesLabeledGridLines() {
        val axis = LiveTideHeightAxis(-3.4, 24.2)
        assertEquals(listOf(-4, 4, 12, 20, 28), axis.ticksCm)
        assertTrue(axis.fractionFromTop(24.2) in 0f..1f)
        assertTrue(axis.fractionFromTop(-3.4) in 0f..1f)
        assertEquals(0.25f, axis.fractionFromTop(20.0), 0f)
        assertEquals(0.5f, axis.fractionFromTop(12.0), 0f)
        assertEquals(0.75f, axis.fractionFromTop(4.0), 0f)
    }

    @Test
    fun flatNegativeTideStillHasFiveDistinctLabels() {
        val axis = LiveTideHeightAxis(-7.0, -7.0)
        assertEquals(listOf(-9, -8, -7, -6, -5), axis.ticksCm)
        assertEquals(0.5f, axis.fractionFromTop(-7.0), 0f)
    }

    @Test
    fun waitsOnlyUntilTheNextMinuteBoundary() {
        val midnight = 1_797_865_200_000L
        assertEquals(60_000L, millisUntilNextMinute(midnight))
        assertEquals(21_750L, millisUntilNextMinute(midnight + 38_250))
        assertEquals(1L, millisUntilNextMinute(midnight - 1))
    }

    @Test
    fun timeGridMarksSixHourIntervals() {
        val midnight = 1_797_865_200_000L
        val expectedTimes = listOf(0, 6, 12, 18, 24).map { hour ->
            liveTideDayFraction(midnight + hour * 3_600_000L, midnight)
        }
        assertEquals(expectedTimes, liveTideGridFractions)
        assertEquals(0f, liveTideGridFractions.first(), 0f)
        assertEquals(1f, liveTideGridFractions.last(), 0f)
        liveTideGridFractions.zipWithNext().forEach { (first, second) ->
            assertEquals(0.25f, second - first, 0f)
        }
    }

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
