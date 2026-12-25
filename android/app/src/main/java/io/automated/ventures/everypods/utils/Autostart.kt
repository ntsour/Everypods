/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings

/**
 * Xiaomi's Autostart setting. While it is off, the system doesn't start EveryPods after an update or a
 * restart and refuses to bind its notification listeners. Only the user can turn it on, and apps can't read
 * it, so notice its effect: the start broadcast that never came.
 */
object Autostart {
    private const val PREFS = "autostart"
    private const val KEY_STARTED_UPDATE = "started_after_update"
    private const val KEY_STARTED_BOOT = "started_after_boot"
    private const val KEY_REVIEWED = "reviewed"
    private const val UPDATE_GRACE_MS = 60_000L
    private const val BOOT_GRACE_MS = 5 * 60_000L
    /** Until this long after a restart, the start broadcast may just be on its way. */
    private const val BOOT_BROADCAST_WINDOW_MS = 3 * 60_000L
    private val BRANDS = setOf("xiaomi", "redmi", "poco")

    /** Set when the user opened the app; a start broadcast after that may only be let through by it. */
    @Volatile var appOpened = false

    fun applies(): Boolean = Build.MANUFACTURER.lowercase() in BRANDS

    data class Phone(val nowMs: Long, val sinceBootMs: Long, val bootCount: Int, val installedAtMs: Long, val updatedAtMs: Long)

    /** What EveryPods was last started for: the update time and the boot count of the start broadcasts it got. */
    data class Starts(val updateMs: Long, val boot: Int)

    /** The update or restart after which the phone didn't start EveryPods, or null. */
    internal fun missedStart(phone: Phone, starts: Starts): String? {
        val updatedSinceBoot = phone.updatedAtMs >= phone.nowMs - phone.sinceBootMs
        return if (updatedSinceBoot) {
            // The version before this update may not have recorded the restart, so judge the update only.
            val missed = phone.updatedAtMs != phone.installedAtMs && starts.updateMs != phone.updatedAtMs &&
                phone.nowMs - phone.updatedAtMs > UPDATE_GRACE_MS
            if (missed) "update ${phone.updatedAtMs}" else null
        } else {
            if (starts.boot != phone.bootCount && phone.sinceBootMs > BOOT_GRACE_MS) "boot ${phone.bootCount}" else null
        }
    }

    /** True after a missed start, until the user has looked at the setting from the app or a start works. */
    fun isBlocked(context: Context): Boolean {
        if (!applies()) return false
        val missed = missed(context) ?: return false
        return prefs(context).getString(KEY_REVIEWED, null) != missed
    }

    private fun missed(context: Context): String? {
        val prefs = prefs(context)
        return missedStart(phone(context), Starts(prefs.getLong(KEY_STARTED_UPDATE, 0L), prefs.getInt(KEY_STARTED_BOOT, -1)))
    }

    /** Call when a start broadcast arrives. */
    fun recordStart(context: Context, action: String?) {
        val phone = phone(context)
        when (action) {
            Intent.ACTION_MY_PACKAGE_REPLACED ->
                prefs(context).edit().putLong(KEY_STARTED_UPDATE, phone.updatedAtMs).apply()
            Intent.ACTION_BOOT_COMPLETED ->
                if (countsAsBootStart(appOpened, phone.sinceBootMs)) {
                    prefs(context).edit().putInt(KEY_STARTED_BOOT, phone.bootCount).apply()
                }
        }
    }

    /** A blocked broadcast is delivered once the user opens the app; that is not a start of our own. */
    internal fun countsAsBootStart(appOpenedFirst: Boolean, sinceBootMs: Long): Boolean =
        !appOpenedFirst || sinceBootMs <= BOOT_BROADCAST_WINDOW_MS

    fun openSettings(context: Context) {
        // We can't see whether it gets turned on, so stop warning until a start is missed again.
        missed(context)?.let { prefs(context).edit().putString(KEY_REVIEWED, it).apply() }
        BackgroundAccessNotifier.clearIfFixed(context)
        runCatching { context.startActivity(settingsIntent()) }.onFailure {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private fun settingsIntent(): Intent = Intent("miui.intent.action.OP_AUTO_START")
        .addCategory(Intent.CATEGORY_DEFAULT)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun phone(context: Context): Phone {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        return Phone(
            nowMs = System.currentTimeMillis(),
            sinceBootMs = SystemClock.elapsedRealtime(),
            bootCount = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
            installedAtMs = info.firstInstallTime,
            updatedAtMs = info.lastUpdateTime,
        )
    }
}
