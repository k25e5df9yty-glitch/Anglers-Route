package dev.anglersroute

internal const val LIVE_TIDE_DAY_MS = 86_400_000L

internal fun liveTideDayFraction(at: Long, japanDayStart: Long): Float =
    ((at - japanDayStart).toDouble() / LIVE_TIDE_DAY_MS).coerceIn(0.0, 1.0).toFloat()
