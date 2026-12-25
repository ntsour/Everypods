/*
    EveryPods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 EveryPods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.automated.ventures.everypods.utils

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import io.automated.ventures.everypods.R
import io.automated.ventures.everypods.presentation.overlays.IslandType
import io.automated.ventures.everypods.presentation.overlays.IslandWindow
import io.automated.ventures.everypods.services.ServiceManager

/** What to do about a VoIP call whose AirPods connected after it was answered. */
enum class CallRouteStep { WAIT, ASK, TELL, DONE }

object CallRoutePolicy {
    /** A calling app that follows new devices has asked by then: Viber did after 1.6 s (Pixel, 25 Dec 2026). */
    const val ASK_AFTER_MS = 2_000L
    /** Viber's call was on the AirPods 3.0 s after they connected: telling the user sooner would be wrong. */
    const val TELL_AFTER_ASK_MS = 2_000L

    /**
     * [askedAgoMs]: time since EveryPods asked Android for the AirPods, null = not asked.
     * Only looks right after connecting: a speaker the user picks later is their choice.
     */
    fun next(onAirPods: Boolean, sinceConnectedMs: Long, askedAgoMs: Long?): CallRouteStep = when {
        onAirPods -> CallRouteStep.DONE
        askedAgoMs == null -> if (sinceConnectedMs >= ASK_AFTER_MS) CallRouteStep.ASK else CallRouteStep.WAIT
        askedAgoMs >= TELL_AFTER_ASK_MS -> CallRouteStep.TELL
        else -> CallRouteStep.WAIT
    }
}

/**
 * Checks where a VoIP call's sound goes once a handover has connected the AirPods. WhatsApp on a tablet picks
 * the speaker at the answer and doesn't look again when the AirPods arrive 3 s later (Xiaomi, 25 Dec 2026).
 * Asks Android for the AirPods once; if the calling app keeps its own choice, tells the user to pick them there.
 * Phone calls are left to Telecom. All state is touched on the main thread. See docs/dev/playback-hold.md.
 */
@SuppressLint("StaticFieldLeak") // the application context
object CallAudioRoute {
    private const val TAG = "CallAudioRoute"
    private const val CHANNEL_ID = "playback_hold"
    private const val NOTIFICATION_ID = 7422
    private const val POLL_MS = 250L
    private const val NOTICE_MS = 15_000L
    /** A handover that has not connected by then is not this call's any more. */
    private const val EXPECT_MS = 30_000L
    /** The call mode can follow the connection; without it by then, there is no answered VoIP call. */
    private const val MODE_WAIT_MS = 10_000L

    private val handler = Handler(Looper.getMainLooper())
    private var context: Context? = null
    private var audioManager: AudioManager? = null
    private var mac = ""
    private var deviceName = ""
    private var expectedAt = 0L
    /** When the AirPods and the answered call were both there; 0 = not yet. */
    private var connectedAt = 0L
    private var headsetAt = 0L
    private var askedAt = 0L
    private var ourRequest = false
    private var noticeShown = false
    private var island: IslandWindow? = null

    /** A handover for a call is about to connect the AirPods (main thread). */
    fun expect(context: Context, audioManager: AudioManager, mac: String, deviceName: String) {
        stop()
        this.context = context.applicationContext
        this.audioManager = audioManager
        this.mac = mac
        this.deviceName = deviceName
        expectedAt = SystemClock.uptimeMillis()
    }

    /** The AirPods' headset profile connected (main thread). */
    fun onHeadsetConnected(deviceMac: String) {
        val now = SystemClock.uptimeMillis()
        if (expectedAt == 0L || now - expectedAt > EXPECT_MS || !deviceMac.equals(mac, true)) return
        expectedAt = 0L
        headsetAt = now
        connectedAt = 0L
        askedAt = 0L
        handler.removeCallbacks(poll)
        handler.post(poll)
    }

    /** The call ended, or the AirPods left (main thread). */
    fun stop() {
        expectedAt = 0L
        handler.removeCallbacks(poll)
        clearRequest()
        cancelNotice()
    }

