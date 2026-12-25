package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.*
import org.junit.Test

class PassiveAcquisitionCoordinatorTest {
    private class Clock(var now: Long = 1_000L) : ElapsedClock { override fun nowMs() = now }
    private val a = "00000000-0000-4000-8000-000000000001"
    private val b = "00000000-0000-4000-8000-000000000002"
    private val c = "00000000-0000-4000-8000-000000000003"
    private val headset = "00000000-0000-4000-8000-000000000099"

    private fun status(id: String, session: String, headsetId: String? = headset,
                       ownership: PeerOwnership = PeerOwnership.RELEASED) =
        PassiveAcquisitionCoordinator.PeerStatus(id, session, 3, 2, true, headsetId, ownership, PeerAudioUse.IDLE)

    @Test fun `late conditional cancellation cannot cancel a replacement request`() {
        var nextId = 0
        val coordinator = PassiveAcquisitionCoordinator(a, Clock()) { "request-${++nextId}" }
        val first = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to status(b, "sess-b"))) as PassiveAcquisitionCoordinator.Event.Request
        assertEquals(1, coordinator.cancelMatching(first.requestId, headset).size)
        val second = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to status(b, "sess-b"))) as PassiveAcquisitionCoordinator.Event.Request
        assertTrue(coordinator.cancelMatching(first.requestId, headset).isEmpty())
        assertTrue(coordinator.cancelMatching(second.requestId, "other-headset").isEmpty())
        assertEquals(second.requestId, coordinator.currentIntent()!!.requestId)
        assertEquals(PassiveAcquisitionCoordinator.Phase.PREPARING, coordinator.currentIntent()!!.phase)
    }

    @Test fun `released peer must be idle and uncertain or active audio cannot grant acquisition`() {
        for (use in PeerAudioUse.values()) {
            val coordinator = PassiveAcquisitionCoordinator(a, Clock())
            val peer = status(b, "sess-b").copy(audioUse = use)
            val result = coordinator.begin(headset, "sess-a", setOf(a, b),
                true, true, true, true, 4, mapOf(b to peer))
            assertEquals("audio use $use", use == PeerAudioUse.IDLE,
                result is PassiveAcquisitionCoordinator.Event.Request)
        }
    }

    @Test fun `requester waits for full grant and start ack quorum before connect`() {
        val clock = Clock()
        val coordinator = PassiveAcquisitionCoordinator(a, clock) { "00000000-0000-4000-8000-000000000010" }
        val request = coordinator.begin(headset, "00000000-0000-4000-8000-000000000011", setOf(a, b),
            localUnowned = true, lastOwnerEligible = true, lidOpen = true, enabled = true,
            localSnapshotRevision = 4,
            peers = mapOf(b to status(b, "00000000-0000-4000-8000-000000000012"))) as PassiveAcquisitionCoordinator.Event.Request
        assertTrue(coordinator.onGrant(b, "00000000-0000-4000-8000-000000000012", request.requestId, "00000000-0000-4000-8000-000000000013").single() is PassiveAcquisitionCoordinator.Event.Start)
        val ready = coordinator.onStartAck(b, "00000000-0000-4000-8000-000000000012", request.requestId, "00000000-0000-4000-8000-000000000013")
        val intentGeneration = coordinator.currentIntent()!!.generation
        assertEquals(PassiveAcquisitionCoordinator.Event.ReadyToConnect(request.requestId, headset, intentGeneration), ready)
        assertTrue(coordinator.authorizeConnect(request.requestId, intentGeneration, true, true, headset, setOf(a, b),
            mapOf(b to status(b, "00000000-0000-4000-8000-000000000012")), 4))
    }

    @Test fun `missing peer blocks request and expired or mismatched grant is ignored`() {
        val clock = Clock()
        val coordinator = PassiveAcquisitionCoordinator(a, clock) { "00000000-0000-4000-8000-000000000020" }
        assertEquals(PassiveAcquisitionCoordinator.Denial.MEMBERSHIP_MISMATCH,
            (coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, emptyMap()) as
                PassiveAcquisitionCoordinator.Event.Deny).reason)
        val request = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to status(b, "sess-b"))) as PassiveAcquisitionCoordinator.Event.Request
        assertTrue(coordinator.onGrant(b, "sess-b", "wrong-request", "grant") .isEmpty())
        clock.now += PassiveAcquisitionCoordinator.GRANT_RECEIVE_MS + 1
        assertTrue(coordinator.onGrant(b, "sess-b", request.requestId, "grant").isEmpty())
    }

    @Test fun `participant holds in progress reservation until definite resolution`() {
        val clock = Clock()
        val coordinator = PassiveAcquisitionCoordinator(b, clock) { "00000000-0000-4000-8000-000000000030" }
        val members = listOf(a, b)
        val digest = PassiveAcquisitionCoordinator.membershipDigest(members)
        val grant = coordinator.participantRequest("req", a, "sess-a", headset, members, digest, "sess-b",
            status(b, "sess-b"), setOf(a, b)) as PassiveAcquisitionCoordinator.Event.Grant
        assertEquals("req", grant.requestId)
        assertTrue(coordinator.participantStart("req", a, "sess-a", grant.grantId, "old-session") is PassiveAcquisitionCoordinator.Event.Deny)
        assertTrue(coordinator.participantStart("req", a, "sess-a", grant.grantId, "sess-b") is PassiveAcquisitionCoordinator.Event.StartAck)
        clock.now += 60_000
        assertEquals(PassiveAcquisitionCoordinator.Phase.IN_PROGRESS, coordinator.currentReservation()?.phase)
        assertFalse(coordinator.participantResolve("req", false))
        assertTrue(coordinator.participantRequest("req2", a, "sess-a", headset, members, digest, "sess-b",
            status(b, "sess-b"), setOf(a, b)) is PassiveAcquisitionCoordinator.Event.Deny)
        assertTrue(coordinator.participantResolve("req", true))
    }

    @Test fun `issued headset command reservation cannot expire be cancelled or replaced`() {
        val clock = Clock()
        var nextId = 0
        val coordinator = PassiveAcquisitionCoordinator(a, clock) { "request-${++nextId}" }
        val peerStatus = status(b, "sess-b")
        val request = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to peerStatus)) as PassiveAcquisitionCoordinator.Event.Request
        val start = coordinator.onGrant(b, "sess-b", request.requestId, "grant")
        assertEquals(1, start.size)
        val ready = coordinator.onStartAck(b, "sess-b", request.requestId, "grant") as
            PassiveAcquisitionCoordinator.Event.ReadyToConnect
        assertTrue(coordinator.authorizeConnect(ready.requestId, ready.generation, true, true, headset, setOf(a, b),
            mapOf(b to peerStatus), 4))
        assertTrue(coordinator.currentIntent()!!.connectIssued)

        clock.now += 60_000L
        assertTrue(coordinator.cancelIntent().isEmpty())
        assertEquals(PassiveAcquisitionCoordinator.Phase.IN_PROGRESS, coordinator.currentIntent()!!.phase)
        val second = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 5,
            mapOf(b to peerStatus)) as PassiveAcquisitionCoordinator.Event.Deny
        assertEquals(PassiveAcquisitionCoordinator.Denial.BUSY, second.reason)
        assertEquals(request.requestId, coordinator.currentIntent()!!.requestId)
    }

    @Test fun `ready reservation can still be cancelled before headset command`() {
        val coordinator = PassiveAcquisitionCoordinator(a, Clock()) { "request" }
        val request = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to status(b, "sess-b"))) as PassiveAcquisitionCoordinator.Event.Request
        coordinator.onGrant(b, "sess-b", request.requestId, "grant")
        val ready = coordinator.onStartAck(b, "sess-b", request.requestId, "grant") as
            PassiveAcquisitionCoordinator.Event.ReadyToConnect

        assertFalse(coordinator.currentIntent()!!.connectIssued)
        assertTrue(coordinator.cancelIntent().single() is PassiveAcquisitionCoordinator.Event.Cancel)
        assertEquals(PassiveAcquisitionCoordinator.Phase.CANCELLED, coordinator.currentIntent()!!.phase)
        assertFalse(coordinator.authorizeConnect(ready.requestId, ready.generation, true, true, headset,
            setOf(a, b), mapOf(b to status(b, "sess-b")), 4))
    }

    @Test fun `expired preparation cannot be replayed and duplicate START is idempotent`() {
        val clock = Clock()
        val coordinator = PassiveAcquisitionCoordinator(b, clock) { "00000000-0000-4000-8000-000000000040" }
        val members = listOf(a, b)
        val digest = PassiveAcquisitionCoordinator.membershipDigest(members)
        val status = status(b, "sess-b")
        val grant = coordinator.participantRequest("request-1", a, "sess-a", headset, members, digest,
            "sess-b", status, setOf(a, b)) as PassiveAcquisitionCoordinator.Event.Grant
        clock.now += PassiveAcquisitionCoordinator.PREPARATION_TTL_MS
        assertEquals(PassiveAcquisitionCoordinator.Denial.EXPIRED,
            (coordinator.participantStart("request-1", a, "sess-a", grant.grantId, "sess-b") as
                PassiveAcquisitionCoordinator.Event.Deny).reason)
        val next = coordinator.participantRequest("request-2", a, "sess-a", headset, members, digest,
            "sess-b", status, setOf(a, b)) as PassiveAcquisitionCoordinator.Event.Grant
        val ack = coordinator.participantStart("request-2", a, "sess-a", next.grantId, "sess-b")
        assertEquals(ack, coordinator.participantStart("request-2", a, "sess-a", next.grantId, "sess-b"))
        assertTrue(coordinator.participantStart("request-2", a, "sess-a", next.grantId, "sess-b",
            status(b, "sess-b", ownership = PeerOwnership.HELD), membership = members,
            configuredMembership = setOf(a, b)) is PassiveAcquisitionCoordinator.Event.Deny)
        assertEquals(PassiveAcquisitionCoordinator.Denial.BUSY,
            (coordinator.participantRequest("request-3", a, "sess-a", headset, members, digest,
                "sess-b", status, setOf(a, b)) as PassiveAcquisitionCoordinator.Event.Deny).reason)
    }

    @Test fun `START revalidates the exact snapshot revision set`() {
        val coordinator = PassiveAcquisitionCoordinator(b, Clock()) { "00000000-0000-4000-8000-000000000050" }
        val members = listOf(a, b)
        val digest = PassiveAcquisitionCoordinator.membershipDigest(members)
        val revisions = mapOf(a to 7L, b to 9L)
        val grant = coordinator.participantRequest("request", a, "sess-a", headset, members, digest, "sess-b",
            status(b, "sess-b"), setOf(a, b), revisions, revisions) as PassiveAcquisitionCoordinator.Event.Grant
        val stale = coordinator.participantStart("request", a, "sess-a", grant.grantId, "sess-b",
            status(b, "sess-b"), revisions + (b to 10L), members, setOf(a, b))
        assertEquals(PassiveAcquisitionCoordinator.Denial.STALE_SNAPSHOT,
            (stale as PassiveAcquisitionCoordinator.Event.Deny).reason)
        assertEquals(PassiveAcquisitionCoordinator.Phase.CANCELLED, coordinator.currentReservation()?.phase)
    }
    @Test fun `grant and acknowledgement must use the session from the initial snapshot`() {
        val coordinator = PassiveAcquisitionCoordinator(a, Clock()) { "request" }
        val request = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to status(b, "sess-b"))) as PassiveAcquisitionCoordinator.Event.Request
        assertTrue(coordinator.onGrant(b, "new-session", request.requestId, "grant").isEmpty())
        assertEquals(1, coordinator.onGrant(b, "sess-b", request.requestId, "grant").size)
        assertNull(coordinator.onStartAck(b, "new-session", request.requestId, "grant"))
        assertNotNull(coordinator.onStartAck(b, "sess-b", request.requestId, "grant"))
    }

    @Test fun `contention cannot cancel a request after START or for a mismatched snapshot`() {
        val members = listOf(a, b)
        val digest = PassiveAcquisitionCoordinator.membershipDigest(members)
        val revisions = mapOf(a to 3L, b to 4L)
        val coordinator = PassiveAcquisitionCoordinator(b, Clock()) { "request-b" }
        val own = coordinator.begin(headset, "sess-b", members.toSet(), true, true, true, true, 4,
            mapOf(a to status(a, "sess-a"))) as PassiveAcquisitionCoordinator.Event.Request
        val stale = coordinator.participantRequest("request-a", a, "sess-a", headset, members, digest,
            "sess-b", status(b, "sess-b"), members.toSet(), mapOf(a to 2L, b to 4L), revisions)
        assertEquals(PassiveAcquisitionCoordinator.Denial.STALE_SNAPSHOT,
            (stale as PassiveAcquisitionCoordinator.Event.Deny).reason)
        assertEquals(PassiveAcquisitionCoordinator.Phase.PREPARING, coordinator.currentIntent()!!.phase)
        assertEquals(1, coordinator.onGrant(a, "sess-a", own.requestId, "grant").size)
        val incoming = coordinator.participantRequest("request-a", a, "sess-a", headset, members, digest,
            "sess-b", status(b, "sess-b"), members.toSet(), revisions, revisions)
        assertEquals(PassiveAcquisitionCoordinator.Denial.BUSY,
            (incoming as PassiveAcquisitionCoordinator.Event.Deny).reason)
        assertEquals(PassiveAcquisitionCoordinator.Phase.STARTING, coordinator.currentIntent()!!.phase)
        assertTrue(coordinator.pendingCancellations().isEmpty())
    }

    @Test fun `cancellation stops replaying once no peer reports reserving it`() {
        var nextId = 0
        val coordinator = PassiveAcquisitionCoordinator(a, Clock()) { "request-${++nextId}" }
        val peers = mapOf(b to status(b, "sess-b"), c to status(c, "sess-c"))
        val first = coordinator.begin(headset, "sess-a", setOf(a, b, c), true, true, true, true, 4, peers)
            as PassiveAcquisitionCoordinator.Event.Request
        coordinator.cancelIntent()
        assertEquals(listOf(first.requestId), coordinator.pendingCancellations().map { it.requestId })
        // b still reserves it: keep replaying for b.
        coordinator.observePeerAcquisition(b, first.requestId)
        coordinator.observePeerAcquisition(c, null)
        assertEquals(listOf(first.requestId), coordinator.pendingCancellations().map { it.requestId })
        // b released it (snapshot shows no acquisition): nothing left to replay.
        coordinator.observePeerAcquisition(b.uppercase(), null)
        assertTrue(coordinator.pendingCancellations().isEmpty())
    }

    @Test fun `a peer reserving a newer request no longer needs older cancellations`() {
        var nextId = 0
        val coordinator = PassiveAcquisitionCoordinator(a, Clock()) { "request-${++nextId}" }
        val peers = mapOf(b to status(b, "sess-b"))
        val first = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, peers)
            as PassiveAcquisitionCoordinator.Event.Request
        coordinator.cancelIntent()
        val second = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, peers)
            as PassiveAcquisitionCoordinator.Event.Request
        coordinator.cancelIntent()
        assertEquals(listOf(first.requestId, second.requestId), coordinator.pendingCancellations().map { it.requestId })
        coordinator.observePeerAcquisition(b, second.requestId)
        assertEquals(listOf(second.requestId), coordinator.pendingCancellations().map { it.requestId })
    }

    @Test fun `a peer that answered a newer request has processed the older cancellations`() {
        var nextId = 0
        val coordinator = PassiveAcquisitionCoordinator(a, Clock()) { "request-${++nextId}" }
        val peers = mapOf(b to status(b, "sess-b"))
        val first = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, peers)
            as PassiveAcquisitionCoordinator.Event.Request
        coordinator.cancelIntent()
        val second = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, peers)
            as PassiveAcquisitionCoordinator.Event.Request
        assertEquals(listOf(first.requestId), coordinator.pendingCancellations().map { it.requestId })
        // b grants or denies the second request: the first cancellation reached it (one ordered session).
        coordinator.onPeerAnswered(b.uppercase(), second.requestId)
        assertTrue(coordinator.pendingCancellations().isEmpty())
    }

    @Test fun `a membership mismatch holds the same membership for a minute instead of retrying`() {
        var nextId = 0
        val clock = Clock()
        val coordinator = PassiveAcquisitionCoordinator(a, clock) { "request-${++nextId}" }
        val peers = mapOf(b to status(b, "sess-b"))
        val first = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, peers)
            as PassiveAcquisitionCoordinator.Event.Request
        coordinator.onMembershipMismatch(b, first.requestId)
        coordinator.cancelIntent()
        val held = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, peers)
        assertEquals(PassiveAcquisitionCoordinator.Denial.MEMBERSHIP_MISMATCH,
            (held as PassiveAcquisitionCoordinator.Event.Deny).reason)
        // A different membership (a peer added or removed) is tried at once.
        val other = coordinator.begin(headset, "sess-a", setOf(a, b, c), true, true, true, true, 4,
            peers + (c to status(c, "sess-c")))
        assertTrue(other is PassiveAcquisitionCoordinator.Event.Request)
        coordinator.cancelIntent()
        clock.now += PassiveAcquisitionCoordinator.MEMBERSHIP_MISMATCH_HOLD_MS
        assertTrue(coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4, peers)
            is PassiveAcquisitionCoordinator.Event.Request)
    }

    @Test fun `begin defaults to passive intent and carries an explicit intent through retries`() {
        val passive = PassiveAcquisitionCoordinator(a, Clock()) { "request-1" }
        val p = passive.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to status(b, "sess-b"))) as PassiveAcquisitionCoordinator.Event.Request
        assertEquals(HandoverIntent.PASSIVE, p.intent)

        val coordinator = PassiveAcquisitionCoordinator(a, Clock()) { "request-2" }
        fun begin() = coordinator.begin(headset, "sess-a", setOf(a, b), true, true, true, true, 4,
            mapOf(b to status(b, "sess-b")), HandoverIntent.MANUAL) as PassiveAcquisitionCoordinator.Event.Request
        assertEquals(HandoverIntent.MANUAL, begin().intent)
        assertEquals(HandoverIntent.MANUAL, begin().intent)
    }

    /** Two peers answer after the given delays from REQUEST; returns the event that allows the connect, if any. */
    private fun replyTimes(firstGrant: Long, lastGrant: Long, firstAck: Long, lastAck: Long): PassiveAcquisitionCoordinator.Event? {
        val clock = Clock()
        val sent = clock.now
        val coordinator = PassiveAcquisitionCoordinator(a, clock) { "request" }
        val peers = mapOf(b to status(b, "sess-b"), c to status(c, "sess-c"))
        coordinator.begin(headset, "sess-a", setOf(a, b, c), true, true, true, true, 4, peers)
        clock.now = sent + firstGrant
        assertTrue(coordinator.onGrant(b, "sess-b", "request", "grant-b").isEmpty())
        clock.now = sent + lastGrant
        if (coordinator.onGrant(c, "sess-c", "request", "grant-c").isEmpty()) return null
        clock.now = sent + firstAck
        assertNull(coordinator.onStartAck(b, "sess-b", "request", "grant-b"))
        clock.now = sent + lastAck
        val ready = coordinator.onStartAck(c, "sess-c", "request", "grant-c") as? PassiveAcquisitionCoordinator.Event.ReadyToConnect
            ?: return null
        assertTrue(coordinator.authorizeConnect(ready.requestId, ready.generation, true, true, headset, setOf(a, b, c), peers, 4))
        return ready
    }

    @Test fun `slow replies seen on real links still connect`() {
        assertNotNull(replyTimes(1_370, 1_921, 2_794, 3_140))
        assertNotNull(replyTimes(1_834, 2_705, 3_500, 3_900))
        assertNotNull(replyTimes(1_166, 3_171, 4_000, 4_400))
        assertNotNull(replyTimes(4_000, 4_500, 7_000, 8_000))
    }

    @Test fun `replies after the limits are still ignored`() {
        assertNull(replyTimes(1_000, 4_501, 5_000, 5_100))
        assertNull(replyTimes(1_000, 2_000, 3_000, 8_001))
    }

    @Test fun `a grantor still accepts START when the last grant arrived at the limit`() {
        val clock = Clock()
        val grantor = PassiveAcquisitionCoordinator(b, clock) { "grant" }
        val members = listOf(a, b, c)
        grantor.participantRequest("request", a, "sess-a", headset, members, PassiveAcquisitionCoordinator.membershipDigest(members),
            "sess-b", status(b, "sess-b"), members.toSet())
        clock.now += PassiveAcquisitionCoordinator.GRANT_RECEIVE_MS
        assertTrue(grantor.participantStart("request", a, "sess-a", "grant", "sess-b") is PassiveAcquisitionCoordinator.Event.StartAck)
        assertTrue(PassiveAcquisitionCoordinator.GRANT_RECEIVE_MS < PassiveAcquisitionCoordinator.PREPARATION_TTL_MS)
        assertTrue(PassiveAcquisitionCoordinator.START_ACK_MS < PassiveAcquisitionCoordinator.INTENT_TTL_MS)
    }
}
