package io.automated.ventures.everypods.utils.peer

/**
 * Which centrals have current handles for our GATT service (PeerGattServer). Each re-add of the service moves
 * its handles for every central. A central's handles are current only if it subscribed (wrote our CCCD, which it
 * can only find at the current handles) since the last re-add. Being connected during a re-add is not enough:
 * on 29 Nov the Mac's link dropped at the moment the Xiaomi re-added its service for the PC, it never got the
 * Service Changed, and it then failed every minute with "The handle is invalid" until the pairing broke.
 *
 * Our own re-adds are not the only change: the GATT database is shared with every app, and other apps add and
 * remove services while a central is away. A central that connects and leaves without subscribing is treated as
 * stale too. On 1 Dec the PC failed every link to the Pixel from 08:43 to 09:36 without ever reaching our CCCD,
 * after Spotify and Find My Device had changed the database overnight. The Pixel still counted the PC as fresh, so
 * it never nudged it, until an app reinstall reopened the server.
 *
 * A central with stale handles may be nudged (the service re-added while it is connected) once per re-add. Once it
 * subscribes again, a later staleness may be nudged again.
 * Not thread-safe: owned by PeerGattServer's handler thread.
 */
class CentralFreshness {
    private var epoch = 0
    private val subscribedAt = HashMap<String, Int>()
    private val nudgedAt = HashMap<String, Int>()
    /** Centrals that subscribed during their current link. */
    private val subscribedThisLink = HashSet<String>()

    /** The server was (re)opened: every central's handles are unknown. */
    fun reset() {
        epoch++
        subscribedAt.clear()
        nudgedAt.clear()
        subscribedThisLink.clear()
    }

    /** [address] connected: a new link, not subscribed yet. */
    fun connected(address: String) {
        subscribedThisLink.remove(address)
    }

    /** [address] subscribed: its handles are current, and a later staleness may be nudged again. */
    fun subscribed(address: String) {
        subscribedAt[address] = epoch
        nudgedAt.remove(address)
        subscribedThisLink.add(address)
    }

    /**
     * [address] disconnected. A link that ended without a subscribe means the central could not find our CCCD, so
     * its handles are not current. Returns true if that made a fresh central stale.
     */
    fun disconnected(address: String): Boolean {
        if (subscribedThisLink.remove(address)) return false
        return subscribedAt.remove(address) == epoch
    }

    fun isFresh(address: String): Boolean = subscribedAt[address] == epoch

    /** Whether [address] has stale handles and has not been nudged since the last re-add. */
    fun mayNudge(address: String): Boolean = !isFresh(address) && nudgedAt[address] != epoch

    /** The service is being re-added to nudge [address]: every central's handles move. */
    fun nudging(address: String) {
        epoch++
        nudgedAt[address] = epoch
    }
}
