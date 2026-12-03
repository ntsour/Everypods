package io.automated.ventures.everypods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class MediaTakeoverGateTest {

    private fun gate(
        settling: Boolean = false,
        blocked: Boolean = false,
        now: Long = 10_000L,
        lastSelf: Long = 0L,
        lastRequest: Long? = null,
        musicActive: (() -> Boolean)? = null,
    ) = MediaTakeoverGate.rejection(settling, blocked, now, lastSelf, 800L, lastRequest, musicActive)

    @Test
    fun sessionEvidenceNeverEvaluatesMusicActive() {
        var asked = false
        assertNull(gate(musicActive = null))
        assertNull(gate(lastRequest = 9_000L, musicActive = null))
        assertFalse(asked)
        // Also when another rejection fires first.
        gate(settling = true, musicActive = { asked = true; true })
        assertFalse(asked)
    }

    @Test
    fun cheapRejectionsStillReject() {
        assertEquals("Bluetooth just turned on", gate(settling = true))
        assertEquals("relay or announcement active", gate(blocked = true))
        assertEquals("recent EveryPods playback action", gate(lastSelf = 9_500L))
        assertEquals("duplicate start event", gate(lastRequest = 9_500L))
        assertNull(gate(lastRequest = 9_250L))
    }

    @Test
    fun nonSessionPathRejectsWhenMusicInactive() {
        assertEquals("no local music active", gate(musicActive = { false }))
        assertNull(gate(musicActive = { true }))
    }

    @Test
    fun musicActiveIsCheckedBeforeDuplicate() {
        assertEquals("no local music active", gate(lastRequest = 9_900L, musicActive = { false }))
        assertEquals("duplicate start event", gate(lastRequest = 9_900L, musicActive = { true }))
    }
}
