/*
    EveryPods - AirPods liberated from Apple's ecosystem
    Copyright (C) 2025 EveryPods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.automated.ventures.everypods.bluetooth

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Relative room-level proximity band. Not meters / not a floor map. */
enum class RoomBand {
    RIGHT_HERE,
    SAME_ROOM,
    NEXT_ROOM,
    FARTHER,
    SEARCHING,
}

/** Short-horizon warmer/colder trend from smoothed RSSI. */
enum class SignalTrend {
    CLOSER,
    FARTHER,
    STABLE,
}

data class SignalSnapshot(
    val smoothedRssi: Float,
    val band: RoomBand,
    val trend: SignalTrend,
    val score: Int,
    val pathLossDb: Float?,
)

/**
 * Tunable room-band + RSSI pipeline constants (single place).
 *
 * Bands are relative while walking — never claim absolute meters.
 */
object ProximityBands {
    /**
     * Smoothing works in time, not in number of reports: AirPods are heard several times a
     * second on one phone and once a second on another, and the reading should lag equally.
     */
    const val MEDIAN_WINDOW_MS = 1_200L
    const val MEDIAN_MIN_SAMPLES = 3
    const val MEDIAN_MAX_AGE_MS = 6_000L
    const val EMA_TAU_MS = 500f

    /**
     * Trend: a line fitted through the last seconds of raw reports. It must have moved this
     * much, and by clearly more than the reports scatter around it. Standing still in noise
     * of 2 to 6 dB, a simulation shows a direction 2 to 7% of the time.
     *
     * A Pixel 10 heard AirPods in an open case only about once every 2 to 3 seconds. Then the
     * last reports are used even if older, so a direction appears later instead of never.
     */
    const val TREND_WINDOW_MS = 5_000L
    const val TREND_MAX_AGE_MS = 15_000L
    const val TREND_MIN_SPAN_MS = 2_000L
    const val TREND_MIN_SAMPLES = 6
    const val TREND_MIN_DB = 3f
    const val TREND_MIN_CONFIDENCE = 2.5f
    /** A shorter fit with a higher bar, so turning back shows soon. */
    const val TURN_BACK_WINDOW_MS = 2_500L
    const val TURN_BACK_MIN_SPAN_MS = 1_500L
    const val TURN_BACK_MIN_SAMPLES = 5
    /** With fewer reports than that, these are enough to doubt the direction, not to set one. */
    const val TURN_BACK_DOUBT_SAMPLES = 4
    const val TURN_BACK_MIN_DB = 4f
    const val TURN_BACK_MIN_CONFIDENCE = 3.5f
    /** Once shown, a direction needs less evidence to stay, so it doesn't flicker. */
    const val TREND_KEEP_FACTOR = 0.6f

    const val LOST_AFTER_INTERVALS = 5
    const val LOST_AFTER_MIN_MS = 4_000L
    const val LOST_AFTER_MAX_MS = 10_000L

    const val HYSTERESIS_DB = 3f

    /** Default RIGHT_HERE enter threshold (dBm). Personal floor may raise this. */
    // Closest observed ~-42; enter Right here a bit below peak.
    const val RIGHT_HERE_ENTER = -48f
    const val RIGHT_HERE_EXIT_DELTA = 3f // leave when drop below enter - 3 → -51

    // Leave Same room ~-56; apartment far end ~-75 then Farther.
    const val SAME_ROOM_LOW = -56f
    const val NEXT_ROOM_LOW = -75f

    /** Coarse path-loss helpers (txPower - smoothedRssi). Secondary to RSSI. */
    const val PATH_LOSS_NEAR = 45f
    const val PATH_LOSS_FAR = 70f

    /**
     * Android reports 127 (ScanResult.TX_POWER_NOT_PRESENT) when an advert doesn't say its
     * power. Taken as a power, it made every signal near a zone edge look one zone farther.
     */
    fun validTxPower(txPower: Int?): Int? = txPower?.takeIf { it in -126..126 }

