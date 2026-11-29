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
