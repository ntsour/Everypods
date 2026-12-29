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
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.automated.ventures.everypods.services.ServiceManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.sin

/**
 * Plays a repeating chirp on the AirPods so they can be found by ear.
 *
 * It must never sound in someone's ear: it refuses, and stops, when a bud is worn. It starts
 * quietly, and leaves the system volume alone so it can't stay loud for the next time they are worn.
 */
class AirPodsChirp(context: Context) {
    enum class State { IDLE, PLAYING, WORN, IN_CASE, NOT_CONNECTED }

    private val audio = context.getSystemService(AudioManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private var track: AudioTrack? = null
    private var elapsedMs = 0L
    private val _state = MutableStateFlow(State.IDLE)
    val state: StateFlow<State> = _state.asStateFlow()

    private val tick = object : Runnable {
        override fun run() {
            val problem = obstacle()
            if (problem != null) return stop(problem)
            elapsedMs += TICK_MS
            if (elapsedMs >= DURATION_MS) return stop()
            track?.setVolume(rampVolume(elapsedMs))
            handler.postDelayed(this, TICK_MS)
        }
    }

    fun play() {
        stop()
        obstacle()?.let { _state.value = it; return }
        val output = output() ?: return
        val samples = buildChirp()
        runCatching {
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            track = t
            t.setPreferredDevice(output)
            t.write(samples, 0, samples.size)
            t.setLoopPoints(0, samples.size, -1)
            elapsedMs = 0L
            t.setVolume(rampVolume(0L))
            t.play()
            _state.value = State.PLAYING
            handler.postDelayed(tick, TICK_MS)
        }.onFailure {
            Log.w(TAG, "Could not play the finder sound", it)
            stop(State.NOT_CONNECTED)
        }
    }

    fun stop(next: State = State.IDLE) {
        handler.removeCallbacks(tick)
        track?.let { t -> runCatching { t.stop() }; t.release() }
        track = null
        _state.value = next
    }

    private fun output(): AudioDeviceInfo? {
        val mac = ServiceManager.getService()?.macAddress.orEmpty()
        return audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && mac.isNotBlank() && it.address.equals(mac, ignoreCase = true)
        }
    }

    private fun obstacle(): State? {
        val wear = ServiceManager.getService()?.earDetectionNotification?.status ?: return State.NOT_CONNECTED
        return obstacleFor(wear, output() != null)
    }

    companion object {
        private const val TAG = "AirPodsChirp"
        private const val SAMPLE_RATE = 44_100
        private const val TICK_MS = 250L
        private const val DURATION_MS = 30_000L
        private const val RAMP_MS = 6_000L

        /** [wear] per bud as the AirPods report it: 0 in an ear, 1 out, 2 in the case. */
        fun obstacleFor(wear: List<Byte>, connected: Boolean): State? = when {
            !connected -> State.NOT_CONNECTED
            wear.any { it == 0.toByte() } -> State.WORN
            wear.isNotEmpty() && wear.all { it == 2.toByte() } -> State.IN_CASE
            else -> null
        }

        /** From quiet to full: time to take a bud out if the wear report was wrong. */
        fun rampVolume(elapsedMs: Long): Float = (0.05f + 0.95f * elapsedMs / RAMP_MS).coerceAtMost(1f)

        /** Two rising sweeps and a pause; 2 to 4 kHz is where small speakers and ears do best. */
        private fun buildChirp(): ShortArray {
            val out = ShortArray(SAMPLE_RATE)
            val sweep = SAMPLE_RATE / 5
            for (start in listOf(0, SAMPLE_RATE * 3 / 10)) {
                var phase = 0.0
                for (i in 0 until sweep) {
                    val x = i.toDouble() / sweep
                    phase += 2 * PI * (2_000 + 2_000 * x) / SAMPLE_RATE
                    out[start + i] = (sin(phase) * sin(PI * x) * Short.MAX_VALUE * 0.9).toInt().toShort()
                }
            }
            return out
        }
    }
}
