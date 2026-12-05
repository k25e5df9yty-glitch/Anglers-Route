package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RoutePositionTest {
    @Test
    fun returnsOnlyAnActualNearbySample() {
        val first = point(1_000)
        val last = point(9_000)

        assertEquals(first, recordedPositionAt(listOf(first, last), 3_000))
        assertEquals(last, recordedPositionAt(listOf(first, last), 8_000))
        assertNull(recordedPositionAt(listOf(first, last), 10_000))
    }

    @Test
    fun omitsTheCursorInsideAnExplicitOrLongGap() {
        val first = point(1_000)
        val explicitBreak = point(5_000, breakBefore = true)
        val late = point(55_000)

        assertNull(recordedPositionAt(listOf(first, explicitBreak), 2_000))
        assertNull(recordedPositionAt(listOf(first, late), 2_000))
        assertEquals(explicitBreak, recordedPositionAt(listOf(first, explicitBreak), 5_000))
    }

    private fun point(at: Long, breakBefore: Boolean = false) =
        TrackPoint(at, Coordinate(35.0, 139.0), 5f, 1f, CarState.DISCONNECTED, breakBefore)
}
