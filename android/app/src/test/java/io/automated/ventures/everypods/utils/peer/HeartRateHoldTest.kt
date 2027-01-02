package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.*
import org.junit.Test

class HeartRateHoldTest {
    private var now = 1_000_000L
    private val hold = HeartRateHold { now }
    private val mac = "AA:BB:CC:00:00:01"
    private val pc = "AA:BB:CC:00:00:02"

    @Test fun `release lets only that device through, for a short time`() {
        assertTrue(hold.protectsFrom(mac))
        hold.release(mac.lowercase())
        assertFalse(hold.protectsFrom(mac))
        assertTrue(hold.protectsFrom(pc))
        now += HeartRateHold.RELEASE_MS
        assertTrue(hold.protectsFrom(mac))
    }

    @Test fun `a device that keeps asking is shown once a minute, and later after ignore`() {
        assertTrue(hold.shouldAsk(mac))
        now += HeartRateHold.ASK_AGAIN_MS - 1
        assertFalse(hold.shouldAsk(mac))
        assertTrue(hold.shouldAsk(pc))
        now += 1
        assertTrue(hold.shouldAsk(mac))
        hold.ignore(mac)
        now += HeartRateHold.ASK_AGAIN_MS
        assertFalse(hold.shouldAsk(mac))
        now += HeartRateHold.IGNORE_MS
        assertTrue(hold.shouldAsk(mac))
    }

    @Test fun `a new sharing session starts fresh`() {
        hold.release(mac)
        hold.ignore(pc)
        hold.clear()
        assertTrue(hold.protectsFrom(mac))
        assertTrue(hold.shouldAsk(pc))
    }

    @Test fun `each device hears about a change once, and again after a new link`() {
        val sent = mutableListOf<Pair<String, Boolean>>()
        val notice = HeartRateHoldNotice { peer, active -> sent += peer to active }
        notice.update(setOf(mac, pc)) { false }
        assertEquals(emptyList<Pair<String, Boolean>>(), sent)
        notice.update(setOf(mac, pc)) { true }
        notice.update(setOf(mac, pc)) { true }
        assertEquals(listOf(mac to true, pc to true), sent)
        notice.update(setOf(mac, pc)) { it != mac }  // released to the Mac only
        assertEquals(mac to false, sent.last())
        notice.linkChanged(pc.lowercase())
        notice.update(setOf(mac, pc)) { it != mac }
        assertEquals(listOf(mac to true, pc to true, mac to false, pc to true), sent)
    }
}
