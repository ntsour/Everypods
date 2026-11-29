package io.automated.ventures.everypods.utils.peer

/**
 * Which centrals have current handles for our GATT service (PeerGattServer). Each re-add of the service moves
 * its handles for every central. A central's handles are current only if it subscribed (wrote our CCCD, which it
 * can only find at the current handles) since the last re-add. Being connected during a re-add is not enough:
 * on 29 Nov the Mac's link dropped at the moment the Xiaomi re-added its service for the PC, it never got the
 * Service Changed, and it then failed every minute with "The handle is invalid" until the pairing broke.
 *
 * A central with stale handles may be nudged (the service re-added while it is connected) once per re-add.
 * Not thread-safe: owned by PeerGattServer's handler thread.
 */
class CentralFreshness {
    private var epoch = 0
    private val subscribedAt = HashMap<String, Int>()
    private val nudgedAt = HashMap<String, Int>()

    /** The server was (re)opened: every central's handles are unknown. */
    fun reset() {
        epoch++
        subscribedAt.clear()
        nudgedAt.clear()
    }

    /** [address] subscribed: its handles are current. */
    fun subscribed(address: String) { subscribedAt[address] = epoch }

    fun isFresh(address: String): Boolean = subscribedAt[address] == epoch

    /** Whether [address] has stale handles and has not been nudged since the last re-add. */
    fun mayNudge(address: String): Boolean = !isFresh(address) && nudgedAt[address] != epoch

    /** The service is being re-added to nudge [address]: every central's handles move. */
    fun nudging(address: String) {
        epoch++
        nudgedAt[address] = epoch
    }
}
