package io.automated.ventures.everypods.utils.peer

/**
 * Whether a peer's forwarded in-ear report ([PeerBatteryPacket]) still counts as evidence that a bud is worn,
 * for the "hold only when a bud is worn" rule of a takeover.
 *
 * A report read from the AirPods' BLE advert is good for [freshMs]. A report from the phone that holds the
 * AirPods is good for as long as it still holds them: that phone sends its control link's ear state whenever it
 * changes (AirPodsService.shareHolderEarState), and connected AirPods advertise rarely, so its last BLE-based
 * report was often minutes old (29 Nov 17:39: 2.5 min, and the Xiaomi skipped the hold and played on the speaker).
 */
object PeerWearEvidence {
    fun budWorn(
        nowMs: Long,
        reportAtMs: Long,
        budInEar: Boolean,
        source: String?,
        holders: Collection<String>,
        freshMs: Long,
    ): Boolean {
        if (!budInEar || reportAtMs == 0L) return false
        if (nowMs - reportAtMs < freshMs) return true
        return source != null && holders.any { it.equals(source, ignoreCase = true) }
    }
}
