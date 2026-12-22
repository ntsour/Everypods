package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The signal sequences are the ones a Pixel 10 (Android 17) reported on 22 Dec 2026. */
class CallTakeoverRulesTest {
    private fun answers(vararg steps: LocalCallSignals): List<Boolean> {
        val latch = VoipAnswerLatch()
        return steps.map(latch::answered)
    }

    @Test fun `a phone call takes and keeps the AirPods from the ring`() {
        val ring = LocalCallSignals(ringing = true, telecomInCall = true)
        assertTrue(CallTakeoverRules.phoneRinging(ring))
        assertTrue(CallTakeoverRules.keepsAirPods(ring))
        val answered = LocalCallSignals(offHook = true, telecomInCall = true)
        assertTrue(CallTakeoverRules.keepsAirPods(answered))
        assertEquals(listOf(false, false), answers(ring, answered))
    }

    @Test fun `a WhatsApp ring neither takes nor keeps, its answer does both once`() {
        val ring = LocalCallSignals(ringing = true, telephonyCallIsVoip = true, telecomInCall = true)
        val ringNotified = ring.copy(voipNotificationRinging = true)
        listOf(ring, ringNotified).forEach {
            assertFalse(CallTakeoverRules.phoneRinging(it))
            assertFalse(CallTakeoverRules.keepsAirPods(it))
        }
        val offHook = LocalCallSignals(offHook = true, telephonyCallIsVoip = true, telecomInCall = true, voipNotificationRinging = true)
        val active = offHook.copy(voipNotificationRinging = false, voipNotificationActive = true, communicationMode = true)
        assertTrue(CallTakeoverRules.keepsAirPods(offHook))
        assertEquals(listOf(false, false, true, false, false), answers(ring, ringNotified, offHook, active, LocalCallSignals()))
    }

    @Test fun `a Viber call never reaches telephony and is answered by audio mode`() {
        val ring = LocalCallSignals(voipNotificationRinging = true)
        assertFalse(CallTakeoverRules.keepsAirPods(ring))
        val answered = LocalCallSignals(communicationMode = true)
        assertTrue(CallTakeoverRules.keepsAirPods(answered))
        assertEquals(listOf(false, false, true, false, false, false),
            answers(ring, LocalCallSignals(), answered, answered.copy(voipNotificationActive = true), answered, LocalCallSignals()))
    }

    @Test fun `a Teams call is answered by its notification`() {
        val ring = LocalCallSignals(voipNotificationRinging = true)
        val active = LocalCallSignals(voipNotificationActive = true)
        assertEquals(listOf(false, false, true, false), answers(ring, LocalCallSignals(), active, active.copy(communicationMode = true)))
    }

    @Test fun `an audio mode that opens before the ring is over waits for the answer`() {
        val early = LocalCallSignals(voipNotificationRinging = true, communicationMode = true)
        assertEquals(listOf(false, true), answers(early, early.copy(voipNotificationRinging = false)))
    }

    @Test fun `each call is answered once`() {
        val call = LocalCallSignals(communicationMode = true)
        assertEquals(listOf(true, false, false, true), answers(call, call, LocalCallSignals(), call))
    }

    @Test fun `a phone call in progress is kept while a VoIP call rings`() {
        assertTrue(CallTakeoverRules.keepsAirPods(LocalCallSignals(offHook = true, telecomInCall = true, voipNotificationRinging = true)))
    }
}
