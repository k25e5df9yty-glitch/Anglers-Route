package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SavedPlacesTest {
    private val home = SavedPlace(1, "自宅", PlaceSearchResult("東京都中央区", Coordinate(35.67, 139.77)), true)
    private val harbor = SavedPlace(2, "いつもの港", PlaceSearchResult("千葉県銚子市", Coordinate(35.73, 140.83)), false)
    private val places = listOf(harbor, home)
    private val trip = Trip(8, 1_000, null)
    private val fix = TrackPoint(1_050, Coordinate(35.51, 139.66), 5f, null, CarState.UNKNOWN)

    @Test
    fun idleConditionsDefaultToHomeAndAllowPickingAnotherPlace() {
        assertEquals(RecordingConditionsTarget.Saved(home), recordingConditionsTarget(null, null, places, null))
        assertEquals(RecordingConditionsTarget.Saved(harbor), recordingConditionsTarget(null, null, places, harbor.id))
        assertEquals(RecordingConditionsTarget.Saved(home), recordingConditionsTarget(null, fix, listOf(home), harbor.id))
        assertNull(recordingConditionsTarget(null, null, listOf(harbor), null))
    }

    @Test
    fun activeTripUsesMeasuredLocationAndNeverFallsBackToSavedPlaces() {
        assertNull(recordingConditionsTarget(trip, null, places, harbor.id))
        assertNull(recordingConditionsTarget(trip, fix.copy(at = 999), places, harbor.id))
        assertEquals(RecordingConditionsTarget.Measured(trip, fix.coordinate),
            recordingConditionsTarget(trip, fix, places, harbor.id))
        assertEquals(RecordingConditionsTarget.Saved(home), recordingConditionsTarget(null, fix, places, null))
    }

    @Test
    fun editingASelectedPlaceUsesTheNewCoordinatesWithoutChangingItsIdentity() {
        val updated = harbor.copy(location = PlaceSearchResult("神奈川県横浜市", Coordinate(35.44, 139.64)))
        assertEquals(RecordingConditionsTarget.Saved(updated), recordingConditionsTarget(null, null, listOf(home, updated), harbor.id))
    }
}
