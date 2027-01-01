/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils.peer

/**
 * While this phone shares the heart rate, another device may not take the AirPods by itself: the request is refused
 * and the user is asked. Keeps, per device, what the user answered. See docs/dev/heart-rate-hold.md.
 */
class HeartRateHold(private val elapsed: () -> Long) {
    private val releasedUntil = HashMap<String, Long>()
    private val quietUntil = HashMap<String, Long>()

    /** False while [peer] may take the AirPods because the user released them to it. */
    @Synchronized
    fun protectsFrom(peer: String): Boolean = !before(releasedUntil[peer.uppercase()])

    /** True when the user should be asked about [peer]; a device that keeps asking is not shown each time. */
    @Synchronized
    fun shouldAsk(peer: String): Boolean {
        val key = peer.uppercase()
        if (before(quietUntil[key])) return false
        quietUntil[key] = elapsed() + ASK_AGAIN_MS
        return true
    }

    @Synchronized
    fun release(peer: String) {
        val key = peer.uppercase()
        releasedUntil[key] = elapsed() + RELEASE_MS
        quietUntil.remove(key)
    }

    @Synchronized
    fun ignore(peer: String) {
        quietUntil[peer.uppercase()] = elapsed() + IGNORE_MS
    }

    @Synchronized
    fun clear() {
        releasedUntil.clear()
        quietUntil.clear()
    }

    private fun before(deadline: Long?) = deadline != null && elapsed() < deadline

    companion object {
        /** The released device asks again and connects within this time; then the AirPods are protected again. */
        const val RELEASE_MS = 20_000L
        const val ASK_AGAIN_MS = 60_000L
        const val IGNORE_MS = 5 * 60_000L
    }
}

/** Tells every linked device whether the heart rate keeps the AirPods from it. [send] runs only on a change. */
class HeartRateHoldNotice(private val send: (mac: String, active: Boolean) -> Unit) {
    private val sent = HashMap<String, Boolean>()

    @Synchronized
    fun update(linked: Set<String>, keptFrom: (mac: String) -> Boolean) {
        val peers = linked.mapTo(sortedSetOf()) { it.uppercase() }
        sent.keys.retainAll(peers)
        for (peer in peers) {
            val active = keptFrom(peer)
            if ((sent[peer] ?: false) == active) continue
            sent[peer] = active
            send(peer, active)
        }
    }

    /** A new link starts from "idle". */
    @Synchronized
    fun linkChanged(mac: String) {
        sent.remove(mac.uppercase())
    }
}