    /** Correction from a reading taken beside the phone, in the range phones really differ. */
    fun offsetFrom(besideRssi: Float): Float = (besideRssi - SCORE_RSSI_NEAR).coerceIn(-20f, 15f)

    fun rightHereExit(enter: Float = RIGHT_HERE_ENTER): Float = enter - RIGHT_HERE_EXIT_DELTA

    /**
     * Map RSSI onto the radar / signal bar.
     *
     * Old range (-100…-45) wasted most of the dial on outdoor distances — an
     * apartment corner-to-corner walk only moved ~half the radar. Use a tighter
     * home-scale window and a mild curve so small walks read more clearly.
     */
    // Nikos apartment: closest ~-42, far end of flat ~-75.
    const val SCORE_RSSI_NEAR = -42f
    const val SCORE_RSSI_FAR = -75f

    fun scoreFromRssi(rssi: Float): Int {
        val near = SCORE_RSSI_NEAR
        val far = SCORE_RSSI_FAR
        val span = near - far // 33 dB
        val clamped = rssi.coerceIn(far, near)
        val linear = ((clamped - far) / span).coerceIn(0f, 1f)
        // Stronger non-linearity (pow ~0.5): -57→-63 drops the dial more than linear.
        val shaped = linear.toDouble().pow(0.50).toFloat()
        return (shaped * 100f).roundToInt().coerceIn(0, 100)
    }

    fun pulseIntervalMs(band: RoomBand): Long = when (band) {
        RoomBand.RIGHT_HERE -> 300L
        RoomBand.SAME_ROOM -> 550L
        RoomBand.NEXT_ROOM -> 900L
        RoomBand.FARTHER -> 1_400L
        RoomBand.SEARCHING -> Long.MAX_VALUE
    }
}

/**
 * Per-device tracker: median over a time window → EMA, hysteresis bands, fitted trend.
 */
