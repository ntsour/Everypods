package io.automated.ventures.everypods.utils

/**
 * Remembers whether EveryPods muted the system microphone, so that a call that ends muted does not
 * leave it muted for the next call or recording. A mute that something else set is left alone.
 */
class OwnMicMute {
    enum class Decision { NOTHING, WAIT, UNMUTE }

    private var owned = false

    /** EveryPods is about to set the microphone mute. [alreadyMuted] is the system state before that. */
    @Synchronized
    fun onSet(muted: Boolean, alreadyMuted: Boolean) {
        if (!muted) owned = false
        else if (!alreadyMuted) owned = true
    }

    @Synchronized
    fun isOwned(): Boolean = owned

    /**
     * A call seems to have ended. WAIT while any call is still going on: unmuting then would open the
     * microphone to the other party. UNMUTE and NOTHING give the ownership up.
     */
    @Synchronized
    fun onCallEnded(stillInCall: Boolean, micMuted: Boolean): Decision {
        if (!owned) return Decision.NOTHING
        if (stillInCall) return Decision.WAIT
        owned = false
        return if (micMuted) Decision.UNMUTE else Decision.NOTHING
    }
}
