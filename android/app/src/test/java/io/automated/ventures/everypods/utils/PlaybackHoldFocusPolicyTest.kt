package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackHoldFocusPolicyTest {
    private val grace = PlaybackHoldFocusPolicy.STARTUP_FOCUS_GRACE_MS

    @Test
    fun `a loss right after the grant is the app's own start, re-hold`() {
        // 23 Dec 2026: Pocket Casts asked for focus 250 ms after the hold's grant.
        assertEquals(FocusLossAction.REHOLD, PlaybackHoldFocusPolicy.onFocusLoss(250L, reholdUsed = false))
    }

    @Test
    fun `a second loss in the grace is the user`() {
        assertEquals(FocusLossAction.USER_TOOK_BACK, PlaybackHoldFocusPolicy.onFocusLoss(250L, reholdUsed = true))
    }

    @Test
    fun `a loss after the grace is the user`() {
        assertEquals(FocusLossAction.USER_TOOK_BACK, PlaybackHoldFocusPolicy.onFocusLoss(2_000L, reholdUsed = false))
    }

    @Test
    fun `the grace boundary is inclusive`() {
        assertEquals(FocusLossAction.REHOLD, PlaybackHoldFocusPolicy.onFocusLoss(grace, reholdUsed = false))
        assertEquals(FocusLossAction.USER_TOOK_BACK, PlaybackHoldFocusPolicy.onFocusLoss(grace + 1, reholdUsed = false))
    }
}
