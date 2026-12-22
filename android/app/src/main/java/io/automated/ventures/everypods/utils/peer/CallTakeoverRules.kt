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
    /** AudioManager.MODE_IN_COMMUNICATION: a VoIP app is using the microphone. */
    val communicationMode: Boolean = false,
    val voipNotificationRinging: Boolean = false,
    val voipNotificationActive: Boolean = false,
)

/**
 * Which calls move the AirPods. A phone call takes and keeps them from the moment it rings. A VoIP call rings on
 * every device at once, so it takes and keeps them only where it is answered or started.
 * See docs/peer-mesh-spec.md §4.2 and §4.3.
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
