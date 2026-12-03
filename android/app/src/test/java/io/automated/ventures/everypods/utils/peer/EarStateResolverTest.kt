package io.automated.ventures.everypods.utils.peer

import io.automated.ventures.everypods.utils.peer.EarStateResolver.Observation
import io.automated.ventures.everypods.utils.peer.EarStateResolver.Source
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EarStateResolverTest {
    private val pj = "30:E0:44:86:61:2C"
    private val other = "68:5E:DD:55:7E:17"
    private val bleFresh = 10_000L
    private val peerFresh = 60_000L
    private val now = 10_000_000L

    private fun obs(left: Boolean, right: Boolean, ageMs: Long, charging: Boolean = false) =
        Observation(left, right, charging, charging, now - ageMs)

    private fun resolve(
        aacp: Observation? = null,
        ble: Observation? = null,
        peers: Map<String, Observation> = emptyMap(),
        holders: Collection<String> = emptyList(),
    ) = EarStateResolver.resolve(aacp, ble, peers, holders, now, bleFresh, peerFresh)

    @Test
    fun `3 Dec - holder says both in ear while local advert says both out`() {
        val r = resolve(
            ble = obs(false, false, 3_000),
            peers = mapOf(pj to obs(true, true, 2_400)),
            holders = listOf(pj),
        )
        assertEquals(true, r.worn)
        assertEquals(Source.HOLDER_PEER, r.source)
        assertEquals(2_400L, r.ageMs)
    }

    @Test
    fun `holder report older than the peer window wins while it holds`() {
        val r = resolve(
            ble = obs(false, false, 1_000),
            peers = mapOf(pj to obs(true, false, 150_000)),
            holders = listOf(pj),
        )
        assertEquals(true, r.worn)
        assertEquals(Source.HOLDER_PEER, r.source)
    }

    @Test
    fun `stale report is ignored once the peer no longer holds`() {
        val r = resolve(peers = mapOf(pj to obs(true, true, 150_000)), holders = listOf(other))
        assertNull(r.worn)
        assertNull(r.bothInCase)
        assertEquals(Source.NONE, r.source)
    }

    @Test
    fun `newest holder report wins`() {
        val r = resolve(
            peers = mapOf(pj to obs(true, true, 5_000), other to obs(false, false, 1_000)),
            holders = listOf(pj, other),
        )
        assertEquals(false, r.worn)
    }

    @Test
    fun `non-holder peer report newer than BLE wins`() {
        val r = resolve(ble = obs(false, false, 5_000), peers = mapOf(pj to obs(true, false, 2_000)))
        assertEquals(true, r.worn)
        assertEquals(Source.PEER, r.source)
    }

    @Test
    fun `non-holder peer report older than BLE loses`() {
        val r = resolve(ble = obs(false, false, 2_000), peers = mapOf(pj to obs(true, true, 5_000)))
        assertEquals(false, r.worn)
        assertEquals(Source.BLE, r.source)
    }

    @Test
    fun `stale BLE is ignored and fresh non-holder peer is used`() {
        val r = resolve(ble = obs(true, true, 11_000), peers = mapOf(pj to obs(false, false, 30_000)))
        assertEquals(false, r.worn)
        assertEquals(Source.PEER, r.source)
    }

    @Test
    fun `local AACP beats everything`() {
        val r = resolve(
            aacp = obs(false, false, 500),
            ble = obs(true, true, 100),
            peers = mapOf(pj to obs(true, true, 100)),
            holders = listOf(pj),
        )
        assertEquals(false, r.worn)
        assertEquals(Source.AACP, r.source)
    }

    @Test
    fun `both charging and neither in ear means in the case`() {
        assertEquals(true, resolve(aacp = obs(false, false, 1_000, charging = true)).bothInCase)
        val holder = resolve(peers = mapOf(pj to obs(false, false, 120_000, charging = true)), holders = listOf(pj))
        assertEquals(true, holder.bothInCase)
        assertEquals(false, holder.worn)
    }

    @Test
    fun `an advert or non-holder report never says in the case`() {
        // A pod just taken out of the case keeps advertising charging for a second or two.
        val ble = resolve(ble = obs(false, false, 1_000, charging = true))
        assertNull(ble.bothInCase)
        assertEquals(false, ble.worn)
        assertNull(resolve(peers = mapOf(other to obs(false, false, 1_000, charging = true))).bothInCase)
    }

    @Test
    fun `charging flag with a bud in ear is not in the case`() {
        val r = resolve(ble = Observation(true, false, true, true, now - 1_000))
        assertFalse(r.bothInCase!!)
        assertTrue(r.worn!!)
    }

    @Test
    fun `nothing fresh is unknown`() {
        val r = resolve(ble = obs(true, true, 20_000), peers = mapOf(pj to obs(true, true, 90_000)))
        assertNull(r.worn)
        assertNull(r.bothInCase)
        assertNull(r.ageMs)
    }

    @Test
    fun `holder matching ignores MAC case`() {
        val r = resolve(peers = mapOf(pj.uppercase() to obs(true, true, 150_000)), holders = listOf(pj.lowercase()))
        assertEquals(true, r.worn)
        assertEquals(Source.HOLDER_PEER, r.source)
    }
}
