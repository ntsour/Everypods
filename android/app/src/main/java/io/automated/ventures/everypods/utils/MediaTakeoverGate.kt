package io.automated.ventures.everypods.utils

/**
 * The cheap checks that decide whether a detected media start may request a takeover.
 *
 * A real PAUSED -> PLAYING transition of a local media session is enough evidence on its own, so
 * that path passes `musicActive = null` and the audio policy query is never made: it blocks until
 * the app's output has reached the speaker, which is exactly the delay the playback hold exists to
 * beat. Every other trigger passes the query and is rejected when no music is active.
 */
object MediaTakeoverGate {
    const val DUPLICATE_WINDOW_MS = 750L

    /**
     * The reason to skip this start, or null to go ahead. [musicActive] is evaluated lazily, only
     * after the other cheap rejections, and not at all when null (session evidence).
     */
    fun rejection(
        bluetoothSettling: Boolean,
        takeoverBlocked: Boolean,
        nowMs: Long,
        lastSelfActionAtMs: Long,
        selfActionIgnoreMs: Long,
        lastTakeoverRequestAtMs: Long?,
        musicActive: (() -> Boolean)?,
    ): String? = when {
        bluetoothSettling -> "Bluetooth just turned on"
        takeoverBlocked -> "relay or announcement active"
        nowMs - lastSelfActionAtMs < selfActionIgnoreMs -> "recent EveryPods playback action"
        musicActive != null && !musicActive() -> "no local music active"
        lastTakeoverRequestAtMs?.let { nowMs - it < DUPLICATE_WINDOW_MS } == true -> "duplicate start event"
        else -> null
    }
}
