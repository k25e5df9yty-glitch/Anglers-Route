package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteDeletionTest {
    private val finishedTrip = Trip(id = 7, startedAt = 10, endedAt = 20)

    @Test
    fun keepsTheJournalTripWhenItHasCatches() {
        assertEquals(RouteDeletion.KEEP_TRIP, finishedTrip.routeDeletion(hasCatches = true))
    }

    @Test
    fun removesTheJournalTripWhenItHasNoCatches() {
        assertEquals(RouteDeletion.REMOVE_TRIP, finishedTrip.routeDeletion(hasCatches = false))
    }

    @Test
    fun refusesDeletionWhileRecording() {
        assertNull(finishedTrip.copy(endedAt = null).routeDeletion(hasCatches = false))
    }

    @Test
    fun refusesToDeleteAnAlreadyDeletedRoute() {
        val tripWithoutRoute = finishedTrip.copy(routeDeleted = true)
        assertNull(tripWithoutRoute.routeDeletion(hasCatches = true))
        assertNull(tripWithoutRoute.routeDeletion(hasCatches = false))
    }
}
