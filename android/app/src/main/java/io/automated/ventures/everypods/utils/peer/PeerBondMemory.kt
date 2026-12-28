package io.automated.ventures.everypods.utils.peer

/**
 * Remembers the peers this phone was paired with, so a pairing that disappears is noticed at once.
 *
 * [PeerBondLossTracker] only sees a peer that keeps connecting without a bond. When both sides lost it (27 Dec, a
 * pairing removed on one phone), neither connects any more, and nothing told the user why the phones didn't link.
 * Android also forgets the name of an unpaired device, so the name is kept here.
 */
class PeerBondMemory(private val store: Store) {
    interface Store {
        fun get(key: String): String?
        fun put(key: String, value: String?)
    }

    enum class Change { NONE, LOST, RESTORED }

    private fun nameKey(peer: String) = "name:${peer.uppercase()}"
    private fun lostKey(peer: String) = "lost:${peer.uppercase()}"

    fun name(peer: String): String? = store.get(nameKey(peer))?.takeIf { it.isNotBlank() }
    fun isLost(peer: String): Boolean = store.get(lostKey(peer)) != null

    /** This phone holds a bond with [peer]. */
    @Synchronized fun bonded(peer: String, name: String?): Change {
        val known = store.get(nameKey(peer))
        val latest = name?.takeIf { it.isNotBlank() } ?: known.orEmpty()
        if (latest != known) store.put(nameKey(peer), latest)
        if (!isLost(peer)) return Change.NONE
        store.put(lostKey(peer), null)
        return Change.RESTORED
    }

    /**
     * This phone holds no bond with [peer]. LOST once per loss, and only if they were paired before: seen bonded
     * here, or [linkedBefore] (their installation ID is known, which takes a link).
     */
    @Synchronized fun notBonded(peer: String, linkedBefore: Boolean): Change {
        if (isLost(peer) || (store.get(nameKey(peer)) == null && !linkedBefore)) return Change.NONE
        store.put(lostKey(peer), "1")
        return Change.LOST
    }

    @Synchronized fun forget(peer: String) {
        store.put(nameKey(peer), null)
        store.put(lostKey(peer), null)
    }
}
