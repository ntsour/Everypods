package io.automated.ventures.everypods.utils

/**
 * Pure timing guard for lid-open auto-connect.
 *
 * A successful local A2DP connection that disappears immediately after a passive
 * lid-open attempt is a contention signal: another phone still owns the AirPods.
 * Retrying in that state only creates an A2DP tug-of-war.
 */
object LidAutoconnectPolicy {
    const val BLE_EVIDENCE_MAX_AGE_MS = 10_000L
    const val SCAN_PROBE_BASE_INTERVAL_MS = 45_000L
    const val SCAN_PROBE_MAX_INTERVAL_MS = 5 * 60_000L

    /**
     * Gap before the next recovery probe of a silent scan. Each probe is a 20 s
     * low-latency scan; silence is normal (AirPods in the closed case or away), and on
     * some phones permanent (a Xiaomi's system drops AirPods proximity adverts before apps
     * see them), so the gap doubles after each probe that hears nothing, up to 5 min.
     * Any advert resets it.
     */
    fun scanProbeIntervalMs(consecutiveEmptyProbes: Int): Long {
        val doublings = consecutiveEmptyProbes.coerceIn(0, 10)
        return (SCAN_PROBE_BASE_INTERVAL_MS shl doublings).coerceAtMost(SCAN_PROBE_MAX_INTERVAL_MS)
    }

    const val FOREGROUND_SCAN_RESTART_MIN_GAP_MS = 30_000L

    /**
     * Whether coming to the foreground should fully restart BLE scanning. HyperOS denies
     * scan starts from apps that aren't in the foreground (a foreground service isn't
     * always enough) without calling onScanFailed, so a scanner started in the background
     * may not exist. A start made in the foreground passes that check, and any advert since
     * the start proves the scanner works.
     */
    fun shouldRestartScanOnForeground(
        nowMs: Long,
        scanningDesired: Boolean,
        hasScanner: Boolean,
        startedInForeground: Boolean,
        startedAtMs: Long,
        lastAdvertisementMs: Long,
        lastForegroundRestartAtMs: Long,
    ): Boolean {
        if (!scanningDesired) return false
        if (lastForegroundRestartAtMs > 0L && nowMs - lastForegroundRestartAtMs < FOREGROUND_SCAN_RESTART_MIN_GAP_MS) return false
        if (!hasScanner) return true
        if (startedInForeground) return false
        return lastAdvertisementMs < startedAtMs
    }

    /** Every scanner start gets a full grace period, even if its predecessor saw an old ad. */
    fun isScanSilent(nowMs: Long, startedAtMs: Long, lastAdvertisementMs: Long, timeoutMs: Long): Boolean {
        if (startedAtMs <= 0L) return true
        val lastActivity = maxOf(startedAtMs, lastAdvertisementMs)
        return nowMs >= lastActivity && nowMs - lastActivity >= timeoutMs
    }

    /**
     * Batched scan results arrive seconds apart, so a lid kept open while only the batch
     * scan delivers must not read as closed between batches.
     */
    fun lidSilenceTimeoutMs(lastLiveMs: Long, lastBatchMs: Long, liveTimeoutMs: Long, batchTimeoutMs: Long): Long =
        if (lastBatchMs > lastLiveMs) batchTimeoutMs else liveTimeoutMs

    /**
     * Each flusher restart is a scan start and radio churn, so while the AirPods stay
     * silent (case shut, out of range) restarts space out from 10 s to a minute.
     */
    fun batchFlusherIntervalMs(emptyCycles: Int): Long =
        (10_000L shl emptyCycles.coerceIn(0, 3)).coerceAtMost(60_000L)

    /** Scan timestamps use Android elapsed realtime, not wall time or callback delivery time. */
    fun isFreshBleObservation(observedAtMs: Long, nowMs: Long): Boolean =
        observedAtMs > 0 && nowMs >= observedAtMs && nowMs - observedAtMs <= BLE_EVIDENCE_MAX_AGE_MS

    /** A fresh advert in which the AirPods report no connected device; "Unknown" and every in-use state are not. */
    fun advertisesNoConnection(connectionState: String, observedAtMs: Long, nowMs: Long): Boolean =
        connectionState == "Disconnected" && isFreshBleObservation(observedAtMs, nowMs)