class DeviceSignalTracker(
    /** How much stronger this phone reads than the reference one; see [ProximityBands.offsetFrom]. */
    var offsetDb: Float = 0f,
) {
    private data class Sample(val atMs: Long, val rssi: Int)

    private val samples = ArrayDeque<Sample>()
    private var smoothed: Float? = null
    private var lastAtMs = 0L
    private var band: RoomBand = RoomBand.SEARCHING
    private var trend: SignalTrend = SignalTrend.STABLE

    fun push(rawRssi: Int, txPower: Int?, nowMs: Long): SignalSnapshot {
        samples.addLast(Sample(nowMs, rawRssi))
        while (nowMs - samples.first().atMs > ProximityBands.TREND_MAX_AGE_MS) samples.removeFirst()

        val recent = samples.filter { nowMs - it.atMs <= ProximityBands.MEDIAN_WINDOW_MS }
            .takeIf { it.size >= ProximityBands.MEDIAN_MIN_SAMPLES }
            ?: samples.takeLast(ProximityBands.MEDIAN_MIN_SAMPLES)
                .filter { nowMs - it.atMs <= ProximityBands.MEDIAN_MAX_AGE_MS }
        val median = medianOf(recent.map { it.rssi }) ?: rawRssi.toFloat()
        val previous = smoothed
        val nextSmoothed = if (previous == null) {
            median
        } else {
            val elapsed = (nowMs - lastAtMs).coerceAtLeast(0L)
            previous + (1f - exp(-elapsed / ProximityBands.EMA_TAU_MS)) * (median - previous)
        }
        smoothed = nextSmoothed
        lastAtMs = nowMs

        val reference = nextSmoothed - offsetDb
        val pathLoss = ProximityBands.validTxPower(txPower)?.let { it.toFloat() - reference }
        band = updateBand(band, reference, pathLoss)
        trend = classifyTrend()
        return SignalSnapshot(
            smoothedRssi = nextSmoothed,
            band = band,
            trend = trend,
            score = ProximityBands.scoreFromRssi(reference),
            pathLossDb = pathLoss,
        )
    }

    /** Silence that means the signal is gone, given how often this one is heard. */
    fun lostAfterMs(): Long {
        val n = samples.size
        if (n < 3) return ProximityBands.LOST_AFTER_MAX_MS
        val interval = (samples.last().atMs - samples.first().atMs) / (n - 1)
        return (interval * ProximityBands.LOST_AFTER_INTERVALS)
            .coerceIn(ProximityBands.LOST_AFTER_MIN_MS, ProximityBands.LOST_AFTER_MAX_MS)
    }

    /** A line fitted through reports: how far it moved, and how clearly, signed. */
    private class Fit(val movedDb: Double, val confidence: Double)

    private fun fit(window: List<Sample>, minSamples: Int, minSpanMs: Long): Fit? {
        val n = window.size
        if (n < minSamples) return null
        val t0 = window.first().atMs
        val spanMs = window.last().atMs - t0
        if (spanMs < minSpanMs) return null
        val meanT = window.sumOf { (it.atMs - t0).toDouble() } / n
        val meanR = window.sumOf { it.rssi.toDouble() } / n
        val sxx = window.sumOf { (it.atMs - t0 - meanT).pow(2) }
        val slope = window.sumOf { (it.atMs - t0 - meanT) * (it.rssi - meanR) } / sxx
        val scatter = window.sumOf { (it.rssi - meanR - slope * (it.atMs - t0 - meanT)).pow(2) } / (n - 2)
        return Fit(slope * spanMs, slope / sqrt(max(scatter, 1.0) / sxx))
    }

    private fun Fit.direction(minDb: Float, minConfidence: Float): SignalTrend {
        val towards = if (movedDb > 0) SignalTrend.CLOSER else SignalTrend.FARTHER
        val factor = if (towards == trend) ProximityBands.TREND_KEEP_FACTOR else 1f
        return if (abs(movedDb) >= minDb * factor && abs(confidence) >= minConfidence * factor) towards
        else SignalTrend.STABLE
    }

    private fun classifyTrend(): SignalTrend {
        val now = samples.last().atMs
        val recent = fit(samples.filter { now - it.atMs <= ProximityBands.TURN_BACK_WINDOW_MS },
            ProximityBands.TURN_BACK_MIN_SAMPLES, ProximityBands.TURN_BACK_MIN_SPAN_MS)
        recent?.direction(ProximityBands.TURN_BACK_MIN_DB, ProximityBands.TURN_BACK_MIN_CONFIDENCE)
            ?.takeIf { it != SignalTrend.STABLE }?.let { return it }
        val wholeWindow = samples.filter { now - it.atMs <= ProximityBands.TREND_WINDOW_MS }
            .takeIf { it.size >= ProximityBands.TREND_MIN_SAMPLES }
            ?: samples.takeLast(ProximityBands.TREND_MIN_SAMPLES)
        val whole = fit(wholeWindow, ProximityBands.TREND_MIN_SAMPLES, ProximityBands.TREND_MIN_SPAN_MS)
            ?: return SignalTrend.STABLE
        // The last seconds already point the other way: the user turned back.
        val doubt = recent ?: fit(samples.takeLast(ProximityBands.TURN_BACK_DOUBT_SAMPLES),
            ProximityBands.TURN_BACK_DOUBT_SAMPLES, ProximityBands.TURN_BACK_MIN_SPAN_MS)
        if (doubt != null && doubt.movedDb * whole.movedDb < 0) return SignalTrend.STABLE
        return whole.direction(ProximityBands.TREND_MIN_DB, ProximityBands.TREND_MIN_CONFIDENCE)
    }

    companion object {
        fun medianOf(values: Collection<Int>): Float? {
            if (values.isEmpty()) return null
            val sorted = values.sorted()
            val mid = sorted.size / 2
            return if (sorted.size % 2 == 0) {
                (sorted[mid - 1] + sorted[mid]) / 2f
            } else {
                sorted[mid].toFloat()
            }
        }

        fun classifyRaw(rssi: Float, rightHereEnter: Float = ProximityBands.RIGHT_HERE_ENTER): RoomBand {
            return when {
                rssi >= rightHereEnter -> RoomBand.RIGHT_HERE
                rssi >= ProximityBands.SAME_ROOM_LOW -> RoomBand.SAME_ROOM
                rssi >= ProximityBands.NEXT_ROOM_LOW -> RoomBand.NEXT_ROOM
                else -> RoomBand.FARTHER
            }
        }

        fun updateBand(
            current: RoomBand,
            rssi: Float,
            pathLossDb: Float?,
            rightHereEnter: Float = ProximityBands.RIGHT_HERE_ENTER,
        ): RoomBand {
            val hyst = ProximityBands.HYSTERESIS_DB
            val rightHereExit = ProximityBands.rightHereExit(rightHereEnter)
            val sameRoomExitLow = ProximityBands.SAME_ROOM_LOW - hyst // -62
            val sameRoomEnterFromNext = ProximityBands.SAME_ROOM_LOW + hyst // -56
            val nextExitLow = ProximityBands.NEXT_ROOM_LOW - hyst // -78
            val nextEnterFromFar = ProximityBands.NEXT_ROOM_LOW + hyst // -72

            var next = when (current) {
                RoomBand.SEARCHING -> classifyRaw(rssi, rightHereEnter)
                RoomBand.RIGHT_HERE -> {
                    if (rssi < rightHereExit) {
                        classifyRaw(rssi, rightHereEnter)
                    } else {
                        RoomBand.RIGHT_HERE
                    }
                }
                RoomBand.SAME_ROOM -> when {
                    rssi >= rightHereEnter -> RoomBand.RIGHT_HERE
                    rssi < sameRoomExitLow -> classifyRaw(rssi, rightHereEnter)
                    else -> RoomBand.SAME_ROOM
                }
                RoomBand.NEXT_ROOM -> when {
                    rssi >= sameRoomEnterFromNext -> RoomBand.SAME_ROOM
                    rssi < nextExitLow -> RoomBand.FARTHER
                    else -> RoomBand.NEXT_ROOM
                }
                RoomBand.FARTHER -> {
                    if (rssi >= nextEnterFromFar) RoomBand.NEXT_ROOM else RoomBand.FARTHER
                }
            }

            // Secondary path-loss nudge only near edges.
            if (pathLossDb != null) {
                next = nudgeWithPathLoss(next, rssi, pathLossDb, rightHereEnter, hyst)
            }
            return next
        }

        private fun nudgeWithPathLoss(
            band: RoomBand,
            rssi: Float,
            pathLossDb: Float,
            rightHereEnter: Float,
            hyst: Float,
        ): RoomBand {
            val nearEdge = nearAnyEdge(rssi, rightHereEnter, hyst)
            if (!nearEdge) return band
            return when {
                pathLossDb <= ProximityBands.PATH_LOSS_NEAR -> when (band) {
                    RoomBand.SAME_ROOM -> RoomBand.RIGHT_HERE
                    RoomBand.NEXT_ROOM -> RoomBand.SAME_ROOM
                    RoomBand.FARTHER -> RoomBand.NEXT_ROOM
                    else -> band
                }
                pathLossDb >= ProximityBands.PATH_LOSS_FAR -> when (band) {
                    RoomBand.RIGHT_HERE -> RoomBand.SAME_ROOM
                    RoomBand.SAME_ROOM -> RoomBand.NEXT_ROOM
                    RoomBand.NEXT_ROOM -> RoomBand.FARTHER
                    else -> band
                }
                else -> band
            }
        }

        private fun nearAnyEdge(rssi: Float, rightHereEnter: Float, hyst: Float): Boolean {
            val edges = listOf(
                rightHereEnter,
                ProximityBands.SAME_ROOM_LOW,
                ProximityBands.NEXT_ROOM_LOW,
            )
            return edges.any { abs(rssi - it) <= hyst }
        }
    }
}
