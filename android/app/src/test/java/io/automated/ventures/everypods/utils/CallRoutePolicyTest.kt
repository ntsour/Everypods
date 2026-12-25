package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Test

class CallRoutePolicyTest {
    private fun next(onAirPods: Boolean, connected: Long, asked: Long?) = CallRoutePolicy.next(onAirPods, connected, asked)

    @Test
    fun `the calling app gets time to move the sound itself`() {
        assertEquals(CallRouteStep.WAIT, next(false, 1_400, null))
        assertEquals(CallRouteStep.DONE, next(true, 700, null))
    }

    @Test
    fun `asks once, then tells the user`() {
        assertEquals(CallRouteStep.ASK, next(false, 1_500, null))
        assertEquals(CallRouteStep.WAIT, next(false, 2_250, 750))
        assertEquals(CallRouteStep.TELL, next(false, 2_500, 1_000))
    }

    @Test
    fun `picking the AirPods in the calling app ends it`() {
        // Xiaomi, 25 Dec 2026: picked by hand 11 s after they connected.
        assertEquals(CallRouteStep.DONE, next(true, 11_000, 9_000))
    }
}
