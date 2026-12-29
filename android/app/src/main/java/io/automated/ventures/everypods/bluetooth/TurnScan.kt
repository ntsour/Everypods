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
import kotlin.math.floor

/**
 * Finds where a signal is strongest while the user turns on the spot.
 *
 * A phone's antenna doesn't tell direction, but the user's body weakens a signal that comes
 * from behind, so the strongest reading tends to be the one taken facing the AirPods.
 */
class TurnScan {
    private val sectors = List(SECTORS) { mutableListOf<Int>() }

    /** Share of the full turn heard so far. */
    val progress: Float get() = sectors.count { it.isNotEmpty() } / SECTORS.toFloat()

    fun add(headingDeg: Float, rssi: Int) {
        sectors[floor(normalize(headingDeg) / SECTOR_DEG).toInt().coerceIn(0, SECTORS - 1)] += rssi
    }

    fun clear() = sectors.forEach { it.clear() }

    /** Heading of the strongest direction, or null when none stands out. */
    fun result(): Float? {
        val means = sectors.map { if (it.isEmpty()) return null else it.average() }
        // Neighbours count too: reflections make single sectors unreliable.
        val smooth = means.indices.map { i ->
            (means[(i + SECTORS - 1) % SECTORS] + 2 * means[i] + means[(i + 1) % SECTORS]) / 4
        }
        val best = smooth.indices.maxBy { smooth[it] }
        if (smooth[best] - smooth.min() < MIN_CONTRAST_DB) return null
        return (best + 0.5f) * SECTOR_DEG
    }

    companion object {
        const val SECTORS = 12
        private const val SECTOR_DEG = 360f / SECTORS
        const val MIN_CONTRAST_DB = 4.0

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
