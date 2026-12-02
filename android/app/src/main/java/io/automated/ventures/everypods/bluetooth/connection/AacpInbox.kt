/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */

package io.automated.ventures.everypods.bluetooth.connection

import android.util.Log
import io.automated.ventures.everypods.bluetooth.BluetoothConnectionManager
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Serial queue for AACP work. All AACP packet handling and AACP epoch transitions
 * (reset at connection install, disconnected at teardown) run on this one thread, in
 * submission order, so they never interleave. No lock is held while AACP callbacks
 * run, which is what keeps callbacks free to read other components' state.
 *
 * A packet carries the connection generation it was read under; it is dropped at run
 * time unless that connection is still installed (not replaced and not cleared), so no
 * packet is ever processed after the `disconnected()` posted for its connection.
 */
class AacpInbox(
    private val executor: Executor = defaultExecutor(),
    private val isCurrent: (Long) -> Boolean = BluetoothConnectionManager::isLive,
) {
    fun submitPacket(sourceGeneration: Long, data: ByteArray, process: (ByteArray) -> Unit) {
        run {
            if (!isCurrent(sourceGeneration)) return@run
            process(data)
        }
    }

    fun post(block: () -> Unit) = run(block)

    /** Stops the default executor; queued work is discarded. No-op for injected executors. */
    fun shutdown() {
        (executor as? ExecutorService)?.shutdownNow()
    }

    private fun run(block: () -> Unit) {
        try {
            executor.execute {
                try {
                    block()
                } catch (t: Throwable) {
                    Log.e(TAG, "AACP inbox task failed", t)
                }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            // Executor shut down with the service; nothing left to process.
        }
    }

    private companion object {
        const val TAG = "AacpInbox"

        fun defaultExecutor(): ExecutorService = Executors.newSingleThreadExecutor { r ->
            Thread(r, "aacp-inbox").apply { isDaemon = true }
        }
    }
}
