package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassicOnlyMacBondTest {
    private val mac = "68:5E:DD:55:7E:17"
    private val name = "MacBook Air de nikos"

    @Test fun `a bonded classic-only Mac is flagged`() {
        assertTrue(ClassicOnlyMacBond.isClassicOnly(true, name, true, PeerBondType.CLASSIC))
    }

    @Test fun `a dual-mode or LE bond is healthy`() {
        assertFalse(ClassicOnlyMacBond.isClassicOnly(true, name, true, PeerBondType.DUAL))
        assertFalse(ClassicOnlyMacBond.isClassicOnly(true, name, true, PeerBondType.LE))
    }

    @Test fun `an unknown type is not guessed at`() {
        assertFalse(ClassicOnlyMacBond.isClassicOnly(true, name, true, PeerBondType.UNKNOWN))
    }

    @Test fun `an unbonded device is not flagged (that is the lost-bond path)`() {
        assertFalse(ClassicOnlyMacBond.isClassicOnly(true, name, false, PeerBondType.CLASSIC))
    }

    @Test fun `only computers whose name looks like a Mac are flagged`() {
        assertFalse(ClassicOnlyMacBond.isClassicOnly(true, "DESKTOP-4F2K9", true, PeerBondType.CLASSIC))
        assertFalse(ClassicOnlyMacBond.isClassicOnly(true, null, true, PeerBondType.CLASSIC))
        assertFalse(ClassicOnlyMacBond.isClassicOnly(false, name, true, PeerBondType.CLASSIC))
        assertTrue(ClassicOnlyMacBond.isClassicOnly(true, "iMac", true, PeerBondType.CLASSIC))
        assertTrue(ClassicOnlyMacBond.isClassicOnly(true, "Mac mini", true, PeerBondType.CLASSIC))
    }

    @Test fun `a change is reported once and the warning clears when the type becomes dual`() {
        val tracker = ClassicOnlyBondTracker()
        assertTrue(tracker.update(mac, true, 0L).changed)
        assertTrue(tracker.isClassicOnly(mac.lowercase()))
        assertFalse(tracker.update(mac, true, 1_000L).changed)
        val cleared = tracker.update(mac, false, 2_000L)
        assertTrue(cleared.changed)
        assertFalse(cleared.classicOnly)
        assertFalse(tracker.isClassicOnly(mac))
        assertFalse(tracker.update(mac, false, 3_000L).changed)
    }

    @Test fun `notifies once a day per Mac`() {
        val tracker = ClassicOnlyBondTracker(notifyIntervalMs = 1_000L)
        assertTrue(tracker.update(mac, true, 0L).notify)
        assertFalse(tracker.update(mac, true, 999L).notify)
        assertTrue(tracker.update(mac, true, 1_000L).notify)
        assertFalse(tracker.update(mac, false, 1_500L).notify)
        assertFalse(tracker.update("AA:BB:CC:DD:EE:FF", false, 0L).notify)
        assertEquals(true, tracker.update("AA:BB:CC:DD:EE:FF", true, 0L).notify)
    }

    @Test fun `forgetting a removed peer starts over`() {
        val tracker = ClassicOnlyBondTracker()
        tracker.update(mac, true, 0L)
        tracker.forget(mac)
        assertFalse(tracker.isClassicOnly(mac))
        assertTrue(tracker.update(mac, true, 1L).notify)
    }
}
