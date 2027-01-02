package io.automated.ventures.everypods.utils.peer

/**
 * Legacy (pre acquire-v2) handover requests, mapped onto the grant policy.
 * See docs/dev/peer-mesh-spec.md §4.3. A legacy request carries no intent on the wire, so it is
 * inferred from the packet: REQUEST_HANDOVER is the ring/call takeover, REQUEST_DISCONNECT the
 * media takeover, and REQUEST_TAKE the user taking the AirPods by hand from a device that shares the heart rate.
 */
object LegacyHandoverRequest {
    enum class Kind { HANDOVER, DISCONNECT, TAKE }

    sealed interface Action {
        /** Release the AirPods to the requester. */
        data object Yield : Action

        /** Keep the AirPods and tell the requester with AIRPODS_CONNECTED. */
        data class ReplyStillHeld(val reason: GrantDenial) : Action
    }

    fun intentFor(kind: Kind): HandoverIntent = when (kind) {
        Kind.HANDOVER -> HandoverIntent.CALL
        Kind.DISCONNECT -> HandoverIntent.MEDIA
        Kind.TAKE -> HandoverIntent.MANUAL
    }

    fun actionFor(decision: GrantDecision): Action = when (decision) {
        GrantDecision.Grant -> Action.Yield
        is GrantDecision.Deny -> Action.ReplyStillHeld(decision.reason)
    }

    /**
     * A request that the local switch blocks is answered with HANDOVER_OFF, so that the other device can say why
     * nothing happens. Only the holder answers, and only a device it has a handover connection with.
     */
    fun answersHandoverOff(switchedOn: Boolean, handoverReady: Boolean, holdsAirPods: Boolean): Boolean =
        !switchedOn && handoverReady && holdsAirPods

    /** Intent, then policy decision, then action; [decide] is the holder's policy call. */
    fun resolve(kind: Kind, decide: (HandoverIntent) -> GrantDecision): Action =
        actionFor(decide(intentFor(kind)))
}
