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
 *  3. Stored memory: the last observation that confirmed both buds in the case (from AACP, a holder or a
 *     closed-lid advert) stays valid until a newer observation contradicts it (a bud worn or not charging,
 *     or the lid open). A newer advert that agrees (for example a closed-lid advert without battery levels)
 *     keeps it. It also expires after [IN_CASE_MEMORY_MAX_AGE_MS]: opening the case produces adverts, but only
 *     a phone whose scanner hears them can see that, and on 4 Dec a Xiaomi that had received no advert for
 *     days refused to take over AirPods already in the user's ears on a 53-minute-old memory.
 *  4. Otherwise the newest of the fresh local BLE reading and the fresh reports from non-holder peers.
 *  5. Nothing fresh: unknown.
 */
object EarStateResolver {
    /**
     * How long the stored in-case memory may answer. It exists to stop repeated paging of a closed case in the
     * minute after the control link drops; past this it is more likely wrong than right.
     */
    const val IN_CASE_MEMORY_MAX_AGE_MS: Long = 10 * 60_000L

    data class Observation(
        val leftInEar: Boolean,
        val rightInEar: Boolean,
        val leftCharging: Boolean,
        val rightCharging: Boolean,
        /** Elapsed-realtime (monotonic) time the reading was taken or received. */
        val atElapsedMs: Long,
        /**
         * BLE only: the advert says the lid is closed (with valid battery levels). A closed lid with both buds
         * charging and out of ear means stored: unlike an open lid, it cannot be a bud just pulled out.
         */
        val lidClosed: Boolean = false,
        /** BLE only: the advert's lid bit (true = open); null when the source has no lid state. */
        val lidOpen: Boolean? = null,
    ) {
        /** Says something "both in the case" cannot be: a bud worn, a bud not charging, or the lid open. */
        val contradictsInCase: Boolean
            get() = leftInEar || rightInEar || !leftCharging || !rightCharging || lidOpen == true
    }

    enum class Source(val label: String) {
        AACP("aacp"), HOLDER_PEER("holder peer"), BLE("ble"), PEER("peer"), STORED_MEMORY("stored memory"), NONE("none")
    }

    data class Result(
        /** Any bud in an ear; null = unknown. */
        val worn: Boolean?,
        /**
         * Both buds charging and neither in an ear; null = unknown. Only a control-link source (our AACP or the
         * holder's report), a closed-lid advert or the stored memory can say so: a pod just taken out of an
         * open case keeps advertising charging for a second or two, and a lagging open-lid advert must not
         * block a takeover.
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
        storedMemory: Observation? = null,
        storedMemoryMaxAgeMs: Long = IN_CASE_MEMORY_MAX_AGE_MS,
    ): Result {
        if (aacp != null) return result(aacp, Source.AACP, nowMs)

        val holderReport = peers.entries
            .filter { (mac, _) -> holders.any { it.equals(mac, ignoreCase = true) } }
            .maxByOrNull { it.value.atElapsedMs }
        if (holderReport != null) return result(holderReport.value, Source.HOLDER_PEER, nowMs)

        if (storedMemory != null && nowMs - storedMemory.atElapsedMs < storedMemoryMaxAgeMs &&
            (listOfNotNull(ble) + peers.values).none { it.atElapsedMs > storedMemory.atElapsedMs && it.contradictsInCase }) {
            return Result(worn = false, bothInCase = true, Source.STORED_MEMORY, nowMs - storedMemory.atElapsedMs)
        }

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
            } else if (worn) false
            else if (source == Source.BLE && o.lidClosed && o.leftCharging && o.rightCharging) true
            else null,
            source = source,
            ageMs = nowMs - o.atElapsedMs,
        )
    }
}
