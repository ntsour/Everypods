package io.automated.ventures.everypods.utils

object CallMuteResync {
    enum class Decision { DONE, RESEND, GIVE_UP }

    /**
     * Decides whether the VoIP app's mute UI still needs a nudge after our own toggle.
     * Teams sometimes settles on the opposite state or ignores the action entirely.
     */
    fun decide(
        commandedMuted: Boolean,
        isLatestToggle: Boolean,
        appNotifMuted: Boolean?,
        osMicMuted: Boolean,
        attempt: Int,
        maxAttempts: Int,
    ): Decision = when {
        !isLatestToggle -> Decision.DONE
        osMicMuted != commandedMuted -> Decision.DONE
        appNotifMuted == null -> Decision.DONE
        appNotifMuted == commandedMuted -> Decision.DONE
        attempt >= maxAttempts -> Decision.GIVE_UP
        else -> Decision.RESEND
    }
}
