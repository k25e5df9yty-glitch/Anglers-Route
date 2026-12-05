package dev.anglersroute

private const val MIN_FOOT_SPEED_MPS = 0.5f
private const val MAX_FOOT_SPEED_MPS = 3.0f
private const val MAX_PARKING_ACCURACY_M = 50f
private const val RECONNECT_WINDOW_MS = 30_000L

fun classifyMotion(point: TrackPoint): Motion = when {
    point.car == CarState.CONNECTED -> Motion.CAR
    point.car == CarState.DISCONNECTED &&
        point.speedMps?.let { it in MIN_FOOT_SPEED_MPS..MAX_FOOT_SPEED_MPS } == true -> Motion.FOOT
    else -> Motion.UNKNOWN
}

fun hasRouteGap(previousAt: Long, currentAt: Long): Boolean =
    currentAt - previousAt > ROUTE_GAP_MS

fun detectParking(points: List<TrackPoint>): List<ParkingCandidate> =
    (1 until points.size).mapNotNull { index ->
        val previous = points[index - 1]
        val current = points[index]
        val isContinuous = current.at > previous.at &&
            !current.breakBefore && !hasRouteGap(previous.at, current.at)
        if (isContinuous &&
            previous.car == CarState.CONNECTED && current.car == CarState.DISCONNECTED &&
            current.speedMps?.let { it in 0f..MAX_FOOT_SPEED_MPS } == true &&
            current.accuracyM in 0f..MAX_PARKING_ACCURACY_M &&
            disconnectStayedObserved(points, index)
        ) {
            ParkingCandidate(current.at, current.coordinate)
        } else {
            null
        }
    }

private fun disconnectStayedObserved(points: List<TrackPoint>, disconnectIndex: Int): Boolean {
    val disconnectAt = points[disconnectIndex].at
    for (index in disconnectIndex + 1 until points.size) {
        val point = points[index]
        if (point.breakBefore || hasRouteGap(points[index - 1].at, point.at) ||
            point.car != CarState.DISCONNECTED
        ) return false
        if (point.at - disconnectAt >= RECONNECT_WINDOW_MS) return true
    }
    return false
}
