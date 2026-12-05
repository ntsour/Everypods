package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerBondLossTrackerTest {
    private val mac = "68:5E:DD:55:7E:17"

    @Test fun `reports once after three unbonded connects in the window`() {
        val tracker = PeerBondLossTracker()
        assertFalse(tracker.unbondedConnect(mac, 0L))
        assertFalse(tracker.unbondedConnect(mac, 65_000L))
        assertTrue(tracker.unbondedConnect(mac, 130_000L))
        assertTrue(tracker.isReported(mac))
        assertFalse(tracker.unbondedConnect(mac, 195_000L))
    }

    @Test fun `sparse connects outside the window are not a loop`() {
        val tracker = PeerBondLossTracker()
        assertFalse(tracker.unbondedConnect(mac, 0L))
        assertFalse(tracker.unbondedConnect(mac, 16 * 60_000L))
        assertFalse(tracker.unbondedConnect(mac, 32 * 60_000L))
    }

    @Test fun `bonding again clears the report and starts over`() {
        val tracker = PeerBondLossTracker()
        repeat(3) { tracker.unbondedConnect(mac, it * 1_000L) }
        assertTrue(tracker.bonded(mac.lowercase()))
        assertFalse(tracker.isReported(mac))
        assertFalse(tracker.bonded(mac))
        assertFalse(tracker.unbondedConnect(mac, 10_000L))
    }

    @Test fun `peers are tracked separately`() {
        val tracker = PeerBondLossTracker()
        repeat(2) { tracker.unbondedConnect(mac, it * 1_000L) }
        assertFalse(tracker.unbondedConnect("30:E0:44:86:61:2C", 3_000L))
        assertTrue(tracker.unbondedConnect(mac, 4_000L))
    }
}
