package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Test

/** Times from calls on 25 Dec 2026, in ms after the AirPods connected. */
class CallRoutePolicyTest {
    private fun next(onFor: Long?, connected: Long) = CallRoutePolicy.next(onFor, connected)

    @Test
    fun `an app that keeps the speaker gets a message`() {
        assertEquals(CallRouteStep.WAIT, next(null, 3_900))
        assertEquals(CallRouteStep.TELL, next(null, 4_000))
    }

    @Test
    fun `Viber moves the sound itself after 3 s`() {
        assertEquals(CallRouteStep.WAIT, next(null, 2_900))
        assertEquals(CallRouteStep.WAIT, next(1_000, 4_000))
        assertEquals(CallRouteStep.DONE, next(2_000, 5_000))
    }

    @Test
    fun `Teams goes back to the earpiece after 0,7 s on the AirPods`() {
        assertEquals(CallRouteStep.WAIT, next(700, 1_900))
        assertEquals(CallRouteStep.WAIT, next(null, 2_000))
        assertEquals(CallRouteStep.TELL, next(null, 4_000))
    }

    @Test
    fun `picking the AirPods in the call app ends it`() {
        assertEquals(CallRouteStep.WAIT, next(0, 11_000))
        assertEquals(CallRouteStep.DONE, next(2_000, 13_000))
    }
}
