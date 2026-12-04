package io.automated.ventures.everypods.utils

object CallMuteToggle {
    /**
     * Mute state a stem press should flip from. Teams' notification lags and flaps
     * mute/unmute for a while after our own toggle, so inside [echoWindowMs] of the
     * last self toggle we trust what we last commanded over the stale notification.
     */
    fun previousState(
        nowMs: Long,
        lastSelfToggleAtMs: Long,
        lastCommandedMuted: Boolean?,
        echoWindowMs: Long,
        appNotifMuted: Boolean?,
        osMicMuted: Boolean,
    ): Boolean {
        if (lastCommandedMuted != null && nowMs - lastSelfToggleAtMs < echoWindowMs) {
            return lastCommandedMuted
        }
        return appNotifMuted ?: osMicMuted
    }
}
