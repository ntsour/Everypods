/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.automation

/** Pure rules for turning one current-location fix into presence evidence (plan §7). */
object PresenceEvidence {
    /** A fix older than this (elapsed-realtime, same boot) is not evidence. */
    const val MAX_FIX_AGE_MS = 30_000L
    /** Hard cap on waiting for a fix. */
    const val FIX_TIMEOUT_MS = 15_000L
    /** At most one fix per this interval per process: no polling loops. */
    const val FIX_COOLDOWN_MS = 2 * 60_000L
    /** Clearly beyond the arrival radius of every zone for this long ends the visit. */
    const val DWELL_TIMEOUT_MS = 15 * 60_000L

    /**
     * True when the whole accuracy circle is beyond the arrival radius, false when the fix itself
     * is within it, null when it is unusable or ambiguous (a coarse fix cannot prove a return).
     */
    fun beyondArrival(distanceM: Double, accuracyM: Double, ageMs: Long, radiusM: Int): Boolean? {
        if (ageMs < 0 || ageMs > MAX_FIX_AGE_MS) return null
        if (accuracyM.isNaN() || accuracyM <= 0.0 || distanceM.isNaN() || distanceM < 0.0) return null
        return when {
            distanceM - accuracyM > radiusM -> true
            distanceM <= radiusM -> false
            else -> null
        }
    }

    /** Across zones: false if within any arrival radius, true only if clearly beyond all, else null. */
    fun combineBeyondArrival(perZone: List<Boolean?>): Boolean? = when {
        perZone.any { it == false } -> false
        perZone.isEmpty() || perZone.any { it == null } -> null
        else -> true
    }

    /**
     * INSIDE only if the whole accuracy circle is within the arrival radius, OUTSIDE only if
     * it is wholly beyond the outer (departure) boundary; everything else is UNKNOWN.
     */
    fun classify(distanceM: Double, accuracyM: Double, ageMs: Long, radiusM: Int, exitRadiusM: Int): Presence {
        if (ageMs < 0 || ageMs > MAX_FIX_AGE_MS) return Presence.UNKNOWN
        if (accuracyM.isNaN() || accuracyM <= 0.0 || distanceM.isNaN() || distanceM < 0.0) return Presence.UNKNOWN
        return when {
            distanceM + accuracyM <= radiusM -> Presence.INSIDE
            distanceM - accuracyM >= exitRadiusM -> Presence.OUTSIDE
            else -> Presence.UNKNOWN
        }
    }

    /**
     * Combines per-zone evidence: INSIDE if inside any zone (with those zones), OUTSIDE only
     * if clearly outside every zone, otherwise UNKNOWN.
     */
    fun combine(perZone: List<Triple<String, Long, Presence>>): Pair<Presence, Map<String, Long>> {
        val inside = perZone.filter { it.third == Presence.INSIDE }.associate { it.first to it.second }
        return when {
            inside.isNotEmpty() -> Presence.INSIDE to inside
            perZone.isNotEmpty() && perZone.all { it.third == Presence.OUTSIDE } -> Presence.OUTSIDE to emptyMap()
            else -> Presence.UNKNOWN to emptyMap()
        }
    }

    fun canRequest(now: Long, lastRequestAt: Long?, inFlight: Boolean, connectedNow: Boolean = false): Boolean =
        !inFlight && (lastRequestAt == null || now - lastRequestAt >=
            if (connectedNow) FIX_TIMEOUT_MS else FIX_COOLDOWN_MS)
}
