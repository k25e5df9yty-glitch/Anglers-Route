package dev.anglersroute

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordMenuStateTest {
    @Test
    fun editClosesTheMenuAndEmitsOnlyEdit() {
        val opened = RecordMenuState.CLOSED.handle(RecordMenuEvent.TOGGLE, true)
        assertEquals(RecordMenuState.OPEN, opened.state)
        val edit = opened.state.handle(RecordMenuEvent.EDIT, true)
        assertEquals(RecordMenuTransition(RecordMenuState.CLOSED, RecordMenuAction.EDIT), edit)
    }

    @Test
    fun onlyExplicitConfirmationEmitsDeleteAndOnlyOnce() {
        assertNull(RecordMenuState.OPEN.handle(RecordMenuEvent.CONFIRM_DELETE, true).action)
        val request = RecordMenuState.OPEN.handle(RecordMenuEvent.REQUEST_DELETE, true)
        assertEquals(RecordMenuState.CONFIRMING_DELETE, request.state)
        assertNull(request.action)
        val confirmation = request.state.handle(RecordMenuEvent.CONFIRM_DELETE, true)
        assertEquals(RecordMenuTransition(RecordMenuState.CLOSED, RecordMenuAction.DELETE), confirmation)
        assertNull(confirmation.state.handle(RecordMenuEvent.CONFIRM_DELETE, true).action)
    }

    @Test
    fun dismissClosesMenuOrConfirmationWithoutDeleting() {
        for (state in listOf(RecordMenuState.OPEN, RecordMenuState.CONFIRMING_DELETE)) {
            val dismissal = state.handle(RecordMenuEvent.DISMISS, true)
            assertEquals(RecordMenuState.CLOSED, dismissal.state)
            assertNull(dismissal.action)
        }
    }

    @Test
    fun activeTripCannotRequestOrConfirmDeletion() {
        val active = Trip(id = 7, startedAt = 10, endedAt = null)
        val canDelete = tripMenuAllowsDeletion(active)
        assertFalse(canDelete)
        assertTrue(tripMenuAllowsDeletion(active.copy(endedAt = 20)))
        assertEquals(RecordMenuTransition(RecordMenuState.OPEN),
            RecordMenuState.OPEN.handle(RecordMenuEvent.REQUEST_DELETE, canDelete))
        assertNull(RecordMenuState.CONFIRMING_DELETE.handle(RecordMenuEvent.CONFIRM_DELETE, canDelete).action)
    }
}
