package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CentralFreshnessTest {
    private val pc = "98:59:7A:10:41:E9"
    private val mac = "68:5E:DD:55:7E:17"

    @Test
    fun `a central that subscribed is fresh until the service is re-added`() {
        val f = CentralFreshness()
        f.reset()
        assertTrue(f.mayNudge(mac))
        f.subscribed(mac)
        assertTrue(f.isFresh(mac))
        assertFalse(f.mayNudge(mac))
    }

    @Test
    fun `a re-add for one central leaves the others stale until they subscribe again`() {
        // 29 Nov 17:32: the Xiaomi re-added its service for the PC; the Mac dropped at that moment and kept its
        // cached handles. It must be nudged when it next connects.
        val f = CentralFreshness()
        f.reset()
        f.subscribed(mac)
        f.nudging(pc)
        assertFalse(f.isFresh(mac))
        assertTrue(f.mayNudge(mac))
        assertFalse(f.mayNudge(pc))   // just nudged
        f.subscribed(pc)              // the PC rediscovered and subscribed
        assertTrue(f.isFresh(pc))
    }

    @Test
    fun `each central is nudged at most once per re-add`() {
        val f = CentralFreshness()
        f.reset()
        f.nudging(mac)
        assertFalse(f.mayNudge(mac))  // still stale, but already nudged for this layout
        f.nudging(pc)                 // another re-add moves the handles again
        assertTrue(f.mayNudge(mac))
    }

    @Test
    fun `a central that leaves without subscribing is stale on its next link`() {
        // 1 Dec: other apps changed the Pixel's database overnight; the PC connected, never found our CCCD and left.
        val f = CentralFreshness()
        f.reset()
        f.connected(pc)
        f.subscribed(pc)
        assertFalse(f.disconnected(pc))   // a normal link: subscribed, then ended
        assertTrue(f.isFresh(pc))
        f.connected(pc)
        assertFalse(f.mayNudge(pc))       // still counted fresh on this link
        assertTrue(f.disconnected(pc))    // ended without a subscribe
        assertFalse(f.isFresh(pc))
        f.connected(pc)
        assertTrue(f.mayNudge(pc))
    }

    @Test
    fun `a central nudged earlier and fresh since may be nudged again`() {
        // 30 Nov 15:55 the Pixel nudged the PC after an app update and it subscribed. On 1 Dec it went stale through
        // other apps' changes; with no re-add since, the old nudge must not block a new one.
        val f = CentralFreshness()
        f.reset()
        f.connected(pc)
        f.nudging(pc)
        f.subscribed(pc)
        f.disconnected(pc)
        f.connected(pc)
        assertTrue(f.disconnected(pc))
        f.connected(pc)
        assertTrue(f.mayNudge(pc))
    }

    @Test
    fun `a nudged central that leaves unsubscribed again is not nudged again for the same layout`() {
        // 1 Dec 09:30: the nudge reached the PC as it was giving up; its next link must not re-add once more.
        val f = CentralFreshness()
        f.reset()
        f.connected(pc)
        f.nudging(pc)
        assertFalse(f.disconnected(pc))   // already stale
        f.connected(pc)
        assertFalse(f.mayNudge(pc))
        f.subscribed(pc)
        assertTrue(f.isFresh(pc))
    }

    @Test
    fun `a nudge that missed is repeated after more failed links`() {
        // 17 Dec: the PC kept failing every link to the Xiaomi from 13:20 to 14:24; one missed nudge must not end it.
        val f = CentralFreshness()
        f.reset()
        f.connected(pc)
        f.nudging(pc)
        f.disconnected(pc)                // the nudge's own link: missed
        repeat(CentralFreshness.RENUDGE_AFTER_SILENT_LINKS - 1) {
            f.connected(pc)
            assertFalse(f.mayNudge(pc))
            f.disconnected(pc)
        }
        f.connected(pc)
        assertTrue(f.mayNudge(pc))
        f.nudging(pc)
        assertFalse(f.mayNudge(pc))       // the count starts again
    }

    @Test
    fun `a subscribe clears the failed-link count`() {
        val f = CentralFreshness()
        f.reset()
        f.connected(pc)
        f.disconnected(pc)
        f.connected(pc)
        f.disconnected(pc)                // two failed links
        f.connected(pc)
        f.nudging(pc)
        f.subscribed(pc)                  // the nudge worked
        assertFalse(f.disconnected(pc))
        f.connected(pc)
        assertTrue(f.disconnected(pc))    // stale again later
        f.connected(pc)
        assertTrue(f.mayNudge(pc))        // a new staleness: nudged at once, as before
        f.nudging(pc)
        f.disconnected(pc)
        f.connected(pc)
        assertFalse(f.mayNudge(pc))       // one failed link since that nudge, not the two from before the subscribe
    }

    @Test
    fun `a disconnect without a connect changes nothing`() {
        val f = CentralFreshness()
        f.reset()
        assertFalse(f.disconnected(mac))
        f.subscribed(mac)
        f.reset()
        assertFalse(f.disconnected(mac))  // the server was reopened during the link: stale already
    }

    @Test
    fun `reopening the server forgets everything`() {
        val f = CentralFreshness()
        f.reset()
        f.subscribed(mac)
        f.nudging(pc)
        f.reset()
        assertTrue(f.mayNudge(mac) && f.mayNudge(pc))
        assertFalse(f.isFresh(mac))
    }
}
