package io.automated.ventures.everypods.utils

/**
 * What the AirPods' own adverts last said about being used by a device other than this phone. An EveryPods peer that
 * can't be reached can't say it holds them, but the AirPods still advertise it.
 */
class HeadsetUseEvidence {
    private var observedAtMs = 0L
    private var inUse = false

    /**
     * A verified advert from the user's AirPods. [linkedHere]: this phone has a link to them, so the advert may
     * describe this phone and says nothing about another device.
     */
    @Synchronized fun observe(connectionState: String, worn: Boolean, observedAtMs: Long, linkedHere: Boolean) {
        if (observedAtMs < this.observedAtMs) return
        this.observedAtMs = observedAtMs
        inUse = !linkedHere && mayBeInUse(connectionState, worn)
    }

    /** This phone linked to the AirPods: what they advertised before is over. */
    @Synchronized fun clear() { inUse = false }

    /** Kept for a while after the last advert: adverts pause, and a pause doesn't mean the other device let go. */
    @Synchronized fun mayBeInUse(nowMs: Long): Boolean = inUse && nowMs - observedAtMs in 0..MAX_AGE_MS

    companion object {
        const val MAX_AGE_MS = 60_000L
        private val PLAYING = setOf("Music", "Call", "Ringing", "Hanging Up")

        /**
         * Playing or in a call, or worn without saying that no device is connected. "Idle" in the case is not use:
         * AirPods taken out near two devices may connect to the other one first.
         */
        fun mayBeInUse(connectionState: String, worn: Boolean): Boolean =
            connectionState in PLAYING || (worn && connectionState != "Disconnected")
    }
}
