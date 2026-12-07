package dev.anglersroute

internal enum class RecordMenuState { CLOSED, OPEN, CONFIRMING_DELETE }
internal enum class RecordMenuEvent { TOGGLE, EDIT, REQUEST_DELETE, CONFIRM_DELETE, DISMISS }
internal enum class RecordMenuAction { EDIT, DELETE }

internal data class RecordMenuTransition(val state: RecordMenuState, val action: RecordMenuAction? = null)

internal fun tripMenuAllowsDeletion(trip: Trip): Boolean = trip.endedAt != null

internal fun RecordMenuState.handle(event: RecordMenuEvent, canDelete: Boolean): RecordMenuTransition =
    when {
        event == RecordMenuEvent.DISMISS -> RecordMenuTransition(RecordMenuState.CLOSED)
        this == RecordMenuState.CLOSED && event == RecordMenuEvent.TOGGLE ->
            RecordMenuTransition(RecordMenuState.OPEN)
        this == RecordMenuState.OPEN && event == RecordMenuEvent.TOGGLE ->
            RecordMenuTransition(RecordMenuState.CLOSED)
        this == RecordMenuState.OPEN && event == RecordMenuEvent.EDIT ->
            RecordMenuTransition(RecordMenuState.CLOSED, RecordMenuAction.EDIT)
        this == RecordMenuState.OPEN && event == RecordMenuEvent.REQUEST_DELETE && canDelete ->
            RecordMenuTransition(RecordMenuState.CONFIRMING_DELETE)
        this == RecordMenuState.CONFIRMING_DELETE && event == RecordMenuEvent.CONFIRM_DELETE && canDelete ->
            RecordMenuTransition(RecordMenuState.CLOSED, RecordMenuAction.DELETE)
        else -> RecordMenuTransition(this)
    }