    /** Last-holder recovery may start from BLE alone, but only for fresh verified availability. */
    fun mayStartFromBleAvailability(
        observedAtMs: Long, nowMs: Long, identityVerified: Boolean, lidOpen: Boolean,
        leftInEar: Boolean, rightInEar: Boolean, stored: Boolean,
        featureEnabled: Boolean, lastHolder: Boolean, alreadyConnected: Boolean,
    ): Boolean = isFreshBleObservation(observedAtMs, nowMs) && identityVerified &&
        (lidOpen || leftInEar || rightInEar) && !stored && featureEnabled && lastHolder && !alreadyConnected

    fun mayAcceptBleScan(observedAtMs: Long, nowMs: Long, latestAcceptedMs: Long?): Boolean =
        isFreshBleObservation(observedAtMs, nowMs) &&
            (latestAcceptedMs == null || observedAtMs >= latestAcceptedMs)

    /** Contradictory wear reports and stale charging flags are not proof of storage. */
    fun bleConfirmsStored(observedAtMs: Long, nowMs: Long, lidOpen: Boolean,
                          leftCharging: Boolean, rightCharging: Boolean,
                          leftInEar: Boolean, rightInEar: Boolean, batteryLevelsValid: Boolean): Boolean =
        isFreshBleObservation(observedAtMs, nowMs) && batteryLevelsValid && !lidOpen && leftCharging && rightCharging &&
            !leftInEar && !rightInEar

    /** An open lid can intentionally start a connection while buds are still charging. */
    fun storedBudsCancel(confirmedAacpStored: Boolean, freshBleStored: Boolean,
                         freshBleLidOpen: Boolean, freshAacpRemoval: Boolean): Boolean =
        !freshBleLidOpen && (confirmedAacpStored || (freshBleStored && !freshAacpRemoval))

    /** A fresh closed-empty observation can preserve, but cannot extend, recent removal evidence. */
    fun bleCanKeepRemovalIntent(recentEvidenceMs: Long, currentObservationMs: Long,
                                nowMs: Long, stored: Boolean): Boolean =
        !stored && isFreshBleObservation(recentEvidenceMs, nowMs) &&
            isFreshBleObservation(currentObservationMs, nowMs)

    /** A terminal or skipped attempt still consumes the episode until it closes or expires. */
    fun isDuplicateActiveEpisode(nowMs: Long, deadlineMs: Long): Boolean =
        deadlineMs > 0L && nowMs < deadlineMs

    /** Closing an empty case after removing the buds must not cancel the connect. */
    fun preserveRecoveryAfterClose(nowMs: Long, deadlineMs: Long, bothBudsCharging: Boolean): Boolean =
        nowMs < deadlineMs && !bothBudsCharging

    /** A callback from a cancelled/replaced cycle must never issue a headset command. */
    fun mayIssueDeferredConnect(
        nowMs: Long, requestedDeadlineMs: Long, activeDeadlineMs: Long, active: Boolean,
        enabled: Boolean, peerHolding: Boolean, peerCooldownUntilMs: Long, contentionUntilMs: Long,
    ): Boolean = active && enabled && !peerHolding && requestedDeadlineMs == activeDeadlineMs &&
        nowMs < activeDeadlineMs && nowMs >= peerCooldownUntilMs && nowMs >= contentionUntilMs

    /** Under the lid-close timeout, so a quick close cancels first. */
    const val CASE_OPEN_DELAY_MS = 400L
    /** On 26 Dec 2026 Play on the other phone came 4.5 s after the case opened. */
    const val CASE_OPEN_DELAY_SHARED_MS = 6_000L

    /**
     * Wait before the last holder connects on a case opening. With another device linked, Play there gets the
     * AirPods first. Taking them back from a phone that has just connected can start a loop: its Android settings
     * app reconnects each time the AirPods drop it, and EveryPods has no permission to disconnect there.
     */
    fun caseOpenDelayMs(otherDeviceLinked: Boolean): Long =
        if (otherDeviceLinked) CASE_OPEN_DELAY_SHARED_MS else CASE_OPEN_DELAY_MS

    const val CONTESTED_CONNECTION_WINDOW_MS = 8_000L
    const val CONTENTION_COOLDOWN_MS = 15_000L

    fun isContestedConnection(
        lidAttemptAtMs: Long,
        a2dpConnectedAtMs: Long,
        a2dpDisconnectedAtMs: Long,
    ): Boolean =
        lidAttemptAtMs > 0L &&
            a2dpConnectedAtMs >= lidAttemptAtMs &&
            a2dpDisconnectedAtMs >= a2dpConnectedAtMs &&
            a2dpDisconnectedAtMs - a2dpConnectedAtMs < CONTESTED_CONNECTION_WINDOW_MS
}
