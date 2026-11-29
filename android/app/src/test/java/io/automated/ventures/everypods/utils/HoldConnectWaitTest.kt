package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldConnectWaitTest {
    private val start = 1_000_000L
    private val budget = 10_000L

    @Test
    fun `fails at the normal timeout when Android is not connecting`() {
        assertNull(HoldConnectWait.extraWait(start + budget, start, profileConnecting = false))
    }

    @Test
    fun `waits for a connect still in progress, up to the cap`() {
        // 29 Nov: the first connect took 21.5 s; the hold gave up at 10 s.
        assertEquals(15_000L, HoldConnectWait.extraWait(start + budget, start, profileConnecting = true))
        assertEquals(1L, HoldConnectWait.extraWait(start + HoldConnectWait.CONNECTING_CAP_MS - 1, start, true))
        assertNull(HoldConnectWait.extraWait(start + HoldConnectWait.CONNECTING_CAP_MS, start, true))
    }

    @Test
    fun `a profile disconnect only ends an attempt past its normal budget`() {
        assertFalse(HoldConnectWait.failedSlowConnect(start + 4_000L, start, budget))  // the normal timer handles it
        assertTrue(HoldConnectWait.failedSlowConnect(start + budget, start, budget))
        assertTrue(HoldConnectWait.failedSlowConnect(start + 21_500L, start, budget))
    }
}
