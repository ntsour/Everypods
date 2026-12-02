/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils

import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Call and audio state for code that must not block: the head-gesture controller on the main thread, and peer
 * snapshots. AudioManager.getMode / isMusicActive and TelecomManager.isInCall are binder calls into system_server
 * that wait as long as AudioService does. On a Pixel 10 (1 Dec 2026) a call start stalled the audio HAL: getMode,
 * read by the 250 ms gesture tick, froze the main thread into an ANR, and isMusicActive blocked an LE peer session
 * while it held the session's lock.
 *
 * Every platform read runs on [worker] (one thread is enough: each kind of read has at most one queued):
 * - [audioMode] is the last mode the mode-changed listener reported through [onModeChanged], seeded once by
 *   [start]. A seed read never overwrites a newer listener report.
 * - [telecomInCall] is re-read by [refreshTelecom] (Telecom has no listener for apps). A request during a read
 *   queues one more read; [onTelecomChanged] runs on [worker] when the value changes.
 * - [readForPeers] reads phone-state permission, Telecom and media playback for one peer snapshot and waits at
 *   most a given time, so peers get the same answer as before unless the audio system is stalled.
 */
class CallAudioState(
    private val worker: Executor,
    private val platform: Platform,
    private val onTelecomChanged: (Boolean) -> Unit = {},
) {
    /** The blocking platform reads, called only on [worker]. */
    interface Platform {
        fun audioMode(): Int
        fun phoneStatePermitted(): Boolean
        fun telecomInCall(): Boolean
        fun musicActive(): Boolean
    }

    /** One peer snapshot's platform state: [musicActive] is null when playback could not be read. */
    data class PeerReading(val phoneStatePermitted: Boolean, val telecomInCall: Boolean, val musicActive: Boolean?)

    private val lock = Any()
    private var modeReports = 0L
    private var telecomReading = false
    private var telecomAgain = false
    private var peerRead: CompletableFuture<PeerReading>? = null

    /** AudioManager.MODE_NORMAL (0) until the first read or report. */
    @Volatile var audioMode: Int = 0
        private set

    /** Telecom's in-call flag as of the last read; false without phone-state permission or before a read. */
    @Volatile var telecomInCall: Boolean = false
        private set

    /** The mode-changed listener's report (any thread); it always wins over a seed read. */
    fun onModeChanged(mode: Int) {
        synchronized(lock) {
            modeReports++
            audioMode = mode
        }
    }

    /**
     * On [worker]: runs [register] (adding the mode listener is itself a binder call), then seeds [audioMode] with
     * one read and calls [onModeSeeded] with it, unless the listener reported a mode first.
     */
    fun start(register: () -> Unit = {}, onModeSeeded: (Int) -> Unit = {}) {
        val token = synchronized(lock) { modeReports }
        execute {
            // An exception escaping a worker thread would kill the process; [register] reports its own failures.
            runCatching(register)
            val mode = runCatching { platform.audioMode() }.getOrNull() ?: return@execute
            val seeded = synchronized(lock) {
                (modeReports == token).also { if (it) audioMode = mode }
            }
            if (seeded) runCatching { onModeSeeded(mode) }
        }
        refreshTelecom()
    }

    /** Re-reads [telecomInCall] on [worker]; never blocks. */
    fun refreshTelecom() {
        synchronized(lock) {
            if (telecomReading) { telecomAgain = true; return }
            telecomReading = true
        }
        if (!execute(::readTelecom)) synchronized(lock) { telecomReading = false; telecomAgain = false }
    }

    private fun readTelecom() {
        while (true) {
            storeTelecom(runCatching { platform.phoneStatePermitted() && platform.telecomInCall() }.getOrDefault(false))
            synchronized(lock) {
                if (!telecomAgain) { telecomReading = false; return }
                telecomAgain = false
            }
        }
    }

    private fun storeTelecom(value: Boolean) {
        val changed = synchronized(lock) { (telecomInCall != value).also { telecomInCall = value } }
        if (changed) runCatching { onTelecomChanged(value) }
    }

    /**
     * Reads the platform state a peer snapshot needs on [worker] and waits at most [timeoutMs] for it. Concurrent
     * callers share one read. Null if it does not land in time (the audio system is stalled) or [worker] is gone.
     */
    fun readForPeers(timeoutMs: Long): PeerReading? {
        var schedule = false
        val future = synchronized(lock) {
            peerRead ?: CompletableFuture<PeerReading>().also { peerRead = it; schedule = true }
        }
        if (schedule && !execute { readPeers(future) }) {
            synchronized(lock) { if (peerRead === future) peerRead = null }
            return null
        }
        return try {
            future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            null
        } catch (_: ExecutionException) {
            null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }
    }

    private fun readPeers(future: CompletableFuture<PeerReading>) {
        val reading = runCatching {
            val permitted = platform.phoneStatePermitted()
            val telecom = permitted && runCatching { platform.telecomInCall() }.getOrDefault(false)
            PeerReading(permitted, telecom, runCatching { platform.musicActive() }.getOrNull())
        }
        synchronized(lock) { if (peerRead === future) peerRead = null }
        reading.onSuccess { storeTelecom(it.telecomInCall); future.complete(it) }
            .onFailure { future.completeExceptionally(it) }
    }

    private fun execute(block: () -> Unit): Boolean = try {
        worker.execute(block)
        true
    } catch (_: RejectedExecutionException) {
        false
    }
}
