package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

/** One configured computer (C) is out of reach; phone A was the last holder and phone B may or may not be idle. */
class PassivePeerQuorumTest {
    private var now = 1_000_000L
    private val clock = ElapsedClock { now }
    private fun id(value: String) = UUID.nameUUIDFromBytes(value.toByteArray()).toString()
    private val a = id("a"); private val b = id("b"); private val c = id("c")
    private val headset = id("headset")
    private val sessionA = id("session-a"); private val sessionB = id("session-b"); private val sessionC = id("session-c")
    private val members = setOf(a, b, c)

    /** What one device sees of the others, by address. */
    private inner class View(private val macs: Map<String, String>) {
        val store = PeerOwnershipStore(clock).apply { configure(macs.keys) }
        val connected = mutableSetOf<String>()
        val sessions = mutableMapOf<String, String>()
        val capable = mutableSetOf<String>()
        val silence = SilentPeers(clock)
        val quorum = PassivePeerQuorum(store, { it in connected }, { sessions[it] }, { it in capable }, { silence.isSilent(it) })
        fun report(mac: String, session: String, revision: Long, ownership: PeerOwnership = PeerOwnership.RELEASED,
                   use: PeerAudioUse = PeerAudioUse.IDLE) {
            connected += mac; sessions[mac] = session; capable += mac
            assertTrue(store.observe(PeerObservation(mac, headset, session, revision, now, ownership, use, 2)))
        }
        fun evaluate(ignore: Boolean) = quorum.evaluate(headset, macs) { ignore }
        fun problems(ignore: Boolean = false) = quorum.problems(headset, macs.keys) { ignore }
    }
    private val viewA = View(mapOf("BB" to b, "CC" to c))
    private val viewB = View(mapOf("AA" to a, "CC" to c)).apply { report("AA", sessionA, 7) }

    private var count = 0
    private val requester = PassiveAcquisitionCoordinator(a, clock) { id("request-${++count}") }
    private val participant = PassiveAcquisitionCoordinator(b, clock) { id("grant-${++count}") }
    private val outgoing = PeerAcquisitionProtocol(a, { sessionA }, requester)
    private val incoming = PeerAcquisitionProtocol(b, { sessionB }, participant)

    private fun begin(result: PassivePeerQuorum.Result, lastHolder: Boolean = true) = outgoing.begin(headset, members,
        localUnowned = true, lastOwnerEligible = lastHolder, lidOpen = true, enabled = true, localSnapshotRevision = 7,
        peers = result.statuses, unreachable = result.unreachable)

    /** Phone B answers with what it sees itself, the way CrossDevice does. */
    private fun atB(frame: PeerV2Frame.Frame): PeerV2Frame.Frame {
        val seen = viewB.evaluate(ignore = true)!!
        val own = PassiveAcquisitionCoordinator.PeerStatus(b, sessionB, 9, 2, true, headset,
            PeerOwnership.RELEASED, PeerAudioUse.IDLE)
        return incoming.receive(a, sessionA, frame, own, members,
            seen.statuses.mapValues { it.value.revision } + (b to 9L), idlePeers = seen.idlePeers).replies.single()
    }
    private fun atA(frame: PeerV2Frame.Frame) = outgoing.receive(b, sessionB, frame, null, members)
    private fun authorize(result: PassivePeerQuorum.Result): Boolean {
        val intent = requester.currentIntent()!!
        return requester.authorizeConnect(intent.requestId, intent.generation, true, true, headset, members,
            result.statuses, 7, unreachable = result.unreachable)
    }

    @Test fun `an unreachable peer is ignored when the AirPods say free or after ten minutes`() {
        assertTrue(UnreachablePeerRule.mayIgnore(airPodsAdvertiseDisconnected = true, airPodsMayBeInUse = false, unreachableForMs = 0))
        assertFalse(UnreachablePeerRule.mayIgnore(false, false, UnreachablePeerRule.IGNORE_AFTER_MS - 1))
        assertTrue(UnreachablePeerRule.mayIgnore(false, false, UnreachablePeerRule.IGNORE_AFTER_MS))
    }

