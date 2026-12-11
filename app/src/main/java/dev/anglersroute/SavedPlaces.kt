package dev.anglersroute

internal data class SavedPlace(val id: Long, val name: String, val location: PlaceSearchResult, val isHome: Boolean)

internal data class PlaceSearchResult(val name: String, val coordinate: Coordinate) {
    init {
        require(name.isNotBlank() && coordinate.latitude in 20.0..46.0 && coordinate.longitude in 122.0..155.0)
    }
}

internal sealed interface RecordingConditionsTarget {
    val coordinate: Coordinate

    data class Saved(val place: SavedPlace) : RecordingConditionsTarget {
        override val coordinate get() = place.location.coordinate
    }

    data class Measured(val trip: Trip, override val coordinate: Coordinate) : RecordingConditionsTarget
}

internal fun recordingConditionsTarget(
    active: Trip?, point: TrackPoint?, places: List<SavedPlace>, selectedPlaceId: Long?
): RecordingConditionsTarget? {
    if (active != null) return point?.takeIf { it.at >= active.startedAt }?.let {
        RecordingConditionsTarget.Measured(active, it.coordinate)
    }
    return (places.firstOrNull { it.id == selectedPlaceId } ?: places.firstOrNull(SavedPlace::isHome))
        ?.let(RecordingConditionsTarget::Saved)
}
