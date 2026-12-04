package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class CallMuteToggleTest {
    private val window = 2000L

    @Test
    fun insideEchoWindowUsesCommandedStateEvenIfNotificationDisagrees() {
        assertEquals(true, CallMuteToggle.previousState(1500L, 1000L, true, window, false, false))
        assertEquals(false, CallMuteToggle.previousState(1500L, 1000L, false, window, true, true))
    }

    @Test
    fun outsideEchoWindowUsesNotification() {
        assertEquals(false, CallMuteToggle.previousState(3000L, 1000L, true, window, false, true))
        assertEquals(true, CallMuteToggle.previousState(3500L, 1000L, false, window, true, false))
    }

    @Test
    fun missingNotificationFallsBackToOsMicState() {
        assertEquals(true, CallMuteToggle.previousState(10_000L, 1000L, true, window, null, true))
        assertEquals(false, CallMuteToggle.previousState(10_000L, 1000L, true, window, null, false))
    }

    @Test
    fun nullCommandedStateFallsBackEvenInsideWindow() {
        assertEquals(true, CallMuteToggle.previousState(1100L, 1000L, null, window, true, false))
        assertEquals(true, CallMuteToggle.previousState(1100L, 1000L, null, window, null, true))
    }
}
