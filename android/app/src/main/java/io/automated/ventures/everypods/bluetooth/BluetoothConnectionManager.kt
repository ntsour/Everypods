/*
    EveryPods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 EveryPods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.automated.ventures.everypods.bluetooth

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.util.Log
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import io.automated.ventures.everypods.bluetooth.connection.ConnectionEngine
import io.automated.ventures.everypods.bluetooth.connection.ConnectionState

/**
 * Process-global handle to the currently-active AirPods connection. Owns:
 *  - the live `BluetoothSocket` reference (legacy callers that pull bytes directly),
 *  - the [ConnectionState] [StateFlow] (sole source of truth for the UI),
 *  - the [ConnectionEngine] instance so the service can route connect calls to it.
 *
 * Lock-free by design: socket, device and generation live in one immutable [Current]
 * snapshot behind an [AtomicReference]. This object is never used as a monitor, and
 * nobody may `synchronized(BluetoothConnectionManager)`: AACP and BLE callbacks run
 * foreign code, and holding a process-wide monitor around them caused a lock-order
 * deadlock. Serialization of AACP work lives in `AacpInbox` instead.
 */
object BluetoothConnectionManager {
    private const val TAG = "BluetoothConnectionManager"

    /** Immutable view of the connection; [generation] increments for every installed socket. */
    data class Current(val socket: BluetoothSocket?, val device: BluetoothDevice?, val generation: Long)

    private val current = AtomicReference(Current(null, null, 0L))

    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state.asStateFlow()

    @Volatile private var engineRef: ConnectionEngine? = null

    /** Consistent socket + generation in one read. */
    fun current(): Current = current.get()

    fun setCurrentConnection(socket: BluetoothSocket, device: BluetoothDevice): Long {
        val updated = current.updateAndGet { Current(socket, device, it.generation + 1) }
        Log.d(TAG, "Current connection set to device: ${device.address}")
        return updated.generation
    }

    fun clearCurrentConnection() {
        val old = current.getAndUpdate { it.copy(socket = null, device = null) }
        closeQuietly(old.socket)
    }

    fun getCurrentSocket(): BluetoothSocket? = current.get().socket

    fun connectionGeneration(): Long = current.get().generation

    fun isCurrentConnectionGeneration(generation: Long): Boolean =
        current.get().generation == generation

    /**
     * True while the socket installed as [generation] is still installed. Clearing keeps
     * the generation (late disconnect broadcasts still match it), so packet acceptance
     * must use this, not [isCurrentConnectionGeneration].
     */
    fun isLive(generation: Long): Boolean =
        current.get().let { it.generation == generation && it.socket != null }

    /** A delayed OS disconnect event may clear only the socket that was current when it fired. */
    fun clearCurrentConnectionIfGeneration(generation: Long): Boolean =
        clearIf { it.generation == generation }

    /** Clears only when [socket] is the exact current instance and [generation] still matches. */
    fun clearCurrentConnectionIf(socket: BluetoothSocket, generation: Long): Boolean =
        clearIf { it.socket === socket && it.generation == generation }

    private inline fun clearIf(matches: (Current) -> Boolean): Boolean {
        while (true) {
            val seen = current.get()
            if (!matches(seen)) return false
            if (current.compareAndSet(seen, seen.copy(socket = null, device = null))) {
                closeQuietly(seen.socket)
                return true
            }
        }
    }

    private fun closeQuietly(socket: BluetoothSocket?) {
        try { socket?.close() } catch (_: Exception) {}
    }

    fun bindEngine(engine: ConnectionEngine) {
        engineRef = engine
    }

    fun engine(): ConnectionEngine? = engineRef

    /** Bridge from the engine's StateFlow into this manager's flow. Called once at engine setup. */
    internal fun publishState(state: ConnectionState) {
        _state.value = state
    }

    /** Cheap predicate for legacy call sites that just want a "is it up?" boolean. */
    fun isConnected(): Boolean = _state.value is ConnectionState.Connected
}
