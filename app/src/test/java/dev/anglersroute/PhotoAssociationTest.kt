package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoAssociationTest {
    private val origin = Coordinate(35.0, 139.0)

    private fun point(at: Long, coordinate: Coordinate = origin, accuracy: Float = 4f, gap: Boolean = false) =
        TrackPoint(at, coordinate, accuracy, null, CarState.UNKNOWN, gap)

    @Test
    fun recordingInterruptionDoesNotSupplyPhotoLocation() {
        assertNull(photoRoutePosition(11_000, point(10_000), point(12_000, gap = true)))
        assertNull(photoRoutePosition(11_000, point(10_000), point(41_000)))
        assertEquals(origin, photoRoutePosition(10_000, point(10_000), point(12_000, gap = true)))
    }

    @Test
    fun skipsOldOrInaccuratePositionAndChoosesClosestValidPoint() {
        val later = Coordinate(35.1, 139.1)
        assertEquals(later, photoRoutePosition(5_000, point(1_000, accuracy = 70f), point(7_000, later)))
        assertNull(photoRoutePosition(50_000, point(10_000), null))
    }

    @Test
    fun distantPhotoConflictsWithNearbyTrack() {
        assertTrue(plausibleCatchLocation(Coordinate(35.002, 139.001), origin))
        assertFalse(plausibleCatchLocation(Coordinate(35.02, 139.0), origin))
    }
}
