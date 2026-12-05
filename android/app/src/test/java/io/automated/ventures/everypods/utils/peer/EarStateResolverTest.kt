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

    private fun closedLid(ageMs: Long) = Observation(false, false, true, true, now - ageMs, lidClosed = true)

    private fun resolveWithMemory(
        memory: Observation?,
        aacp: Observation? = null,
        ble: Observation? = null,
        peers: Map<String, Observation> = emptyMap(),
        holders: Collection<String> = emptyList(),
    ) = EarStateResolver.resolve(aacp, ble, peers, holders, now, bleFresh, peerFresh, memory)

    @Test
    fun `closed lid with both charging and none in ear is in the case`() {
        val r = resolve(ble = closedLid(1_000))
        assertEquals(true, r.bothInCase)
        assertEquals(Source.BLE, r.source)
        assertNull(resolve(ble = obs(false, false, 1_000, charging = true)).bothInCase)
    }

    @Test
    fun `stored memory answers once AACP is gone and BLE is stale`() {
        val memory = obs(false, false, 20_000, charging = true)
        val r = resolveWithMemory(memory, ble = closedLid(12_000).copy(atElapsedMs = now - 25_000))
        assertEquals(true, r.bothInCase)
        assertEquals(false, r.worn)
        assertEquals(Source.STORED_MEMORY, r.source)
        assertEquals(20_000L, r.ageMs)
        assertEquals(Source.STORED_MEMORY, resolveWithMemory(memory).source)
    }

    @Test
    fun `newer open-lid advert beats memory`() {
        val r = resolveWithMemory(obs(false, false, 20_000, charging = true),
            ble = obs(false, false, 1_000, charging = true).copy(lidOpen = true))
        assertNull(r.bothInCase)
        assertEquals(Source.BLE, r.source)
    }

    @Test
    fun `4 Dec - newer closed-lid advert without battery levels keeps memory`() {
        // AACP said both in the case at 16:43:51, the link dropped, then a closed-lid advert came in at 16:43:54.
        val memory = obs(false, false, 7_000, charging = true)
        val advert = obs(false, false, 4_000, charging = true).copy(lidOpen = false)
        val r = resolveWithMemory(memory, ble = advert)
        assertEquals(true, r.bothInCase)
        assertEquals(Source.STORED_MEMORY, r.source)
        // Later, with that advert stale, the memory still answers.
        assertEquals(true, resolveWithMemory(memory, ble = advert.copy(atElapsedMs = now - 30_000)).bothInCase)
    }

    @Test
    fun `newer in-case peer report keeps memory`() {
        val memory = obs(false, false, 20_000, charging = true)
        val r = resolveWithMemory(memory, peers = mapOf(other to obs(false, false, 5_000, charging = true)))
        assertEquals(Source.STORED_MEMORY, r.source)
    }

    @Test
    fun `newer worn peer report beats memory`() {
        val memory = obs(false, false, 100_000, charging = true)
        val r = resolveWithMemory(memory, peers = mapOf(other to obs(true, false, 5_000)))
        assertEquals(true, r.worn)
        assertEquals(Source.PEER, r.source)
        // A stale peer report newer than the memory also invalidates it.
        val stale = resolveWithMemory(memory, peers = mapOf(other to obs(true, true, 70_000)))
        assertNull(stale.worn)
    }

    @Test
    fun `4 Dec - memory expires when no advert ever arrives`() {
        // Xiaomi: AACP said both in the case at 21:19:49, then its scanner heard nothing. At 22:12:49 YouTube
        // started with the buds already in the user's ears; a 53-minute-old memory must not block the takeover.
        val memory = obs(false, false, 3_179_242, charging = true)
        val r = resolveWithMemory(memory)
        assertNull(r.bothInCase)
        assertEquals(Source.NONE, r.source)
        // Just inside the limit it still answers; at the limit it does not.
        val limit = EarStateResolver.IN_CASE_MEMORY_MAX_AGE_MS
        assertEquals(Source.STORED_MEMORY,
            resolveWithMemory(obs(false, false, limit - 1, charging = true)).source)
        assertEquals(Source.NONE, resolveWithMemory(obs(false, false, limit, charging = true)).source)
    }

    @Test
    fun `expired memory falls back to a fresh advert`() {
        val memory = obs(false, false, EarStateResolver.IN_CASE_MEMORY_MAX_AGE_MS + 1, charging = true)
        val r = resolveWithMemory(memory, ble = obs(true, true, 1_000))
        assertEquals(Source.BLE, r.source)
        assertEquals(true, r.worn)
    }

    @Test
    fun `AACP and holder peer override memory`() {
        val memory = obs(false, false, 1_000, charging = true)
        val a = resolveWithMemory(memory, aacp = obs(true, true, 500))
        assertEquals(Source.AACP, a.source)
        assertEquals(true, a.worn)
        val h = resolveWithMemory(memory, peers = mapOf(pj to obs(true, false, 90_000)), holders = listOf(pj))
        assertEquals(Source.HOLDER_PEER, h.source)
        assertEquals(true, h.worn)
    }
}
