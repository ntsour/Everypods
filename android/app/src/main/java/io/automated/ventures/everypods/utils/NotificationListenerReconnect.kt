/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import io.automated.ventures.everypods.services.CallNotifListener
import io.automated.ventures.everypods.services.NotificationAnnouncementService

/**
 * Gets notifications delivered again when Android stopped binding our listeners although the user granted
 * access. Seen on a Xiaomi with Autostart off: after a restart or an update neither listener came back, so
 * WhatsApp and Viber calls couldn't be answered.
 */
object NotificationListenerReconnect {
    /** Set once several attempts failed. */
    @Volatile var attemptsFailed: Boolean = false

    /** True while notifications don't arrive although several attempts were made; the user has to act. */
    fun isStuck(context: Context): Boolean = attemptsFailed && missing(context).isNotEmpty()

    /** Listeners the user granted access to that Android has not connected. */
    fun missing(context: Context): List<ComponentName> = buildList {
        if (CallNotifListener.isAccessGranted(context) && !CallNotifListener.isListenerConnected) {
            add(ComponentName(context, CallNotifListener::class.java))
        }
        if (NotificationAnnouncementService.isAccessGranted(context) && !NotificationAnnouncementService.isListenerConnected) {
            add(ComponentName(context, NotificationAnnouncementService::class.java))
        }
    }

    /**
     * requestRebind() only helps a listener that was unbound on request. Any component change in this package
     * makes Android bind every granted listener that isn't bound, so switch an unused component. Never switch
     * a listener itself: Android may withdraw the user's access while it is disabled.
     */
    fun reconnect(context: Context, listeners: List<ComponentName>) {
        listeners.forEach { runCatching { NotificationListenerService.requestRebind(it) } }
        val trigger = ComponentName(context, ListenerRebindTrigger::class.java)
        val packages = context.packageManager
        val next = if (packages.getComponentEnabledSetting(trigger) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        packages.setComponentEnabledSetting(trigger, next, PackageManager.DONT_KILL_APP)
    }
}

/** Does nothing; [NotificationListenerReconnect] switches it on or off to make Android look at our listeners. */
class ListenerRebindTrigger : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Unit
}

/** How often to try again: soon at first, since calls depend on it, then rarely. */
class ListenerReconnectSchedule {
    private var attempts = 0
    private var checked = false

    /** Attempts failed until now; the first ones may just need more time. */
    val isStuck: Boolean get() = attempts > 2

    /** Returns whether to reconnect now. */
    fun onCheck(missing: Boolean): Boolean {
        checked = true
        attempts = if (missing) attempts + 1 else 0
        return missing
    }

    /** Android can take about 10 s to act on a component change, so leave each attempt time to work. */
    fun nextCheckDelayMs(): Long = when {
        !checked -> 10_000L
        attempts == 0 -> 5 * 60_000L
        attempts == 1 -> 30_000L
        attempts == 2 -> 60_000L
        attempts == 3 -> 5 * 60_000L
        else -> 30 * 60_000L
    }
}
