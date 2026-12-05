package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MovementTest {
    @Test
    fun onlySelectedCarConnectionClassifiesDrivingAndFootUsesMeasuredSpeed() {
        assertEquals(Motion.CAR, classifyMotion(point(0, CarState.CONNECTED, 0f)))
        assertEquals(Motion.FOOT, classifyMotion(point(0, CarState.DISCONNECTED, 1.4f)))
        assertEquals(Motion.UNKNOWN, classifyMotion(point(0, CarState.DISCONNECTED, 0f)))
        assertEquals(Motion.UNKNOWN, classifyMotion(point(0, CarState.UNKNOWN, 12f)))
        assertEquals(Motion.UNKNOWN, classifyMotion(point(0, CarState.DISCONNECTED, 12f)))
        assertEquals(Motion.UNKNOWN, classifyMotion(point(0, CarState.DISCONNECTED, null)))
    }

    @Test
    fun gapStartsAfterThirtySeconds() {
        assertFalse(hasRouteGap(1_000, 31_000))
        assertTrue(hasRouteGap(1_000, 31_001))
    }

    @Test
    fun parkingCandidateUsesFirstAccurateStoppedPointAfterCarDisconnects() {
        val driving = point(1_000, CarState.CONNECTED, 3f)
        val gettingOut = point(6_000, CarState.DISCONNECTED, 0f)
        val walking = point(11_000, CarState.DISCONNECTED, 1f)
        val stillDisconnected = point(36_000, CarState.DISCONNECTED, 1f)

        assertEquals(
            listOf(ParkingCandidate(gettingOut.at, gettingOut.coordinate)),
            detectParking(listOf(driving, gettingOut, walking, stillDisconnected)),
        )
    }

    @Test
    fun trackingGapsInaccurateFixesAndUnknownStateDoNotCreateParking() {
        val driving = point(1_000, CarState.CONNECTED, 3f)
        val gettingOut = point(6_000, CarState.DISCONNECTED, 0f)
        val unknown = point(4_000, CarState.UNKNOWN, 1f)
        val stillDisconnected = point(36_000, CarState.DISCONNECTED, 1f)
        val afterGap = listOf(driving, gettingOut.copy(at = 31_001), stillDisconnected, stillDisconnected.copy(at = 61_001))

        assertTrue(detectParking(afterGap).isEmpty())
        assertTrue(detectParking(listOf(driving, gettingOut.copy(breakBefore = true), stillDisconnected)).isEmpty())
        assertTrue(detectParking(listOf(driving, gettingOut.copy(accuracyM = 90f), stillDisconnected)).isEmpty())
        assertTrue(detectParking(listOf(driving, unknown, gettingOut, stillDisconnected)).isEmpty())
        assertTrue(detectParking(listOf(driving, gettingOut.copy(speedMps = 15f), stillDisconnected)).isEmpty())
    }

    @Test
    fun transientDisconnectIsIgnoredButLaterReconnectKeepsParking() {
        val driving = point(1_000, CarState.CONNECTED, 3f)
        val stopped = point(6_000, CarState.DISCONNECTED, 0f)
        val afterFiveSeconds = point(11_000, CarState.DISCONNECTED, 0f)
        val reconnect = point(36_000, CarState.CONNECTED, 0f)
        val stillDisconnected = reconnect.copy(car = CarState.DISCONNECTED)

        assertTrue(detectParking(listOf(driving, stopped)).isEmpty())
        assertTrue(detectParking(listOf(driving, stopped, afterFiveSeconds)).isEmpty())
        assertTrue(detectParking(listOf(driving, stopped, reconnect)).isEmpty())
        assertEquals(
            listOf(ParkingCandidate(stopped.at, stopped.coordinate)),
            detectParking(listOf(driving, stopped, stillDisconnected, reconnect.copy(at = 36_001))),
        )
    }

    private fun point(at: Long, car: CarState, speed: Float?) =
        TrackPoint(at, Coordinate(35.6, 139.7 + at / 1_000_000.0), 5f, speed, car)
}
