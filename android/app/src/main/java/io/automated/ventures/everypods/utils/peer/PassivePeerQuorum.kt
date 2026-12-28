package io.automated.ventures.everypods.utils.peer

/**
 * When a configured peer this phone can't reach stops blocking an automatic connect. A reachable peer never does:
 * it must report the AirPods released. The remaining risk is a peer that is using them out of reach, so either the
 * AirPods themselves advertise that no device is connected to them, or the peer has been gone for a long time and
 * the AirPods don't look in use. Time alone isn't enough: on 28 Dec a phone whose pairing was gone for a day played
 * on the AirPods, and the idle phone took them six times in ten minutes.
 */
object UnreachablePeerRule {
    const val IGNORE_AFTER_MS = 10 * 60_000L

    fun mayIgnore(airPodsAdvertiseDisconnected: Boolean, airPodsMayBeInUse: Boolean, unreachableForMs: Long): Boolean =
        airPodsAdvertiseDisconnected || (!airPodsMayBeInUse && unreachableForMs >= IGNORE_AFTER_MS)
}

/** How long each configured peer has been out of reach, counted only while it could have been reached. */
class PeerReachability(private val clock: ElapsedClock) {
    private val unreachableSince = mutableMapOf<String, Long>()

    /** Newly configured peers start counting now; removed ones are forgotten. */
    @Synchronized fun configure(peers: Set<String>) {
        val keys = peers.mapTo(mutableSetOf()) { it.uppercase() }
        unreachableSince.keys.retainAll(keys)
        keys.forEach { unreachableSince.putIfAbsent(it, clock.nowMs()) }
    }

    /** A link to this peer just ended, so it was reachable until now. */
    @Synchronized fun linkEnded(peer: String) {
        unreachableSince.computeIfPresent(peer.uppercase()) { _, _ -> clock.nowMs() }
    }

    /** Bluetooth or coordination was off here: that time says nothing about the peers. */
    @Synchronized fun restart() {
        unreachableSince.replaceAll { _, _ -> clock.nowMs() }
    }

    /** Only meaningful while the peer is not connected. Unknown peers count as just lost. */
    @Synchronized fun unreachableForMs(peer: String): Long =
        unreachableSince[peer.uppercase()]?.let { clock.nowMs() - it } ?: 0L
}

/**
 * Peers whose link still looks up but that left a request unanswered: a link that died is only noticed after 45 s or
 * more (24 Dec: a computer silent since 13:07:11 blocked every round until 13:08:02). Such a peer counts as out of
 * reach until anything is heard from it. By MAC address, any case.
 */
class SilentPeers(private val clock: ElapsedClock) {
    private val lastHeard = mutableMapOf<String, Long>()
    private val silent = mutableSetOf<String>()

    @Synchronized fun heard(peer: String) {
        lastHeard[peer.uppercase()] = clock.nowMs()
        silent.remove(peer.uppercase())
    }

    /** This peer did not answer a request sent at [askedAtMs]; it is only silent if it said nothing else since. */
    @Synchronized fun unanswered(peer: String, askedAtMs: Long): Boolean {
        if ((lastHeard[peer.uppercase()] ?: Long.MIN_VALUE) >= askedAtMs) return false
        silent += peer.uppercase()
        return true
    }

    @Synchronized fun isSilent(peer: String): Boolean = peer.uppercase() in silent
    @Synchronized fun linkEnded(peer: String) { silent.remove(peer.uppercase()) }
}

/** Collects what every configured peer last reported, as one all-or-nothing answer for a passive acquisition. */
class PassivePeerQuorum(
    private val store: PeerOwnershipStore,
    private val connected: (String) -> Boolean,
    private val readySession: (String) -> String?,
    private val acquisitionCapable: (String) -> Boolean,
    private val silent: (String) -> Boolean = { false },
) {
    /** [statuses] of the reachable peers and the [unreachable] ones that were ignored, by installation ID. */
    data class Result(val statuses: Map<String, PassiveAcquisitionCoordinator.PeerStatus>, val unreachable: Set<String>) {
        val idlePeers: Set<String> get() = statuses.filterValues {
            it.ownership == PeerOwnership.RELEASED && it.audioUse == PeerAudioUse.IDLE
        }.keys
        /** At least one peer answered and all that did report the AirPods released and unused. */
        val allReleased: Boolean get() = statuses.isNotEmpty() && idlePeers.size == statuses.size
    }

    /**
     * Null unless every peer in [membersByMac] (address to installation ID) either has a fresh snapshot from its
     * ready session, or is out of reach (or silent) and [mayIgnore] accepts it.
     */
    fun evaluate(headsetId: String, membersByMac: Map<String, String>, mayIgnore: (String) -> Boolean): Result? {
        val ignored = membersByMac.keys.filterTo(mutableSetOf()) { (!connected(it) || silent(it)) && mayIgnore(it) }
        // Reservations and the final command authorization must never reuse a
        // cached RELEASED snapshot after its freshness window has elapsed.
        val observations = store.freshObservations(headsetId, ignored) ?: return null
        val statuses = linkedMapOf<String, PassiveAcquisitionCoordinator.PeerStatus>()
        for ((mac, id) in membersByMac) {
            if (mac in ignored) continue
            if (!acquisitionCapable(mac)) return null
            val observation = observations[mac.uppercase()] ?: return null
            if (readySession(mac) != observation.sessionId) return null
            statuses[id] = PassiveAcquisitionCoordinator.PeerStatus(id, observation.sessionId, observation.revision, 2,
                true, observation.headsetId, observation.ownership, observation.audioUse)
        }
        return Result(statuses, ignored.mapTo(mutableSetOf()) { membersByMac.getValue(it) })
    }

    /** Names, per peer, the condition that makes [evaluate] return null. Diagnostics only. */
    fun problems(headsetId: String, macs: Set<String>, mayIgnore: (String) -> Boolean): Map<String, String> =
        macs.mapNotNull { mac ->
            val session = readySession(mac)
            val problem = when {
                !connected(mac) -> if (mayIgnore(mac)) null else "unreachable"
                session == null -> "no_ready_session"
                !acquisitionCapable(mac) -> "not_acquisition_capable"
                else -> store.snapshotProblem(mac, headsetId)
                    ?: "session_mismatch".takeIf { store.observations()[mac.uppercase()]?.sessionId != session }
            }
            problem?.let { mac to it }
        }.toMap()
}
