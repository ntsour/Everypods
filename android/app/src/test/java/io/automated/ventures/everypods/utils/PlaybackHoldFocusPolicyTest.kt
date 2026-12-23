package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackHoldFocusPolicyTest {
    private val max = PlaybackHoldFocusPolicy.MAX_REHOLDS

    @Test
    fun `the app's own start right after the grant re-holds`() {
        // 23 Dec 2026: Pocket Casts asked for focus 250 ms after the hold's grant.
        assertEquals(FocusLossAction.REHOLD, PlaybackHoldFocusPolicy.onFocusLoss(HoldPhase.REQUESTING_RELEASE, 0))
    }

    @Test
    fun `pressing play again while the AirPods connect keeps holding`() {
        // 23 Dec 2026: play pressed 7.8 s into the hold went to the speaker.
        for (phase in listOf(HoldPhase.REQUESTING_RELEASE, HoldPhase.CONNECTING, HoldPhase.ROUTING)) {
            assertEquals(FocusLossAction.REHOLD, PlaybackHoldFocusPolicy.onFocusLoss(phase, 1))
        }
    }

    @Test
    fun `after the hold failed play goes to the phone`() {
        assertEquals(FocusLossAction.USER_TOOK_BACK, PlaybackHoldFocusPolicy.onFocusLoss(HoldPhase.FAILED, 0))
    }

    @Test
    fun `once connected a focus loss is not re-held`() {
        assertEquals(FocusLossAction.USER_TOOK_BACK, PlaybackHoldFocusPolicy.onFocusLoss(HoldPhase.CONNECTED, 0))
    }

    @Test
    fun `re-holds are capped`() {
        assertEquals(FocusLossAction.REHOLD, PlaybackHoldFocusPolicy.onFocusLoss(HoldPhase.CONNECTING, max - 1))
        assertEquals(FocusLossAction.USER_TOOK_BACK, PlaybackHoldFocusPolicy.onFocusLoss(HoldPhase.CONNECTING, max))
    }

    @Test
    fun `unknown phase still re-holds while active`() {
        assertEquals(FocusLossAction.REHOLD, PlaybackHoldFocusPolicy.onFocusLoss(null, 0))
    }
}
