package io.automated.ventures.everypods.bluetooth.hrm

import org.junit.Assert.*
import org.junit.Test

class HeartRateLossWatchTest {
    private var now = 1_000_000L
    private val watch = HeartRateLossWatch { now }

    @Test fun `a loss is reported once until readings are back`() {
        assertTrue(watch.outage())
        assertTrue(watch.due())
        assertFalse(watch.outage())
        assertFalse(watch.due())
        watch.reset()
        assertTrue(watch.outage())
        assertTrue(watch.due())
    }

    @Test fun `readings that came back in time need no warning`() {
        watch.outage()
        watch.reset()
        assertFalse(watch.due())
    }

    @Test fun `the alert names the reason`() {
        fun of(held: Boolean, worn: Boolean? = null, inCase: Boolean? = null, taken: Boolean = false) =
            HeartRateLossCause.of(held, worn, inCase, taken)
        assertEquals(HeartRateLossCause.TAKEN, of(held = false, worn = true, taken = true))
        assertEquals(HeartRateLossCause.IN_CASE, of(held = true, worn = false, inCase = true))
        assertEquals(HeartRateLossCause.OUT_OF_EARS, of(held = true, worn = false))
        assertEquals(HeartRateLossCause.NO_DATA, of(held = true, worn = true))
        assertEquals(HeartRateLossCause.NO_DATA, of(held = false))
    }

    @Test fun `sharing is broken when the transport fails or the receiver leaves`() {
        val sending = HeartRateSendingWatch()
        fun broken(ready: Boolean = true, retrying: Boolean = false, receivers: Int = 0,
                   method: HeartRateSharingMethod? = HeartRateSharingMethod.BLUETOOTH) =
            sending.broken(method, ready, retrying, receivers)
        assertFalse(broken())                                    // nobody has connected yet
        assertTrue(broken(ready = false, retrying = true))
        assertFalse(broken(ready = true, retrying = true))       // back, still being watched for stability
        assertFalse(broken(receivers = 1))
        assertTrue(broken(receivers = 0))
        assertFalse(broken(method = HeartRateSharingMethod.DIRCON))  // the user chose another method
        assertFalse(broken(method = null, ready = false, retrying = true))
    }

    @Test fun `no warning after the user released them, but an old release doesn't count`() {
        watch.released()
        now += HeartRateLossWatch.RELEASE_MS - 1
        assertFalse(watch.outage())
        assertFalse(watch.due())
        watch.reset()
        now += 1
        assertTrue(watch.outage())
    }
}
