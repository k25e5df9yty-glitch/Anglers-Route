package dev.anglersroute

internal const val LIVE_TIDE_DAY_MS = 86_400_000L
internal val liveTideGridFractions = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

internal fun millisUntilNextMinute(at: Long): Long = 60_000L - at.mod(60_000L)

internal fun liveTideDayFraction(at: Long, japanDayStart: Long): Float =
    ((at - japanDayStart).toDouble() / LIVE_TIDE_DAY_MS).coerceIn(0.0, 1.0).toFloat()
