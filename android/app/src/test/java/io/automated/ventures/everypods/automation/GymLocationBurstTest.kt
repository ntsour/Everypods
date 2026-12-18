/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.automation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GymLocationBurstTest {
    private fun skip(enabled: Boolean = true, located: Boolean = true, perms: Boolean = true,
                     presence: Presence = Presence.OUTSIDE, visit: Boolean = false, active: Boolean = false) =
        GymLocationBurst.skipReason(enabled, located, perms, presence, visit, active)

    @Test fun startsOnlyWhenEnabledPermittedNotArrivedAndIdle() {
        assertNull(skip())
        assertNull(skip(presence = Presence.UNKNOWN))
        assertEquals("rule_off", skip(enabled = false))
        assertEquals("rule_off", skip(located = false))
        assertEquals("permission", skip(perms = false))
        assertEquals("already_inside", skip(presence = Presence.INSIDE, visit = true))
        assertEquals("already_active", skip(active = true))
        // INSIDE without a visit is not an arrival yet.
        assertNull(skip(presence = Presence.INSIDE, visit = false))
    }

    @Test fun onlyInsideReadingsAreDispatched() {
        assertTrue(GymLocationBurst.shouldDispatch(GymPresenceFix.Reading(Presence.INSIDE)))
        assertFalse(GymLocationBurst.shouldDispatch(GymPresenceFix.Reading(Presence.OUTSIDE)))
        assertFalse(GymLocationBurst.shouldDispatch(GymPresenceFix.Reading(Presence.UNKNOWN)))
    }

    @Test fun approachRadiusIsAtLeast1500AndClearsTheExitFence() {
        assertEquals(1500, GymZone(radiusMeters = 100).approachRadiusMeters)
        assertEquals(1500, GymZone(radiusMeters = 300).approachRadiusMeters)
        assertEquals(2500, GymAutomationRule.approachRadius(2000))
        val z = GymZone(radiusMeters = 300)
        assertTrue(z.approachRadiusMeters > z.exitRadiusMeters)
    }
}