    @Test fun `an unreachable peer is never ignored while the AirPods may be in use`() {
        assertFalse(UnreachablePeerRule.mayIgnore(false, true, UnreachablePeerRule.IGNORE_AFTER_MS))
        assertFalse(UnreachablePeerRule.mayIgnore(false, true, 24 * 60 * 60_000L))
        assertTrue(UnreachablePeerRule.mayIgnore(true, true, 0))
    }

    @Test fun `unreachable time starts when the peer was configured, last linked, or Bluetooth came back`() {
        val reach = PeerReachability(clock)
        assertEquals(0L, reach.unreachableForMs("cc"))
        reach.configure(setOf("cc"))
        now += 500; reach.configure(setOf("CC", "BB"))
        assertEquals(500L, reach.unreachableForMs("CC"))
        assertEquals(0L, reach.unreachableForMs("BB"))
        reach.linkEnded("cc"); now += 100
        assertEquals(100L, reach.unreachableForMs("CC"))
        reach.restart()
        assertEquals(0L, reach.unreachableForMs("CC"))
        reach.linkEnded("DD"); now += 100
        assertEquals("not configured", 0L, reach.unreachableForMs("DD"))
    }

    @Test fun `one offline peer and the rest idle connects the last holder`() {
        viewA.report("BB", sessionB, 9)
        val quorum = viewA.evaluate(ignore = true)!!
        assertTrue(quorum.allReleased)
        assertEquals(setOf(c), quorum.unreachable)
        val start = atA(atB(begin(quorum).single())).replies.single()
        assertEquals(PeerV2Frame.Type.ACQUIRE_START, start.type)
        assertNotNull(atA(atB(start)).readyToConnect)
        assertTrue(authorize(viewA.evaluate(ignore = true)!!))
    }

    @Test fun `an offline peer the rule does not ignore still blocks and is named`() {
        viewA.report("BB", sessionB, 9)
        assertNull(viewA.evaluate(ignore = false))
        assertEquals(mapOf("CC" to "unreachable"), viewA.problems())
        assertEquals(emptyMap<String, String>(), viewA.problems(ignore = true))
    }

    @Test fun `a reachable peer that holds or uses the AirPods still blocks`() {
        viewA.report("BB", sessionB, 9, PeerOwnership.HELD, PeerAudioUse.MEDIA)
        val held = viewA.evaluate(ignore = true)!!
        assertFalse(held.allReleased)
        assertTrue(begin(held).isEmpty())
        viewA.report("BB", sessionB, 10, PeerOwnership.RELEASED, PeerAudioUse.CALL)
        assertTrue(begin(viewA.evaluate(ignore = true)!!).isEmpty())
        assertNull(requester.currentIntent())
    }

    @Test fun `only the last holder asks, and never without a reachable peer`() {
        assertTrue(begin(viewA.evaluate(ignore = true)!!).isEmpty())
        assertFalse(viewA.evaluate(ignore = true)!!.allReleased)
        viewA.report("BB", sessionB, 9)
        assertTrue(begin(viewA.evaluate(ignore = true)!!, lastHolder = false).isEmpty())
    }

    @Test fun `a connected peer without a usable report is never ignored`() {
        viewA.report("BB", sessionB, 9)
        viewA.connected += "CC"
        assertNull(viewA.evaluate(ignore = true))
        assertEquals("no_ready_session", viewA.problems(true)["CC"])
        viewA.sessions["CC"] = sessionC
        assertEquals("not_acquisition_capable", viewA.problems(true)["CC"])
        viewA.capable += "CC"
        assertEquals("no_snapshot", viewA.problems(true)["CC"])
        viewA.report("CC", sessionC, 3)
        assertNotNull(viewA.evaluate(ignore = false))
        viewA.sessions["CC"] = id("restarted")
        assertEquals("session_mismatch", viewA.problems(true)["CC"])
        assertNull(viewA.evaluate(ignore = true))
        now += 36_000
        assertEquals("stale_snapshot", viewA.problems(true)["CC"])
    }

