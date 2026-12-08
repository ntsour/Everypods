package io.automated.ventures.everypods.utils.peer

/** How Android recorded a bonded device ([android.bluetooth.BluetoothDevice.getType]), without the framework type. */
enum class PeerBondType { CLASSIC, LE, DUAL, UNKNOWN }

/**
 * Notices a Mac that Android bonded over Bluetooth Classic only (8 Dec).
 *
 * A pairing started from the Mac's System Settings often leaves the phone with a BR/EDR bond and no LE keys
 * (`dumpsys bluetooth_manager`: `BR_EDR`, `le_linkkey_known:F`; a healthy one is `DUAL`, `le_linkkey_known:T`).
 * The Mac can still link, but without LE keys it cannot recognise this phone's rotating LE address, so after the
 * first real disconnect (the Mac sleeping, say) it never finds the phone again. Only an LE pairing started from
 * the Mac ("Look again" in its window) fixes it; the type then becomes DUAL and the warning clears by itself.
 */
object ClassicOnlyMacBond {
    /**
     * The HELLO carries no platform (only installation id, name, capabilities), and a Mac and a Windows PC are
     * both Bluetooth class COMPUTER. A Mac's Bluetooth name is its computer name, which macOS makes from the
     * model ("MacBook Air de nikos", "iMac", "Mac mini"), so that is the only tell. A Mac renamed without "Mac"
     * is missed, which just means no warning.
     */
    fun looksLikeMac(name: String?): Boolean = name?.contains("mac", ignoreCase = true) == true

    /** [isComputer]: Bluetooth major class COMPUTER. [bonded]: this phone holds a bond with it right now. */
    fun isClassicOnly(isComputer: Boolean, name: String?, bonded: Boolean, type: PeerBondType): Boolean =
        isComputer && bonded && type == PeerBondType.CLASSIC && looksLikeMac(name)
}

/**
 * Remembers which peers are classic-only, so a change is logged once instead of on every check, and a
 * notification goes out at most once per [notifyIntervalMs] per Mac.
 */
class ClassicOnlyBondTracker(private val notifyIntervalMs: Long = 24 * 60 * 60_000L) {
    private val flagged = mutableSetOf<String>()
    private val lastNotified = mutableMapOf<String, Long>()

    /** What a check found out: [changed] only when the verdict differs from the last one. */
    data class Update(val changed: Boolean, val classicOnly: Boolean, val notify: Boolean)

    fun update(address: String, classicOnly: Boolean, nowMs: Long): Update {
        val key = address.uppercase()
        val was = key in flagged
        if (classicOnly) flagged.add(key) else flagged.remove(key)
        val last = lastNotified[key]
        val notify = classicOnly && (last == null || nowMs - last >= notifyIntervalMs)
        if (notify) lastNotified[key] = nowMs
        return Update(changed = was != classicOnly, classicOnly = classicOnly, notify = notify)
    }

    fun isClassicOnly(address: String): Boolean = address.uppercase() in flagged

    /** The peer was removed: forget it. */
    fun forget(address: String) {
        val key = address.uppercase()
        flagged.remove(key)
        lastNotified.remove(key)
    }
}
