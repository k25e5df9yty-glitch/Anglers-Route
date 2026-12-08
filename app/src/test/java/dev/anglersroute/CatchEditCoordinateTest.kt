package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatchEditCoordinateTest {
    private val saved = Coordinate(35.0, 139.0)
    private val candidate = Coordinate(35.1, 139.1)
    private val catch = Catch(tripId = 5, photo = "fixture", at = 30, coordinate = saved)

    @Test
    fun metadataOnlyEditKeepsSavedPositionEvenIfNewTrackCandidateExists() {
        assertEquals(saved, catchEditCoordinate(catch, 5, 30, false, candidate))
        val unassigned = catch.copy(tripId = null)
        assertEquals(saved, catchEditCoordinate(unassigned, null, 30, false, null))
        assertNull(catchEditCoordinate(catch.copy(coordinate = null), 5, 30, false, candidate))
    }

    @Test
    fun replacingPhotoOrChangingTimeOrTripUsesNewResolution() {
        assertEquals(candidate, catchEditCoordinate(catch, 5, 30, true, candidate))
        assertNull(catchEditCoordinate(catch, 5, 31, false, null))
        assertNull(catchEditCoordinate(catch, null, 30, false, null))
    }
}
