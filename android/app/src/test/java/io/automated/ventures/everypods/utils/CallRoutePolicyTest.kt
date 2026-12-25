package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class CallRoutePolicyTest {
    private fun next(onAirPods: Boolean, connected: Long, asked: Long?) = CallRoutePolicy.next(onAirPods, connected, asked)

    @Test
    fun `the calling app gets time to move the sound itself`() {
        assertEquals(CallRouteStep.WAIT, next(false, 1_900, null))
        assertEquals(CallRouteStep.DONE, next(true, 700, null))
    }

    @Test
    fun `asks once, then tells the user`() {
        assertEquals(CallRouteStep.ASK, next(false, 2_000, null))
        // Viber on the Pixel, 25 Dec 2026: on the AirPods by itself after 3.0 s.
        assertEquals(CallRouteStep.WAIT, next(false, 3_000, 1_000))
        assertEquals(CallRouteStep.TELL, next(false, 4_000, 2_000))
    }

    @Test
    fun `picking the AirPods in the calling app ends it`() {
        // Xiaomi, 25 Dec 2026: picked by hand 11 s after they connected.
        assertEquals(CallRouteStep.DONE, next(true, 11_000, 9_000))
    }
}
