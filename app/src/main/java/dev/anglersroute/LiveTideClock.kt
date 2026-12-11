package dev.anglersroute

import kotlin.math.ceil
import kotlin.math.floor

internal const val LIVE_TIDE_DAY_MS = 86_400_000L
internal val liveTideGridFractions = listOf(0f, 0.25f, 0.5f, 0.75f, 1f)

internal class LiveTideHeightAxis(minimumCm: Double, maximumCm: Double) {
    private val bottomCm = floor(minimumCm).toInt() - if (minimumCm == maximumCm) 2 else 0
    private val stepCm = ceil((maximumCm - bottomCm) / 4).toInt().coerceAtLeast(1)
    private val spanCm = stepCm * 4
    val ticksCm = List(5) { bottomCm + it * stepCm }

    fun fractionFromTop(heightCm: Double): Float = (1.0 - (heightCm - bottomCm) / spanCm).toFloat()
}

internal fun millisUntilNextMinute(at: Long): Long = 60_000L - at.mod(60_000L)

internal fun liveTideDayFraction(at: Long, japanDayStart: Long): Float =
    ((at - japanDayStart).toDouble() / LIVE_TIDE_DAY_MS).coerceIn(0.0, 1.0).toFloat()

internal const val RECORDING_TIDE_SIDE_DAYS = 7

internal fun recordingTideDays(todayStart: Long): List<Long> =
    (-RECORDING_TIDE_SIDE_DAYS..RECORDING_TIDE_SIDE_DAYS).map { todayStart + it * LIVE_TIDE_DAY_MS }
