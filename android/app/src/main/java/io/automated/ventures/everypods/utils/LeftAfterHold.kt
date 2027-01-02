package io.automated.ventures.everypods.utils

/** What to do after the AirPods connected for playback and left again within seconds (docs/dev/playback-hold.md). */
object LeftAfterHold {
    enum class Step { WAIT, RESUME, TELL, STOP }

    /** Back for this long: they stay. The other device took them back after 0.15 to 0.4 s (2 January 2027). */
    const val STAYS_MS = 1_000L
    const val TELL_AFTER_MS = 5_000L
    /** A connect that is still running delays the pop-up at most until here. */
    const val TELL_AT_LATEST_MS = 12_000L
    /** Later than this, media that starts by itself would surprise. */
    const val GIVE_UP_MS = 20_000L

    /** [hereForMs]: how long the audio has been connected here, null = it isn't. [told]: the pop-up was shown. */
    fun next(elapsedMs: Long, hereForMs: Long?, connecting: Boolean, told: Boolean): Step = when {
        hereForMs != null -> if (hereForMs >= STAYS_MS) Step.RESUME else Step.WAIT
        told -> if (elapsedMs >= GIVE_UP_MS) Step.STOP else Step.WAIT
        elapsedMs >= TELL_AT_LATEST_MS || (elapsedMs >= TELL_AFTER_MS && !connecting) -> Step.TELL
        else -> Step.WAIT
    }
}
