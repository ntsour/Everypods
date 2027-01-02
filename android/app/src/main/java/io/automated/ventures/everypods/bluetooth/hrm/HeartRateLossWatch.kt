/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.bluetooth.hrm

import io.automated.ventures.everypods.automation.HeartRateSource

enum class HeartRateLossCause {
    /** Another device has the AirPods. */
    TAKEN,
    IN_CASE,
    OUT_OF_EARS,
    /** Nothing arrives and the reason isn't known, or the link is gone. */
    NO_DATA,
    /** The AirPods still send it, but it doesn't reach the app or device that received it. */
    SHARING,
    /** Android or an update ended EveryPods while the heart rate was shared. */
    RESTARTED;

    companion object {
        /** [held]: the AirPods are connected here. [worn] and [inCase]: null = unknown. [taken]: a peer has them. */
        fun of(held: Boolean, worn: Boolean?, inCase: Boolean?, taken: Boolean) = when {
            inCase == true -> IN_CASE
            !held && taken -> TAKEN
            held && worn == false -> OUT_OF_EARS
            else -> NO_DATA
        }
    }
}

/**
 * Heart rate that stopped without the user asking. [method]: null = it was read, not shared. [held]: the AirPods are
 * still connected here. [peerName]: the device that has them now. [ended]: the session is over, not only interrupted.
 */
data class HeartRateLoss(
    val cause: HeartRateLossCause, val method: HeartRateSharingMethod?, val source: HeartRateSource,
    val held: Boolean, val peerName: String?, val ended: Boolean) {
    /** "Take AirPods back" or "Start again" makes sense. */
    val canResume get() = cause != HeartRateLossCause.IN_CASE && (ended || !held)
}

/** Lets a loss be reported once, and not when the user caused it by releasing the AirPods to another device. */
class HeartRateLossWatch(private val elapsed: () -> Long) {
    private var lost = false
    private var expected = false
    private var told = false
    private var releasedAt: Long? = null

    fun released() { releasedAt = elapsed() }

    /** Readings stopped. True: call [due] after [WARN_AFTER_MS]. */
    fun outage(): Boolean {
        lost = true
        if (releasedAt?.let { elapsed() - it < RELEASE_MS } == true) expected = true
        return !expected && !told
    }

    /** True at most once per loss. */
    fun due(): Boolean {
        if (!lost || expected || told) return false
        told = true
        return true
    }

    /** A reading arrived, or the user stopped or started. */
    fun reset() {
        lost = false
        expected = false
        told = false
    }

    companion object {
        /** A short drop comes back by itself. */
        const val WARN_AFTER_MS = 5_000L
        const val RELEASE_MS = 30_000L
    }
}

/** Whether a shared heart rate still gets out: the transport works, and a receiver that was there hasn't left. */
class HeartRateSendingWatch {
    private var method: HeartRateSharingMethod? = null
    private var hadReceiver = false

    /** [ready]: receivers can find this phone. [retrying]: the transport failed and is being set up again. */
    fun broken(method: HeartRateSharingMethod?, ready: Boolean, retrying: Boolean, receivers: Int): Boolean {
        if (method != this.method) {
            this.method = method
            hadReceiver = false
        }
        if (method == null) return false
        if (receivers > 0) hadReceiver = true
        return (retrying && !ready) || (hadReceiver && receivers == 0)
    }

    companion object {
        /** Receivers often drop and reconnect by themselves. */
        const val WARN_AFTER_MS = 10_000L
    }
}
