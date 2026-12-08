package dev.anglersroute

data class Coordinate(val latitude: Double, val longitude: Double)

enum class CarState { UNKNOWN, CONNECTED, DISCONNECTED }
enum class Motion { CAR, FOOT, UNKNOWN }
enum class GearKind(val label: String) {
    LURE("ルアー"), ROD("ロッド"), REEL("リール"), LINE("ライン"), LEADER("リーダー")
}

data class TrackPoint(
    val at: Long,
    val coordinate: Coordinate,
    val accuracyM: Float,
    val speedMps: Float?,
    val car: CarState,
    val breakBefore: Boolean = false,
)

data class Trip(
    val id: Long,
    val startedAt: Long,
    val endedAt: Long?,
    val place: String = "",
    val memo: String = "",
    val routeDeleted: Boolean = false,
)

internal enum class RouteDeletion { KEEP_TRIP, REMOVE_TRIP }

internal fun Trip.routeDeletion(hasCatches: Boolean): RouteDeletion? = when {
    endedAt == null || routeDeleted -> null
    hasCatches -> RouteDeletion.KEEP_TRIP
    else -> RouteDeletion.REMOVE_TRIP
}

data class Catch(
    val id: Long = 0,
    val tripId: Long? = null,
    val photo: String,
    val at: Long?,
    val coordinate: Coordinate?,
    val species: String = "",
    val lengthCm: Double? = null,
    val weightG: Double? = null,
    val gear: Map<GearKind, String> = emptyMap(),
    val memo: String = "",
    val waterTemperatureC: Double? = null,
)

data class PointNote(val id: Long = 0, val at: Long, val coordinate: Coordinate, val text: String)

data class ParkingCandidate(
    val at: Long,
    val coordinate: Coordinate,
    val confirmed: Boolean = false,
    val rejected: Boolean = false,
)

enum class DataKind { OBSERVED, FORECAST, MODELLED, MANUAL, CALCULATED, UNAVAILABLE, OUTSIDE_COVERAGE }
data class ConditionValue(val value: String?, val kind: DataKind, val source: String)
data class TidePoint(val at: Long, val heightCm: Double)
data class CatchConditions(
    val weather: ConditionValue? = null,
    val wind: ConditionValue? = null,
    val waterTemperature: ConditionValue? = null,
    val moonAge: ConditionValue? = null,
    val tideName: ConditionValue? = null,
    val tide: List<TidePoint> = emptyList(),
    val tideKind: DataKind = DataKind.UNAVAILABLE,
    val tideSource: String = "",
)

const val ROUTE_GAP_MS = 30_000L

internal fun plausibleCatchLocation(photo: Coordinate, point: Coordinate): Boolean {
    val latitude = Math.toRadians(photo.latitude - point.latitude)
    val longitude = Math.toRadians(photo.longitude - point.longitude)
    val halfLatitude = kotlin.math.sin(latitude / 2)
    val halfLongitude = kotlin.math.sin(longitude / 2)
    val a = halfLatitude * halfLatitude + halfLongitude * halfLongitude *
        kotlin.math.cos(Math.toRadians(photo.latitude)) * kotlin.math.cos(Math.toRadians(point.latitude))
    val distanceM = 12_742_000 * kotlin.math.asin(kotlin.math.sqrt(a.coerceIn(0.0, 1.0)))
    return distanceM <= 1_000
}

internal fun photoRoutePosition(at: Long, previous: TrackPoint?, next: TrackPoint?): Coordinate? {
    if (previous?.at == at) return previous.coordinate.takeIf { previous.accuracyM <= 50 }
    if (previous != null && next != null && (next.breakBefore || hasRouteGap(previous.at,next.at))) return null
    return listOfNotNull(previous, next).asSequence().filter {
        it.accuracyM <= 50 && kotlin.math.abs(it.at-at) <= ROUTE_GAP_MS / 2
    }.minByOrNull { kotlin.math.abs(it.at-at) }?.coordinate
}

internal fun catchEditCoordinate(
    original: Catch?, tripId: Long?, at: Long?, photoChanged: Boolean, resolved: Coordinate?,
): Coordinate? {
    if (original != null && !photoChanged && original.tripId == tripId && original.at == at) {
        return original.coordinate
    }
    return resolved
}
