package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PeerWearEvidenceTest {
    private val pixel = "30:E0:44:86:61:2C"
    private val mac = "68:5E:DD:55:7E:17"
    private val fresh = 60_000L
    private val t = 10_000_000L

    @Test
    fun `a recent report counts from any peer`() {
        assertTrue(PeerWearEvidence.budWorn(t, t - 5_000, true, mac, emptyList(), fresh))
    }

    @Test
    fun `the holder's report counts while it still holds the AirPods`() {
        // 29 Nov 17:39: the Pixel's last report was 2.5 min old and it still held the AirPods.
        assertTrue(PeerWearEvidence.budWorn(t, t - 150_000, true, pixel, listOf(pixel), fresh))
        assertTrue(PeerWearEvidence.budWorn(t, t - 150_000, true, pixel.lowercase(), listOf(pixel), fresh))
    }

    @Test
    fun `an old report from a peer that no longer holds them does not count`() {
        assertFalse(PeerWearEvidence.budWorn(t, t - 150_000, true, pixel, listOf(mac), fresh))
        assertFalse(PeerWearEvidence.budWorn(t, t - fresh, true, pixel, emptyList(), fresh))
    }

    @Test
    fun `out of the ear or no report never counts`() {
        assertFalse(PeerWearEvidence.budWorn(t, t - 1_000, false, pixel, listOf(pixel), fresh))
        assertFalse(PeerWearEvidence.budWorn(t, 0L, true, pixel, listOf(pixel), fresh))
        assertFalse(PeerWearEvidence.budWorn(t, t - 150_000, true, null, listOf(pixel), fresh))
    }
}