    @Test fun `another phone that sees the peer holding denies, and one that sees it idle grants`() {
        viewA.report("BB", sessionB, 9)
        viewB.report("CC", sessionC, 3, PeerOwnership.HELD, PeerAudioUse.MEDIA)
        val denied = atB(begin(viewA.evaluate(ignore = true)!!).single())
        assertEquals(PeerV2Frame.Type.ACQUIRE_DENY, denied.type)
        atA(denied)
        viewB.report("CC", sessionC, 4)
        val retry = begin(viewA.evaluate(ignore = true)!!).last()
        assertEquals(PeerV2Frame.Type.ACQUIRE_GRANT, atB(retry).type)
    }

    @Test fun `a peer that takes the AirPods between grant and start stops the round`() {
        viewA.report("BB", sessionB, 9)
        viewB.report("CC", sessionC, 3)
        val start = atA(atB(begin(viewA.evaluate(ignore = true)!!).single())).replies.single()
        viewB.report("CC", sessionC, 4, PeerOwnership.HELD, PeerAudioUse.MEDIA)
        assertEquals(PeerV2Frame.Type.ACQUIRE_DENY, atB(start).type)
    }

    @Test fun `a peer that comes back during the round is asked before connecting`() {
        viewA.report("BB", sessionB, 9)
        val start = atA(atB(begin(viewA.evaluate(ignore = true)!!).single())).replies.single()
        assertNotNull(atA(atB(start)).readyToConnect)
        viewA.report("CC", sessionC, 3)
        assertFalse(authorize(viewA.evaluate(ignore = true)!!))
        assertEquals(PassiveAcquisitionCoordinator.Phase.CANCELLED, requester.currentIntent()!!.phase)
    }

    @Test fun `a cancelled round is not replayed forever for the peer that never got it`() {
        viewA.report("BB", sessionB, 9)
        begin(viewA.evaluate(ignore = true)!!)
        assertEquals(1, requester.cancelIntent().size)
        requester.observePeerAcquisition(b, null)
        assertTrue(requester.pendingCancellations().isEmpty())
    }

    @Test fun `a peer that stops answering is left out of the next round when the AirPods say free`() {
        viewA.report("BB", sessionB, 9); viewA.report("CC", sessionC, 3)
        val asked = now
        val request = begin(viewA.evaluate(ignore = true)!!).single()
        now += 1_000
        assertTrue("C has not answered", atA(atB(request)).replies.isEmpty())
        now = asked + PassiveAcquisitionCoordinator.GRANT_RECEIVE_MS
        assertTrue("still in time", requester.overduePeers().isEmpty())
        now += 1
        assertEquals(setOf(c), requester.overduePeers())
        assertTrue(viewA.silence.unanswered("CC", asked))
        assertTrue("not ignored unless the rule allows it", viewA.evaluate(ignore = false)!!.unreachable.isEmpty())

        participant.participantCancel(requester.currentIntent()!!.requestId, a, sessionA)
        requester.cancelIntent()
        val second = viewA.evaluate(ignore = true)!!
        assertEquals(setOf(c), second.unreachable)
        val next = begin(second).single { it.type == PeerV2Frame.Type.ACQUIRE_REQUEST }
        assertNotNull(atA(atB(atA(atB(next)).replies.single())).readyToConnect)
        assertTrue(authorize(viewA.evaluate(ignore = true)!!))
    }

    @Test fun `a silent peer that speaks again counts at once, and a slow one is never silent`() {
        viewA.report("BB", sessionB, 9); viewA.report("CC", sessionC, 3)
        val asked = now
        now += 5_000; viewA.silence.heard("cc")
        assertFalse("it said something after the request", viewA.silence.unanswered("CC", asked))
        now += 1
        assertTrue(viewA.silence.unanswered("CC", now))
        assertEquals(setOf(c), viewA.evaluate(ignore = true)!!.unreachable)
        viewA.silence.heard("cc")
        assertTrue(viewA.evaluate(ignore = true)!!.unreachable.isEmpty())
        viewA.silence.unanswered("CC", now + 1); viewA.silence.linkEnded("cc")
        assertFalse(viewA.silence.isSilent("CC"))
    }
}
