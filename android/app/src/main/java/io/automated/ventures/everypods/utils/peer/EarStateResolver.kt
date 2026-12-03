package io.automated.ventures.everypods.utils.peer

/**
 * Best available answer to "are the AirPods worn / in the case", from every source we have: our own control
 * link (AACP), our own BLE advert reading, and reports forwarded by peer phones ([PeerBatteryPacket]).
 *
 * Priority:
 *  1. Local AACP (control link up) wins outright.
 *  2. A report from a peer that currently holds the AirPods stays valid while it holds them: holders forward
 *     their AACP-derived state, and connected AirPods advertise rarely, so a holder's last report can be old.
 *     With several holders the newest report wins.
 *  3. Otherwise the newest of the fresh local BLE reading and the fresh reports from non-holder peers.
 *  4. Nothing fresh: unknown.
 */
object EarStateResolver {
    data class Observation(
        val leftInEar: Boolean,
        val rightInEar: Boolean,
        val leftCharging: Boolean,
        val rightCharging: Boolean,
        /** Elapsed-realtime (monotonic) time the reading was taken or received. */
        val atElapsedMs: Long,
    )

    enum class Source(val label: String) {
        AACP("aacp"), HOLDER_PEER("holder peer"), BLE("ble"), PEER("peer"), NONE("none")
    }

    data class Result(
        /** Any bud in an ear; null = unknown. */
        val worn: Boolean?,
        /**
         * Both buds charging and neither in an ear; null = unknown. Only a control-link source (our AACP or the
         * holder's report) can say so: a pod just taken out of the case keeps advertising charging for a second
         * or two, and a lagging advert must not block a takeover.
         */
        val bothInCase: Boolean?,
        val source: Source,
        /** Age of the chosen observation, null when unknown. */
        val ageMs: Long?,
    )

    fun resolve(
        aacp: Observation?,
        ble: Observation?,
        peers: Map<String, Observation>,
        holders: Collection<String>,
        nowMs: Long,
        bleFreshMs: Long,
        peerFreshMs: Long,
    ): Result {
        if (aacp != null) return result(aacp, Source.AACP, nowMs)

        val holderReport = peers.entries
            .filter { (mac, _) -> holders.any { it.equals(mac, ignoreCase = true) } }
            .maxByOrNull { it.value.atElapsedMs }
        if (holderReport != null) return result(holderReport.value, Source.HOLDER_PEER, nowMs)

        var best: Observation? = null
        var bestSource = Source.NONE
        if (ble != null && nowMs - ble.atElapsedMs < bleFreshMs) {
            best = ble
            bestSource = Source.BLE
        }
        for (report in peers.values) {
            if (nowMs - report.atElapsedMs >= peerFreshMs) continue
            if (best == null || report.atElapsedMs > best.atElapsedMs) {
                best = report
                bestSource = Source.PEER
            }
        }
        return best?.let { result(it, bestSource, nowMs) } ?: Result(null, null, Source.NONE, null)
    }

    private fun result(o: Observation, source: Source, nowMs: Long): Result {
        val worn = o.leftInEar || o.rightInEar
        return Result(
            worn = worn,
            bothInCase = if (source == Source.AACP || source == Source.HOLDER_PEER) {
                !worn && o.leftCharging && o.rightCharging
            } else if (worn) false else null,
            source = source,
            ageMs = nowMs - o.atElapsedMs,
        )
    }
}
