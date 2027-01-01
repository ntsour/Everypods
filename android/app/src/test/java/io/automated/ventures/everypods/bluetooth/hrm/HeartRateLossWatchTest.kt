package io.automated.ventures.everypods.bluetooth.hrm

import org.junit.Assert.*
import org.junit.Test

class HeartRateLossWatchTest {
    private var now = 1_000_000L
    private val watch = HeartRateLossWatch { now }

    @Test fun `a loss is reported once until readings are back`() {
        assertTrue(watch.outage())
        assertTrue(watch.due(held = false, worn = null))
        assertFalse(watch.outage())
        assertFalse(watch.due(held = false, worn = null))
        watch.reset()
        assertTrue(watch.outage())
        assertTrue(watch.due(held = false, worn = null))
    }

    @Test fun `readings that came back in time need no warning`() {
        watch.outage()
        watch.reset()
        assertFalse(watch.due(held = true, worn = true))
    }

    @Test fun `AirPods out of the ears are no surprise, losing them afterwards is`() {
        watch.outage()
        assertFalse(watch.due(held = true, worn = false))
        assertTrue(watch.outage())
        assertTrue(watch.due(held = false, worn = false))
    }

    @Test fun `no warning after the user released them, but an old release doesn't count`() {
        watch.released()
        now += HeartRateLossWatch.RELEASE_MS - 1
        assertFalse(watch.outage())
        assertFalse(watch.due(held = false, worn = null))
        watch.reset()
        now += 1
        assertTrue(watch.outage())
    }
}
