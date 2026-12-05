package io.automated.ventures.everypods.utils.peer

/**
 * Notices a configured peer whose Bluetooth LE bond with this phone is gone but which keeps connecting.
 *
 * On 5 Dec an encryption timeout made the Xiaomi drop its bond with the Mac. The Mac kept its half and
 * reconnected every ~65 s for hours; Android refused each encrypted subscribe before the app saw it, so
 * nothing told the user that only pairing again would fix it. Neither side can drop the stale half alone.
 */
class PeerBondLossTracker(
    private val threshold: Int = 3,
    private val windowMs: Long = 15 * 60_000L,
) {
    private val attempts = mutableMapOf<String, MutableList<Long>>()
    private val reported = mutableSetOf<String>()

    /**
     * A configured peer connected while this phone holds no bond with it. True once, when this connect
     * makes it [threshold] such connects within [windowMs]; the caller then tells the user.
     */
    fun unbondedConnect(address: String, nowMs: Long): Boolean {
        val key = address.uppercase()
        val times = attempts.getOrPut(key) { mutableListOf() }
        times.add(nowMs)
        times.removeAll { nowMs - it > windowMs }
        if (times.size < threshold || key in reported) return false
        reported.add(key)
        return true
    }

    fun isReported(address: String): Boolean = address.uppercase() in reported

    /** Bonded again (or linked): forget it. True when it had been reported, so the notice can go. */
    fun bonded(address: String): Boolean {
        val key = address.uppercase()
        attempts.remove(key)
        return reported.remove(key)
    }
}
