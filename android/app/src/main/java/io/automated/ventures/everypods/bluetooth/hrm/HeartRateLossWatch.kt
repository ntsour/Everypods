/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.bluetooth.hrm

import io.automated.ventures.everypods.automation.HeartRateSource

/**
 * Shared heart rate that stopped arriving. [held]: the AirPods are still connected here. [peerName]: the device that
 * has them now, if known.
 */
data class HeartRateLoss(
    val method: HeartRateSharingMethod, val source: HeartRateSource, val held: Boolean, val peerName: String?)

/** Decides when a lost shared heart rate is worth a warning: once per loss, and not when the user caused it. */
class HeartRateLossWatch(private val elapsed: () -> Long) {
    private var lost = false
    private var expected = false
    private var told = false
    private var releasedAt: Long? = null

    /** The user released the AirPods to another device. */
    fun released() { releasedAt = elapsed() }

    /** Readings stopped, or the link was lost after they did. True: call [due] after [WARN_AFTER_MS]. */
    fun outage(): Boolean {
        lost = true
        if (releasedAt?.let { elapsed() - it < RELEASE_MS } == true) expected = true
        return !expected && !told
    }

    /** [held]: the AirPods are still connected here. [worn]: null = unknown. True at most once per loss. */
    fun due(held: Boolean, worn: Boolean?): Boolean {
        if (!lost || expected || told) return false
        // Taken out of the ears: the user knows.
        if (held && worn == false) return false
        told = true
        return true
    }

    /** A reading arrived, or the user stopped or started sharing. */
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
