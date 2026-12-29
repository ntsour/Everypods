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

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Finds where a signal is strongest while the user turns on the spot.
 *
 * A phone's antenna doesn't tell direction, but the user's body weakens a signal that comes
 * from behind, so the strongest reading tends to be the one taken facing the AirPods.
 */
class TurnScan {
    private val readings = mutableListOf<Pair<Float, Int>>()

    /** Share of what a result needs: readings all the way round, and enough of them. */
    val progress: Float get() {
        val heard = BooleanArray(SECTORS)
        readings.forEach { heard[floor(it.first / SECTOR_DEG).toInt().coerceIn(0, SECTORS - 1)] = true }
        val covered = heard.indices.count { heard[it] || heard[(it + 1) % SECTORS] || heard[(it + SECTORS - 1) % SECTORS] }
        return minOf(covered / SECTORS.toFloat(), readings.size / MIN_READINGS.toFloat())
    }

    fun add(headingDeg: Float, rssi: Int) {
        readings += normalize(headingDeg) to rssi
    }

    fun clear() = readings.clear()

    /**
     * Heading of the strongest direction, or null when none stands out. Fits one smooth rise
     * and fall over the whole turn, which works with the few readings some phones get.
     */
    fun result(): Float? {
        if (progress < 1f) return null
        // Least squares for rssi = a + b·cos(heading) + c·sin(heading).
        val m = Array(3) { DoubleArray(4) }
        val points = readings.map { (deg, rssi) ->
            val rad = Math.toRadians(deg.toDouble())
            doubleArrayOf(1.0, cos(rad), sin(rad)) to rssi.toDouble()
        }
        for ((v, y) in points) for (i in 0..2) {
            for (k in 0..2) m[i][k] += v[i] * v[k]
            m[i][3] += v[i] * y
        }
        for (i in 0..2) {
            val pivot = m[i][i]
            if (abs(pivot) < 1e-6) return null
            for (k in 0..3) m[i][k] /= pivot
            for (row in 0..2) if (row != i) {
                val f = m[row][i]
                for (k in 0..3) m[row][k] -= f * m[i][k]
            }
        }
        val (a, b, c) = m.map { it[3] }
        val amplitude = hypot(b, c)
        val scatter = points.sumOf { (v, y) -> (y - a - b * v[1] - c * v[2]).pow(2) } / (points.size - 3)
        val error = sqrt(2 * maxOf(scatter, 1.0) / points.size)
        if (2 * amplitude < MIN_CONTRAST_DB || amplitude < MIN_CONFIDENCE * error) return null
        return normalize(Math.toDegrees(atan2(c, b)).toFloat())
    }

    companion object {
        const val SECTORS = 12
        private const val SECTOR_DEG = 360f / SECTORS
        private const val MIN_READINGS = 12
        private const val MIN_CONTRAST_DB = 4.0
        private const val MIN_CONFIDENCE = 3.0

        fun normalize(deg: Float): Float = ((deg % 360f) + 360f) % 360f

        /** Degrees clockwise (-180..180) from [headingDeg] to [targetDeg]. */
        fun relative(targetDeg: Float, headingDeg: Float): Float {
            val d = normalize(targetDeg - headingDeg)
            return if (d > 180f) d - 360f else d
        }
    }
}

/** Which way the phone points, relative to where it started. Uses no compass, so metal doesn't disturb it. */
class HeadingSensor(context: Context, private val onChange: () -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    /** Recent headings by time: a batched report must be matched with where the phone pointed then. */
    private val history = ArrayDeque<Pair<Long, Float>>()
    private val matrix = FloatArray(9)
    private val angles = FloatArray(3)
    private var lastNotified = Float.NaN

    val isAvailable: Boolean get() = sensor != null
    val current: Float? get() = history.lastOrNull()?.second

    fun start() {
        history.clear()
        manager?.registerListener(this, sensor ?: return, SensorManager.SENSOR_DELAY_UI, Handler(Looper.getMainLooper()))
    }

    fun stop() {
        manager?.unregisterListener(this)
        history.clear()
    }

    /** The heading at [elapsedMs] (elapsed realtime), or null if it wasn't being measured. */
    fun at(elapsedMs: Long): Float? =
        history.lastOrNull { it.first <= elapsedMs }?.takeIf { elapsedMs - it.first <= MAX_GAP_MS }?.second

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        SensorManager.getOrientation(matrix, angles)
        val heading = TurnScan.normalize(Math.toDegrees(angles[0].toDouble()).toFloat())
        val now = event.timestamp / 1_000_000L
        history.addLast(now to heading)
        while (now - history.first().first > HISTORY_MS) history.removeFirst()
        if (lastNotified.isNaN() || kotlin.math.abs(TurnScan.relative(heading, lastNotified)) >= NOTIFY_DEG) {
            lastNotified = heading
            onChange()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        const val HISTORY_MS = 15_000L
        const val MAX_GAP_MS = 500L
        const val NOTIFY_DEG = 3f
    }
}