    private val poll = object : Runnable {
        override fun run() {
            val am = audioManager ?: return
            val now = SystemClock.uptimeMillis()
            if (am.mode != AudioManager.MODE_IN_COMMUNICATION) {
                if (connectedAt > 0L || am.mode == AudioManager.MODE_IN_CALL || now - headsetAt > MODE_WAIT_MS) return stop()
                handler.postDelayed(this, POLL_MS)
                return
            }
            if (connectedAt == 0L) connectedAt = now
            // On the table or in the case: the speaker is right. Unknown ear state still gets the check.
            if (PlaybackHold.wornProvider?.invoke() == false) return stop()
            when (CallRoutePolicy.next(isOnAirPods(am), now - connectedAt, askedAt.takeIf { it > 0L }?.let { now - it })) {
                CallRouteStep.DONE -> {
                    Log.d(TAG, "call sound on the AirPods after ${now - connectedAt}ms (asked=$ourRequest)")
                    cancelNotice()
                    return
                }
                CallRouteStep.ASK -> {
                    askedAt = now
                    ask(am)
                }
                CallRouteStep.TELL -> if (!noticeShown) {
                    Log.w(TAG, "call sound stays on ${am.communicationDevice?.type}: telling the user")
                    // Not honoured now, so it must not take effect at some later moment of the call.
                    clearRequest()
                    showNotice()
                } else if (now - askedAt > CallRoutePolicy.TELL_AFTER_ASK_MS + NOTICE_MS) {
                    return cancelNotice()
                }
                CallRouteStep.WAIT -> Unit
            }
            handler.postDelayed(this, POLL_MS)
        }
    }

    private fun isOnAirPods(am: AudioManager): Boolean =
        runCatching { am.communicationDevice?.let(::isAirPods) == true }.getOrDefault(false)

    private fun isAirPods(device: AudioDeviceInfo): Boolean =
        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && device.address.equals(mac, true)

    private fun ask(am: AudioManager) {
        val target = runCatching { am.availableCommunicationDevices.firstOrNull(::isAirPods) }.getOrNull()
        ourRequest = target != null && runCatching { am.setCommunicationDevice(target) }.getOrDefault(false)
        Log.d(TAG, "call sound on ${am.communicationDevice?.type}: asked for the AirPods, " +
            "available=${target != null} accepted=$ourRequest")
    }

    private fun clearRequest() {
        if (!ourRequest) return
        ourRequest = false
        runCatching { audioManager?.clearCommunicationDevice() }
    }

    /** The island, away from the call buttons: Android folds a notification away after 5 s (25 Dec 2026). */
    private fun showNotice() {
        noticeShown = true
        val ctx = context ?: return
        if (!showIsland(ctx)) postNotification(ctx)
    }

    private fun showIsland(ctx: Context): Boolean {
        val svc = ServiceManager.getService() ?: return false
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val popupsOn = prefs.getBoolean("show_island_popup", true) || prefs.getBoolean("show_bottom_sheet_popup", false)
        val locked = (ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager)?.isKeyguardLocked == true
        if (!popupsOn || locked || !Settings.canDrawOverlays(ctx)) return false
        // The handover's "Connected" island may still be closing.
        if (svc.islandOpen) {
            svc.islandWindow?.forceClose()
            svc.islandOpen = false
        }
        val window = IslandWindow(ctx)
        island = window
        svc.islandWindow = window
        window.onClosed = { if (island === window) island = null }
        return runCatching { window.show(deviceName, 0, svc, IslandType.CALL_SOUND_ELSEWHERE) }
            .onFailure { Log.w(TAG, "island show failed: ${it.message}"); island = null }
            .isSuccess
    }

    private fun postNotification(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(
            CHANNEL_ID, ctx.getString(R.string.hold_notification_channel_name), NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = ctx.getString(R.string.hold_notification_channel_description) })
        val text = ctx.getString(R.string.call_sound_elsewhere_text, deviceName)
        runCatching {
            nm.notify(NOTIFICATION_ID, NotificationCompat.Builder(ctx, CHANNEL_ID)
                .setSmallIcon(R.drawable.airpods)
                .setContentTitle(ctx.getString(R.string.call_sound_elsewhere_title, deviceName))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .build())
        }.onFailure { Log.w(TAG, "notify failed: ${it.message}") }
    }

    private fun cancelNotice() {
        if (!noticeShown) return
        noticeShown = false
        island?.close()
        island = null
        (context?.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager)?.cancel(NOTIFICATION_ID)
    }
}
