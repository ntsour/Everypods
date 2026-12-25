package io.automated.ventures.everypods.utils

/** What happened that may deserve a pop-up. See docs/dev/popups.md. */
enum class PopupEvent {
    /** The case was opened near the phone. */
    CASE_OPENED,
    /** The AirPods connected without a takeover, for example after the case was opened. */
    CONNECTED,
    /** A bud went in while the AirPods were already connected. */
    WORN,
    /** A takeover brought the AirPods to this phone. */
    HANDOVER_HERE,
    /** Another device took the AirPods. */
    MOVED_AWAY,
}

enum class PopupSurface { NONE, ISLAND, SHEET }

/**
 * Decides which pop-up an event shows: the bottom sheet when the case is opened, the island when the
 * AirPods connect or move. During a call only the handover progress shows, away from the call buttons.
 */
object PopupPolicy {
    /** The lid signal can flicker, so the sheet shows at most this often. */
    const val SHEET_REPEAT_MS = 30_000L
    /** Connecting and putting the AirPods in are usually one action: one pop-up. */
    const val SAME_ACTION_MS = 10_000L
    /** A link that comes back within this time, with the case not opened in between, is a brief drop. */
    const val BRIEF_DROP_MS = 30_000L

    /** One video can start several times (three within 5 s on 25 Dec 2026): one pop-up. */
    const val COMPUTER_CALL_REPEAT_MS = 30_000L

    /** Taken off this long ago, a bud no longer tells that an opening is for putting it away. */
    const val PUT_AWAY_MS = 10 * 60_000L

    data class State(
        val islandOn: Boolean,
        val sheetOn: Boolean,
        /** A phone or VoIP call rings or is active. */
        val inCall: Boolean = false,
        val sheetOpen: Boolean = false,
        /** Time since the sheet last opened; null = not yet. */
        val sinceSheetMs: Long? = null,
        /** Time since any pop-up last opened; null = not yet. */
        val sincePopupMs: Long? = null,
    )

    fun surface(event: PopupEvent, state: State): PopupSurface {
        if (state.inCall) return PopupSurface.NONE
        val island = if (state.islandOn) PopupSurface.ISLAND else PopupSurface.NONE
        return when (event) {
            PopupEvent.CASE_OPENED ->
                if (state.sheetOn && !within(state.sinceSheetMs, SHEET_REPEAT_MS)) PopupSurface.SHEET
                else PopupSurface.NONE
            PopupEvent.CONNECTED, PopupEvent.WORN ->
                if (state.sheetOpen || within(state.sincePopupMs, SAME_ACTION_MS)) PopupSurface.NONE else island
            PopupEvent.HANDOVER_HERE -> preferred(state.islandOn, state.sheetOn)
            PopupEvent.MOVED_AWAY -> island
        }
    }

    /**
     * Where the progress of a handover goes. In a call either setting is enough and the side follows the call
     * buttons: a ring on an unlocked phone has them in the banner at the top; on the lock screen and in the
     * call screen they are at the bottom.
     */
    fun progressSurface(
        islandOn: Boolean, sheetOn: Boolean, inCall: Boolean, ringing: Boolean, locked: Boolean,
    ): PopupSurface = when {
        !islandOn && !sheetOn -> PopupSurface.NONE
        !inCall -> preferred(islandOn, sheetOn)
        ringing && !locked -> PopupSurface.SHEET
        else -> PopupSurface.ISLAND
    }

    /**
     * Playback started here while a computer keeps the AirPods for its call. Either setting is enough. With the
     * phone locked or in a call of its own it stays a notification.
     */
    fun computerCallSurface(
        islandOn: Boolean, sheetOn: Boolean, inCall: Boolean, locked: Boolean, sinceShownMs: Long?,
    ): PopupSurface = when {
        !islandOn && !sheetOn -> PopupSurface.NONE
        inCall || locked || within(sinceShownMs, COMPUTER_CALL_REPEAT_MS) -> PopupSurface.NONE
        else -> PopupSurface.ISLAND
    }

    /**
     * The audio mode follows an answer late (25 Dec 2026: 0.3 s after the phone state), so an answered phone call
     * ends the ring even while the mode still says ringtone. A second call that rings sets [ringFlag] again.
     */
    fun isRinging(ringFlag: Boolean, offHook: Boolean, ringtoneMode: Boolean): Boolean =
        ringFlag || (ringtoneMode && !offHook)

    fun isAnswered(ringing: Boolean, offHook: Boolean, callMode: Boolean): Boolean =
        !ringing && (offHook || callMode)

    fun isBriefDrop(nowMs: Long, disconnectedAtMs: Long, caseOpenedAtMs: Long): Boolean =
        disconnectedAtMs > 0L && nowMs - disconnectedAtMs < BRIEF_DROP_MS && caseOpenedAtMs < disconnectedAtMs

    /**
     * The empty case sends nothing, so putting the first bud back reads as "lid opened". The AirPods were inside
     * only if none was worn since the lid last closed (23 Dec 2026: the sheet showed on putting them away).
     * All times are elapsed realtime, 0 = never.
     */
    fun isPuttingAway(nowMs: Long, lastWornAtMs: Long, lidClosedAtMs: Long): Boolean =
        lastWornAtMs > lidClosedAtMs && nowMs - lastWornAtMs < PUT_AWAY_MS

    private fun preferred(islandOn: Boolean, sheetOn: Boolean) = when {
        islandOn -> PopupSurface.ISLAND
        sheetOn -> PopupSurface.SHEET
        else -> PopupSurface.NONE
    }

    private fun within(sinceMs: Long?, windowMs: Long) = sinceMs != null && sinceMs < windowMs
}
