package io.automated.ventures.everypods.utils.peer

/** What this device knows about its own calls when it decides whether to take or keep the AirPods. */
data class LocalCallSignals(
    /** Telephony reports a call ringing. Some VoIP apps (WhatsApp) ring here too, others (Viber) never do. */
    val ringing: Boolean = false,
    /** Telephony reports an answered or outgoing call. */
    val offHook: Boolean = false,
    /** The call behind [ringing] / [offHook] belongs to a VoIP app (Telecom: in a call, but not a managed one). */
    val telephonyCallIsVoip: Boolean = false,
    /** Telecom reports any call, ringing included. */
    val telecomInCall: Boolean = false,
    /** AudioManager.MODE_IN_COMMUNICATION, once [CommunicationModeGate] trusts it to be a call. */
    val communicationMode: Boolean = false,
    val voipNotificationRinging: Boolean = false,
    val voipNotificationActive: Boolean = false,
)

/**
 * Which calls move the AirPods. A phone call takes and keeps them from the moment it rings. A VoIP call rings on
 * every device at once, so it takes and keeps them only where it is answered or started.
 * See docs/dev/peer-mesh-spec.md §4.2 and §4.3.
 */
object CallTakeoverRules {
    /** A phone call is ringing here. */
    fun phoneRinging(s: LocalCallSignals): Boolean = s.ringing && !s.telephonyCallIsVoip

    /** A VoIP call was answered or started here. */
    fun inVoipCall(s: LocalCallSignals): Boolean {
        if (s.offHook) return s.telephonyCallIsVoip
        return s.voipNotificationActive || (s.communicationMode && !s.voipNotificationRinging)
    }

    /** This device keeps the AirPods when a peer asks: a connected call, or a ringing phone call. */
    fun keepsAirPods(s: LocalCallSignals): Boolean = s.offHook || phoneRinging(s) || s.communicationMode ||
        s.voipNotificationActive || (s.telecomInCall && !(s.ringing && s.telephonyCallIsVoip))
}

/**
 * Tells a call from an app that opens the communication audio mode while its call only rings. Viber did on a
 * Pixel 10 (22 Dec 2026): the mode opened 1.3 s before its ringing notification arrived and closed right after it.
 * The mode is trusted at once when it opens just after a ring ended (answered); otherwise once it has stayed open
 * for [SETTLE_MS] with nothing ringing. Trusted, it stays so until the mode closes.
 */
class CommunicationModeGate {
    private var openedAt: Long? = null
    private var ringing = false
    private var ringEndedAt: Long? = null
    private var trusted = false

    @Synchronized
    fun update(open: Boolean, ringing: Boolean, now: Long) {
        if (this.ringing && !ringing) ringEndedAt = now
        this.ringing = ringing
        if (!open) {
            openedAt = null
            trusted = false
            return
        }
        if (openedAt == null) {
            openedAt = now
            val sinceRing = ringEndedAt?.let { now - it }
            if (!ringing && sinceRing != null && sinceRing <= ANSWER_MS) trusted = true
        }
        if (isCall(now)) trusted = true
    }

    /** A mode found open when this app starts is a call already in progress. */
    @Synchronized
    fun alreadyOpen(now: Long) {
        openedAt = now
        trusted = true
    }

    @Synchronized
    fun isCall(now: Long): Boolean = trusted || msUntilTrusted(now) == 0L

    /** How long until an open mode counts as a call if nothing changes; null when that isn't pending. */
    @Synchronized
    fun msUntilTrusted(now: Long): Long? {
        val opened = openedAt ?: return null
        if (trusted || ringing) return null
        val quietSince = maxOf(opened, ringEndedAt ?: opened)
        return (SETTLE_MS - (now - quietSince)).coerceAtLeast(0)
    }

    companion object {
        const val SETTLE_MS = 3_000L
        const val ANSWER_MS = 2_000L
    }
}

/** One takeover per VoIP call: the answer shows up in several signals, in an order that depends on the app. */
class VoipAnswerLatch {
    private var inCall = false

    /** True once, when [signals] first show the call as answered. */
    @Synchronized
    fun answered(signals: LocalCallSignals): Boolean {
        val now = CallTakeoverRules.inVoipCall(signals)
        return (now && !inCall).also { inCall = now }
    }
}
