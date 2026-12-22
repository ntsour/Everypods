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

    @Test fun `Viber opening the call audio mode before its ring is notified is not an answer`() {
        // Pixel 10, 20:24:42.362 to 20:24:51.837.
        val gate = CommunicationModeGate()
        gate.update(open = true, ringing = false, now = 0)
        assertFalse(gate.isCall(0))
        assertEquals(CommunicationModeGate.SETTLE_MS, gate.msUntilTrusted(0))
        gate.update(open = true, ringing = true, now = 1_322)
        assertFalse(gate.isCall(1_322))
        assertEquals(null, gate.msUntilTrusted(1_322))
        gate.update(open = false, ringing = true, now = 1_327)
        gate.update(open = false, ringing = false, now = 9_475)
        assertFalse(gate.isCall(20_000))
    }

    @Test fun `the audio mode opening right after the ring ends is an answer at once`() {
        val gate = CommunicationModeGate()
        gate.update(open = false, ringing = true, now = 0)
        gate.update(open = false, ringing = false, now = 5_000)
        gate.update(open = true, ringing = false, now = 5_250)
        assertTrue(gate.isCall(5_250))
        // Another call ringing does not end this one.
        gate.update(open = true, ringing = true, now = 60_000)
        assertTrue(gate.isCall(60_000))
        gate.update(open = false, ringing = false, now = 70_000)
        assertFalse(gate.isCall(70_000))
    }

    @Test fun `a call started here counts once the audio mode has settled`() {
        val gate = CommunicationModeGate()
        gate.update(open = true, ringing = false, now = 0)
        assertFalse(gate.isCall(2_999))
        gate.update(open = true, ringing = false, now = 3_000)
        assertTrue(gate.isCall(3_000))
    }

    @Test fun `a ring that ends with the audio mode still open must settle first`() {
        val gate = CommunicationModeGate()
        gate.update(open = true, ringing = true, now = 0)
        gate.update(open = true, ringing = false, now = 10_000)
        assertFalse(gate.isCall(10_000))
        assertTrue(gate.isCall(13_000))
    }

    @Test fun `each call is answered once`() {
        val call = LocalCallSignals(communicationMode = true)
        assertEquals(listOf(true, false, false, true), answers(call, call, LocalCallSignals(), call))
    }

    @Test fun `a phone call in progress is kept while a VoIP call rings`() {
        assertTrue(CallTakeoverRules.keepsAirPods(LocalCallSignals(offHook = true, telecomInCall = true, voipNotificationRinging = true)))
    }
}
