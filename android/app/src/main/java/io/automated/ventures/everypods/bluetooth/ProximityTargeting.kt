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

import io.automated.ventures.everypods.utils.BluetoothCryptography
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Recognizes our AirPods with the key they gave this phone when they connected.
 *
 * AirPods advertise from a random address that changes every few minutes, so the address
 * can't be saved as an identifier. That address is derived from the key, so the key
 * recognizes every address our AirPods use and no one else's.
 */
class AirPodsIdentity private constructor(private val key: ByteArray) {

    fun matches(address: String): Boolean =
        runCatching { BluetoothCryptography.verifyRPA(address, key) }.getOrDefault(false)

    companion object {
        private const val KEY_SIZE = 16

        /** Null when there is no usable key: these AirPods never gave this phone one. */
        @OptIn(ExperimentalEncodingApi::class)
        fun fromStoredKey(base64: String?): AirPodsIdentity? = base64
            ?.let { runCatching { Base64.decode(it) }.getOrNull() }
            ?.takeIf { it.size == KEY_SIZE }
            ?.let(::AirPodsIdentity)
    }
}

/** Picks the signal the finder follows on its own, when the user hasn't chosen one. */
object ProximityTargeting {
    /** Longer than the gap between batched scan results (~5.5 s on HyperOS). */
    const val FRESH_MS = 7_000L

    /** Two of our signals this close in strength come from the same place. */
    private const val TOGETHER_DB = 10f

    /**
     * One pair can send two signals. While they are together, each one's readings count for
     * both; with one bud lost elsewhere, their strengths differ and they stay apart.
     */
    fun areTogether(aDbm: Float, bDbm: Float): Boolean = kotlin.math.abs(aDbm - bDbm) <= TOGETHER_DB

    data class Candidate(val id: String, val score: Int, val lastSeen: Long)

    /**
     * [own] holds only signals known to be ours. There can be two: the AirPods just changed
     * address, or both buds advertise. Stay on the [current] one while it is still heard, so
     * the trend compares a signal with itself; then move to the strongest one still heard.
     */
    fun chooseOwn(own: List<Candidate>, current: String?, now: Long): String? {
        val fresh = own.filter { now - it.lastSeen <= FRESH_MS }
        fresh.firstOrNull { it.id == current }?.let { return it.id }
        return fresh.maxByOrNull { it.score }?.id ?: own.maxByOrNull { it.lastSeen }?.id
    }
}
