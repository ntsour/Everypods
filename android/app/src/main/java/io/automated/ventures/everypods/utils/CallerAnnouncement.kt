package io.automated.ventures.everypods.utils

import android.app.Notification
import android.app.Person
import android.content.Context
import android.content.pm.PackageManager
import android.telecom.TelecomManager

/**
 * Pure-ish logic for "announce the caller": detects incoming-call notifications,
 * extracts the caller and builds the spoken text. Kept free of service state so
 * it can be unit tested.
 */
object CallerAnnouncement {

    /** Notification fields relevant to call detection, as plain data. */
    data class CallInfo(
        /** Value of [Notification.EXTRA_CALL_TYPE], or null when absent. */
        val callType: Int?,
        val category: String?,
        val hasFullScreenIntent: Boolean,
        val hasAnswerIntent: Boolean,
        val personName: CharSequence?,
        val title: CharSequence?,
        val conversationTitle: CharSequence?,
    )

    val PHONE_PACKAGES = setOf(
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.incallui",
        "com.samsung.android.dialer",
        "com.android.incallui",
        "com.android.server.telecom",
    )

    fun infoFrom(n: Notification): CallInfo {
        val extras = n.extras
        val callType = if (extras != null && extras.containsKey(Notification.EXTRA_CALL_TYPE)) {
            extras.getInt(Notification.EXTRA_CALL_TYPE)
        } else null
        val person = try {
            extras?.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
        } catch (_: Throwable) {
            null
        }
        return CallInfo(
            callType = callType,
            category = n.category,
            hasFullScreenIntent = n.fullScreenIntent != null,
            hasAnswerIntent = extras?.containsKey(Notification.EXTRA_ANSWER_INTENT) == true,
            personName = person?.name,
            title = extras?.getCharSequence(Notification.EXTRA_TITLE),
            conversationTitle = extras?.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE),
        )
    }

    fun isIncomingCall(info: CallInfo): Boolean {
        val type = info.callType
        if (type != null) return type == Notification.CallStyle.CALL_TYPE_INCOMING
        return info.category == Notification.CATEGORY_CALL &&
            (info.hasFullScreenIntent || info.hasAnswerIntent)
    }

    /** Caller name/number as shown by the notification, or null when none is usable. */
    fun extractCaller(info: CallInfo): String? =
        sequenceOf(info.personName, info.title, info.conversationTitle)
            .mapNotNull { it?.toString()?.trim() }
            .firstOrNull { it.isNotEmpty() }

    private val PHONE_CHARS = Regex("""[0-9\s+().\-]+""")

    fun looksLikePhoneNumber(caller: String): Boolean =
        PHONE_CHARS.matches(caller) && caller.count { it.isDigit() } >= 3

    /**
     * Phone numbers are read digit by digit ("+1 (555) 010-0123" -> "+1 5 5 5 0 1 0 0 1 2 3");
     * a leading "+" is kept as-is. Names are returned unchanged.
     */
    fun formatForSpeech(caller: String): String {
        if (!looksLikePhoneNumber(caller)) return caller
        val digits = caller.filter { it.isDigit() }.toCharArray().joinToString(" ")
        return if (caller.trimStart().startsWith("+")) "+$digits" else digits
    }

    fun isPhoneApp(packageName: String, defaultDialer: String?): Boolean =
        packageName == defaultDialer || packageName in PHONE_PACKAGES

    private fun defaultDialer(ctx: Context): String? = try {
        (ctx.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.defaultDialerPackage
    } catch (_: Throwable) {
        null
    }

    private fun appLabel(ctx: Context, packageName: String): String = try {
        val pm = ctx.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        packageName
    }

    fun buildSpeech(ctx: Context, packageName: String, info: CallInfo): LocalizedSpeech {
        val lang = AnnouncementPrefs.generatedSpeechLanguage(ctx)
        val res = AnnouncementPrefs.contextForLanguage(ctx, lang)
        val caller = extractCaller(info)?.let { formatForSpeech(it) }
        val phoneApp = isPhoneApp(packageName, defaultDialer(ctx))
        val text = if (phoneApp) {
            if (caller == null) res.getString(io.automated.ventures.everypods.R.string.announce_call_unknown)
            else res.getString(io.automated.ventures.everypods.R.string.announce_call_from, caller)
        } else {
            val label = appLabel(ctx, packageName)
            if (caller == null) res.getString(io.automated.ventures.everypods.R.string.announce_app_call_unknown, label)
            else res.getString(io.automated.ventures.everypods.R.string.announce_app_call_from, label, caller)
        }
        return LocalizedSpeech(text, lang)
    }
}
