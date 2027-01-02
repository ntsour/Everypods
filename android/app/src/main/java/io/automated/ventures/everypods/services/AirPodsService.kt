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

@file:OptIn(ExperimentalEncodingApi::class)

package io.automated.ventures.everypods.services

import io.automated.ventures.everypods.bluetooth.hrm.SharingError
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateSharingState
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateLoss
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateLossCause
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateLossWatch
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateSendingWatch
import io.automated.ventures.everypods.bluetooth.hrm.resumeRes
import io.automated.ventures.everypods.bluetooth.hrm.text
import io.automated.ventures.everypods.bluetooth.hrm.titleRes
import io.automated.ventures.everypods.utils.AirPodsKeyRedaction
import io.automated.ventures.everypods.utils.CallMuteResync
import io.automated.ventures.everypods.utils.CallMuteToggle
import io.automated.ventures.everypods.utils.concurrentCopy
import io.automated.ventures.everypods.utils.peer.PeerAudioUse
import io.automated.ventures.everypods.utils.peer.GrantDecision
import io.automated.ventures.everypods.utils.peer.HandoverGrantPolicy
import io.automated.ventures.everypods.utils.peer.HandoverIntent
import io.automated.ventures.everypods.utils.peer.HolderState
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateSharingMethod
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateSharingPrefs
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateSharingIntent
import io.automated.ventures.everypods.bluetooth.hrm.dircon.DirconSessionController
import io.automated.ventures.everypods.bluetooth.hrm.WahooDiagnosticBridge
import io.automated.ventures.everypods.bluetooth.hrm.BluetoothHeartRatePeripheral
import io.automated.ventures.everypods.bluetooth.hrm.BluetoothHrPeripheralError

import io.automated.ventures.everypods.startup.StartupGate
import androidx.compose.ui.res.stringResource

import io.automated.ventures.everypods.utils.CrossDevice
import io.automated.ventures.everypods.utils.CrossDevicePackets
import io.automated.ventures.everypods.utils.CrossDeviceReconnectPolicy
import io.automated.ventures.everypods.utils.AudioLeasePrefs
import io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics
import io.automated.ventures.everypods.utils.LidAutoconnectPolicy
import io.automated.ventures.everypods.utils.ListenerReconnectSchedule
import io.automated.ventures.everypods.utils.BackgroundAccessNotifier
import io.automated.ventures.everypods.utils.NotificationListenerReconnect
import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.appwidget.AppWidgetManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Resources
import android.graphics.Color
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.ParcelUuid
import android.os.UserHandle
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.util.TypedValue
import android.view.KeyEvent
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.annotation.RequiresPermission
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import kotlinx.coroutines.cancel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import io.automated.ventures.everypods.BuildConfig
import io.automated.ventures.everypods.automation.GymAutomationCoordinator
import io.automated.ventures.everypods.automation.HeartRateOwnerStore
import io.automated.ventures.everypods.automation.HeartRateSource
import io.automated.ventures.everypods.automation.HeartRateStartPlanner
import io.automated.ventures.everypods.automation.HrOwnerRecord
import io.automated.ventures.everypods.automation.HrStartDecision
import io.automated.ventures.everypods.EXTRA_OPEN_GYM_TIMER
import io.automated.ventures.everypods.GymTimerLockScreenActivity
import io.automated.ventures.everypods.MainActivity
import io.automated.ventures.everypods.R
import io.automated.ventures.everypods.bluetooth.AACPManager
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.StemPressType
import io.automated.ventures.everypods.bluetooth.BLEManager
import io.automated.ventures.everypods.bluetooth.BluetoothConnectionManager
import io.automated.ventures.everypods.data.AirPodsInstance
import io.automated.ventures.everypods.data.AirPodsModels
import io.automated.ventures.everypods.data.AirPodsNotifications
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateSession
import io.automated.ventures.everypods.bluetooth.hrm.HeartRateFailure
import io.automated.ventures.everypods.data.CustomEq
import io.automated.ventures.everypods.data.Battery
import io.automated.ventures.everypods.data.BatteryComponent
import io.automated.ventures.everypods.data.BatteryStatus
import io.automated.ventures.everypods.data.*
import io.automated.ventures.everypods.utils.HeadGestureWearState
import io.automated.ventures.everypods.utils.HeadGestureStream
import io.automated.ventures.everypods.utils.HeadMotionServiceChoice
import io.automated.ventures.everypods.utils.HeadGesturePolicy
import io.automated.ventures.everypods.utils.CallAudioState
import io.automated.ventures.everypods.utils.CallLinkRepair
import io.automated.ventures.everypods.utils.CallSound
import io.automated.ventures.everypods.utils.HeadGesturePrefs
import io.automated.ventures.everypods.utils.GestureFeedback
import io.automated.ventures.everypods.data.StemPressDefaults
import io.automated.ventures.everypods.data.isHeadTrackingData
import io.automated.ventures.everypods.presentation.overlays.IslandType
import io.automated.ventures.everypods.presentation.overlays.IslandWindow
import io.automated.ventures.everypods.presentation.overlays.PopupWindow
import io.automated.ventures.everypods.utils.PopupEvent
import io.automated.ventures.everypods.utils.PopupPolicy
import io.automated.ventures.everypods.utils.PopupSurface
import io.automated.ventures.everypods.presentation.widgets.NoiseControlWidget
import io.automated.ventures.everypods.utils.GestureDetector
import io.automated.ventures.everypods.utils.HeadTracking
import io.automated.ventures.everypods.utils.AnnouncementCoordinator
import io.automated.ventures.everypods.utils.AnnouncementPrefs
import io.automated.ventures.everypods.utils.LocalizedSpeech
import io.automated.ventures.everypods.utils.ElevenLabsEngine
import io.automated.ventures.everypods.utils.GymModePrefs
import io.automated.ventures.everypods.utils.GymModeStemPressArbitration
import io.automated.ventures.everypods.utils.GymTimer
import io.automated.ventures.everypods.utils.GymTimerAnnouncementText
import io.automated.ventures.everypods.utils.GymTimerAnnouncementPolicy
import io.automated.ventures.everypods.utils.GymTimerNotificationText
import io.automated.ventures.everypods.utils.TtsEngine
import io.automated.ventures.everypods.utils.LeftAfterHold
import io.automated.ventures.everypods.utils.MediaController
import io.automated.ventures.everypods.utils.PlaybackHold
import io.automated.ventures.everypods.utils.SystemApisUtils
import io.automated.ventures.everypods.utils.SystemApisUtils.DEVICE_TYPE_UNTETHERED_HEADSET
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_COMPANION_APP
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_DEVICE_TYPE
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_MAIN_ICON
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_MANUFACTURER_NAME
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_MODEL_NAME
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_CASE_BATTERY
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_CASE_CHARGING
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_CASE_ICON
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_CASE_LOW_BATTERY_THRESHOLD
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_LEFT_BATTERY
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_LEFT_CHARGING
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_LEFT_ICON
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_LEFT_LOW_BATTERY_THRESHOLD
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_RIGHT_BATTERY
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_RIGHT_CHARGING
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_RIGHT_ICON
import io.automated.ventures.everypods.utils.SystemApisUtils.METADATA_UNTETHERED_RIGHT_LOW_BATTERY_THRESHOLD
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private const val TAG = "AirPodsService"

object ServiceManager {
    private var service: AirPodsService? = null

    @Synchronized
    fun getService(): AirPodsService? {
        return service
    }

    @Synchronized
    fun setService(service: AirPodsService?) {
        this.service = service
    }
}

// @Suppress("unused")
class AirPodsService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {
    var macAddress = ""

    // Tracks whether both pods were reported as CHARGING on the most recent
    // battery packet. Used by `onBatteryInfoReceived` to fire connectAudio /
    // disconnectAudio only on TRANSITIONS (case opened / case closed), not on
    // every battery packet. `null` = no prior battery packet yet this session.
    // Reset to null on socket disconnect so the next session starts fresh.
    @Volatile private var lastBothCharging: Boolean? = null
    var localMac = ""
    lateinit var aacpManager: AACPManager
    /** Serial AACP executor; see [io.automated.ventures.everypods.bluetooth.connection.AacpInbox]. */
    private val aacpInbox = io.automated.ventures.everypods.bluetooth.connection.AacpInbox()
    var airpodsInstance: AirPodsInstance? = null
    private var disconnectedBecauseReversed = false
    private var heartRateDevice: String? = null
    private var heartRateSocket: BluetoothSocket? = null
    private var heartRateWatchdog: kotlinx.coroutines.Job? = null
    private val heartRateSession = HeartRateSession(
        elapsed = { SystemClock.elapsedRealtime() },
        wallClock = { System.currentTimeMillis() },
        send = { sensorService, interval ->
            Log.i("EveryPodsHRM", "Sensor command service=$sensorService intervalMicros=$interval")
            aacpManager.sendHeartRateCommand(sensorService, interval)
        }
    )
    val heartRateState get() = heartRateSession.state

    private val mutableHeartRateSharing = kotlinx.coroutines.flow.MutableStateFlow(HeartRateSharingState())
    val heartRateSharingState = mutableHeartRateSharing.asStateFlow()
    @Volatile private var wahooDiagnosticBridge: WahooDiagnosticBridge? = null
    @Volatile private var bluetoothHeartRatePeripheral: BluetoothHeartRatePeripheral? = null
    @Volatile private var dirconSessionController: DirconSessionController? = null
    private val hrSharingIntent = HeartRateSharingIntent()
    private val hrSharingScope = CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.Main.immediate)
    private var hrRecovery: kotlinx.coroutines.Job? = null
    private var hrRecoveryCause: HeartRateFailure? = null
    private var hrTransportRecovery: kotlinx.coroutines.Job? = null
    private var hrTransportSetupTimeout: kotlinx.coroutines.Job? = null
    private var hrTransportStability: kotlinx.coroutines.Job? = null
    private var hrTransportDeadlineWatchdog: kotlinx.coroutines.Job? = null
    private val hrTransportContinuity = io.automated.ventures.everypods.bluetooth.hrm.HeartRateTransportContinuity {
        SystemClock.elapsedRealtime()
    }
    private var hrBleSentBase = 0L
    private var hrBluetoothAdapterOn = true
    @Volatile private var hrGeneration = 0L
    private var hrSharingDevice: String? = null
    private val hrMonitor = io.automated.ventures.everypods.bluetooth.hrm.HeartRateMonitorWindow {
        SystemClock.elapsedRealtime()
    }
    private var hrMonitorGraceJob: kotlinx.coroutines.Job? = null
    private val hrProcessObserver = object : androidx.lifecycle.DefaultLifecycleObserver {
        override fun onStop(owner: androidx.lifecycle.LifecycleOwner) = suspendHeartRatePreview()
        override fun onStart(owner: androidx.lifecycle.LifecycleOwner) = resumeHeartRatePreview()
        override fun onResume(owner: androidx.lifecycle.LifecycleOwner) {
            if (::bleManager.isInitialized) bleManager.onAppForeground()
        }
        override fun onPause(owner: androidx.lifecycle.LifecycleOwner) {
            if (::bleManager.isInitialized) bleManager.onAppBackground()
        }
    }
    private val hrSensorContinuity = io.automated.ventures.everypods.bluetooth.hrm.HeartRateContinuity {
        SystemClock.elapsedRealtime()
    }
    private val hrCaseStorage = io.automated.ventures.everypods.bluetooth.hrm.HeartRateCaseStorage { SystemClock.elapsedRealtime() }
    private var heartRateSharingWakeLock: android.os.PowerManager.WakeLock? = null

    // Heart rate sharing keeps the AirPods here (docs/dev/heart-rate-hold.md).
    private val heartRateHold = io.automated.ventures.everypods.utils.peer.HeartRateHold { SystemClock.elapsedRealtime() }
    @Volatile private var heartRateHoldActive = false
    private var heartRateRequestIsland: IslandWindow? = null
    private val heartRateLossWatch = HeartRateLossWatch { SystemClock.elapsedRealtime() }
    private val mutableHeartRateLoss = kotlinx.coroutines.flow.MutableStateFlow<HeartRateLoss?>(null)
    /** The shared heart rate stopped arriving and the user hasn't decided yet what to do. */
    val heartRateLoss = mutableHeartRateLoss.asStateFlow()
    private var hrLossCheck: kotlinx.coroutines.Job? = null
    private var hrTakeBack: kotlinx.coroutines.Job? = null
    private val hrSendingWatch = HeartRateSendingWatch()
    private var hrSendingCheck: kotlinx.coroutines.Job? = null
    /** A takeover here that a peer's heart rate sharing stopped: tried again if that peer releases in time. */
    private data class HeartRateBlockedTakeover(val reason: String, val voip: Boolean, val atMs: Long)
    @Volatile private var heartRateBlockedTakeover: HeartRateBlockedTakeover? = null

    private var takeFailedIsland: IslandWindow? = null
    /** When the user last asked for the AirPods by hand, until the reason for a failure was told. */
    private val takeByHandAtMs = java.util.concurrent.atomic.AtomicLong(0L)

    /** Publishes one typed view over the independently owned sensor and transport state. */
    private fun publishHeartRateSharingState(state: HeartRateSharingState) {
        val transportRecovering = when (hrSharingIntent.method) {
            HeartRateSharingMethod.BLUETOOTH -> hrTransportContinuity.recovering
            HeartRateSharingMethod.DIRCON -> dirconSessionController?.snapshot()?.recovering == true
            HeartRateSharingMethod.TICKR, null -> false
        }
        val composed = state.copy(recovering = hrSensorContinuity.recovering || transportRecovering)
        mutableHeartRateSharing.value = io.automated.ventures.everypods.bluetooth.hrm.HeartRateSharingStateReducer.reconcile(
            state = composed,
            intentRequested = hrSharingIntent.method != null,
            sensor = heartRateState.value,
            sensorRecoveryActive = hrRecovery?.isActive == true,
        )
        updateHeartRateHold()
        checkHeartRateSending(transportRecovering)
    }

    /** Backgrounding suspends monitor-only acquisition; sharing remains independent. */
    fun suspendHeartRatePreview() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { suspendHeartRatePreview() }
            return
        }
        if (hrSharingIntent.method != null || !hrMonitor.suspend()) return
        hrSensorContinuity.beginOutage()
        hrGeneration++
        hrRecovery?.cancel()
        hrRecovery = null
        heartRateWatchdog?.cancel()
        heartRateWatchdog = null
        heartRateSession.stop(connectionUsable = BluetoothConnectionManager.getCurrentSocket()?.isConnected == true)
        heartRateSession.markRecovering()
        hrMonitorGraceJob?.cancel()
        hrMonitorGraceJob = hrSharingScope.launch {
            val deadline = minOf(
                hrMonitor.deadline ?: Long.MAX_VALUE,
                hrSensorContinuity.deadline ?: Long.MAX_VALUE,
            )
            delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            if (hrMonitor.suspended && (hrMonitor.expired() || hrSensorContinuity.expired()))
                endHeartRatePreview()
        }
    }

    fun resumeHeartRatePreview() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { resumeHeartRatePreview() }
            return
        }
        if (!hrMonitor.requested || !hrMonitor.suspended || hrSharingIntent.method != null) return
        if (hrMonitor.expired() || hrSensorContinuity.expired()) {
            endHeartRatePreview()
            return
        }
        hrMonitorGraceJob?.cancel()
        hrMonitorGraceJob = null
        if (!hrMonitor.canResume(device?.address)) {
            stopHeartRate(HeartRateFailure.DEVICE_CHANGED, false)
            return
        }
        hrMonitor.resume()
        // Starting the sensor again after the screen was left is not a loss.
        recoverHeartRate(HeartRateFailure.CONNECTION_LOST, false, expected = true)
    }

    fun endHeartRatePreview() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { endHeartRatePreview() }
            return
        }
        if (hrSharingIntent.method == null && hrMonitor.requested) stopHeartRate()
    }

    /** Kept for existing callers; navigation should use endHeartRatePreview. */
    fun stopHeartRatePreview() = endHeartRatePreview()

    @SuppressLint("WakelockTimeout") // Explicit sharing session; Stop/error/disconnect/onDestroy release it.
    fun startHeartRateSharing(method: HeartRateSharingMethod, gym: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { startHeartRateSharing(method, gym) }
            return
        }
        if (method == HeartRateSharingMethod.DIRCON && !BuildConfig.DIRCON_ENABLED) return
        val gymOwned = gym || (heartRateSharingState.value.active && hrSharingIntent.gymOwned)
        if (heartRateSharingState.value.active && hrSharingIntent.method == method) return
        if (method == HeartRateSharingMethod.TICKR && runCatching {
                packageManager.getPackageInfo("com.wahoofitness.fitness", 0)
            }.isFailure) {
            publishHeartRateSharingState(heartRateSharingState.value.copy(error = SharingError.WAHOO_UNAVAILABLE))
            return
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED ||
            (method == HeartRateSharingMethod.BLUETOOTH && checkSelfPermission(Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) ||
            (method == HeartRateSharingMethod.DIRCON && Build.VERSION.SDK_INT >= 37 &&
                checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK") != PackageManager.PERMISSION_GRANTED)) {
            publishHeartRateSharingState(heartRateSharingState.value.copy(error = SharingError.PERMISSION))
            return
        }
        if (heartRateSharingState.value.active) {
            switchHeartRateSharingTransport(method, gymOwned)
            return
        }
        startHeartRate(forSharing = true)
        if (!heartRateState.value.running) return
        hrMonitor.clear()
        hrMonitorGraceJob?.cancel()
        hrMonitorGraceJob = null
        clearHeartRateLoss()
        hrSharingIntent.start(method, gymOwned)
        hrSharingDevice = device?.address
        hrSensorContinuity.clear()
        hrTransportContinuity.clear()
        hrBleSentBase = 0L
        try {
            if (method == HeartRateSharingMethod.TICKR) {
                wahooDiagnosticBridge = WahooDiagnosticBridge(this)
                publishHeartRateSharingState(HeartRateSharingState(active = true, wahooDiagnostic = true))
            } else if (method == HeartRateSharingMethod.DIRCON) {
                startDirconHeartRateTransport()
            } else {
                startBluetoothHeartRateTransport()
            }
            if (method != HeartRateSharingMethod.DIRCON) acquireHeartRateSharingWakeLock()
            showHeartRateSharingNotification()
        } catch (e: Exception) {
            Log.w("EveryPodsHRM", "Sharing start failed: ${e.javaClass.simpleName}")
            stopHeartRate()
            publishHeartRateSharingState(heartRateSharingState.value.copy(
                error = SharingError.SERVER))
        }
    }

    /** Method switches preserve the sensor request, including a pending recovery. */
    private fun switchHeartRateSharingTransport(method: HeartRateSharingMethod, gymOwned: Boolean) {
        stopHeartRateTransportOnly()
        hrSharingIntent.start(method, gymOwned)
        try {
            when (method) {
                HeartRateSharingMethod.TICKR -> {
                    wahooDiagnosticBridge = WahooDiagnosticBridge(this)
                    publishHeartRateSharingState(HeartRateSharingState(active = true, wahooDiagnostic = true))
                }
                HeartRateSharingMethod.BLUETOOTH -> startBluetoothHeartRateTransport()
                HeartRateSharingMethod.DIRCON -> startDirconHeartRateTransport()
            }
            if (method != HeartRateSharingMethod.DIRCON) acquireHeartRateSharingWakeLock()
            showHeartRateSharingNotification()
        } catch (e: Exception) {
            Log.w("EveryPodsHRM", "Sharing method switch failed", e)
            stopHeartRate(HeartRateFailure.SEND_FAILED)
            publishHeartRateSharingState(HeartRateSharingState(error = SharingError.SERVER))
        }
    }

    /** Selecting Monitor only keeps the current sensor and its outage deadline. */
    fun switchHeartRateToMonitorOnly() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { switchHeartRateToMonitorOnly() }
            return
        }
        if (hrSharingIntent.method == null) return
        val target = hrSharingDevice
        stopHeartRateTransportOnly()
        hrSharingIntent.stop(manual = false)
        clearHeartRateLoss()
        hrSharingDevice = null
        hrMonitor.start(target)
        getSystemService(NotificationManager::class.java).cancel(731)
        publishHeartRateSharingState(HeartRateSharingState())
    }

    private fun stopHeartRateTransportOnly() {
        hrTransportRecovery?.cancel()
        hrTransportRecovery = null
        hrTransportSetupTimeout?.cancel()
        hrTransportSetupTimeout = null
        hrTransportStability?.cancel()
        hrTransportStability = null
        hrTransportDeadlineWatchdog?.cancel()
        hrTransportDeadlineWatchdog = null
        hrTransportContinuity.clear()
        hrBleSentBase = 0L
        runCatching { wahooDiagnosticBridge?.stop() }
            .onFailure { Log.w("EveryPodsHRM", "TICKR cleanup during switch failed", it) }
        wahooDiagnosticBridge = null
        val oldPeripheral = bluetoothHeartRatePeripheral
        bluetoothHeartRatePeripheral = null
        runCatching { oldPeripheral?.stop() }
            .onFailure { Log.w("EveryPodsHRM", "BLE cleanup during switch failed", it) }
        val oldDircon = dirconSessionController
        dirconSessionController = null
        runCatching { oldDircon?.stop() }
            .onFailure { Log.w("EveryPodsHRM", "DIRCON cleanup during switch failed", it) }
        runCatching { releaseHeartRateSharingWakeLock() }
            .onFailure { Log.w("EveryPodsHRM", "Wake lock cleanup during switch failed", it) }
    }

    private fun startDirconHeartRateTransport() {
        lateinit var controller: DirconSessionController
        controller = DirconSessionController(
            context = this,
            scope = hrSharingScope,
            changed = { state ->
                Handler(Looper.getMainLooper()).post {
                    if (dirconSessionController === controller) {
                        val previous = heartRateSharingState.value
                        // Combine independent transport and sensor recovery signals. Do
                        // not retain the previous rendered flag: that made recovery
                        // sticky after the listener advertised again or sensor resumed.
                        val next = state.copy(
                            recovering = state.recovering || hrRecovery?.isActive == true ||
                                heartRateState.value.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.STALE,
                        )
                        publishHeartRateSharingState(next)
                        if (next.recovering) releaseHeartRateSharingWakeLock()
                        if (previous.recovering != next.recovering || previous.advertised != next.advertised ||
                            previous.error != next.error) showHeartRateSharingNotification()
                    }
                }
            },
            failedPermanently = { error ->
                Handler(Looper.getMainLooper()).post {
                    if (dirconSessionController === controller) {
                        dirconSessionController = null
                        stopHeartRate(HeartRateFailure.SEND_FAILED)
                        publishHeartRateSharingState(HeartRateSharingState(error = error))
                    }
                }
            },
        )
        dirconSessionController = controller
        controller.start()
    }

    private fun acquireHeartRateSharingWakeLock() {
        if (heartRateSharingWakeLock?.isHeld == true) return
        heartRateSharingWakeLock = getSystemService(android.os.PowerManager::class.java)
            .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "EveryPods:HeartRateSharing")
            .apply { setReferenceCounted(false); acquire() }
    }

    private fun releaseHeartRateSharingWakeLock() {
        heartRateSharingWakeLock?.let { if (it.isHeld) it.release() }
        heartRateSharingWakeLock = null
    }

    private fun startBluetoothHeartRateTransport() {
        if (hrSharingIntent.method != HeartRateSharingMethod.BLUETOOTH) return
        if (!hrBluetoothAdapterOn) {
            hrTransportContinuity.beginOutage()
            watchBluetoothHeartRateDeadline()
            publishHeartRateSharingState(heartRateSharingState.value.copy(
                active = true, advertised = false, clients = 0, subscriptions = 0,
                bluetoothPeripheral = true,
            ))
            showHeartRateSharingNotification()
            return
        }
        lateinit var peripheral: BluetoothHeartRatePeripheral
        peripheral = BluetoothHeartRatePeripheral(this, changed = { state ->
            Handler(Looper.getMainLooper()).post {
                if (bluetoothHeartRatePeripheral === peripheral) {
                    val before = heartRateSharingState.value
                    if (state.advertising) {
                        hrTransportSetupTimeout?.cancel()
                        hrTransportSetupTimeout = null
                        if (hrTransportContinuity.recovering && hrTransportStability == null) {
                            hrTransportContinuity.ready()
                            hrTransportStability?.cancel()
                            hrTransportStability = hrSharingScope.launch {
                                delay(30_000)
                                if (bluetoothHeartRatePeripheral === peripheral) {
                                    hrTransportContinuity.stable()
                                    publishHeartRateSharingState(heartRateSharingState.value)
                                }
                                hrTransportStability = null
                            }
                        }
                    }
                    publishHeartRateSharingState(HeartRateSharingState(
                    active = hrSharingIntent.method == HeartRateSharingMethod.BLUETOOTH,
                    advertised = state.advertising,
                    name = "EveryPods HR",
                    clients = state.connected,
                    subscriptions = state.subscribed,
                    sent = hrBleSentBase + state.sent,
                    bluetoothPeripheral = true,
                    error = when (state.error) {
                        BluetoothHrPeripheralError.UNSUPPORTED -> SharingError.BLUETOOTH_UNSUPPORTED
                        BluetoothHrPeripheralError.PERMISSION -> SharingError.BLUETOOTH_PERMISSION
                        BluetoothHrPeripheralError.GATT_SERVER, BluetoothHrPeripheralError.SERVICE -> SharingError.BLUETOOTH_GATT
                        BluetoothHrPeripheralError.ADVERTISING -> SharingError.BLUETOOTH_ADVERTISING
                        null -> null
                    }
                    ))
                    val after = heartRateSharingState.value
                    if (before.advertised != after.advertised || before.recovering != after.recovering ||
                        before.error != after.error) showHeartRateSharingNotification()
                }
            }
        }, failed = { error ->
            Handler(Looper.getMainLooper()).post {
                if (bluetoothHeartRatePeripheral === peripheral) {
                    retryBluetoothHeartRate(error)
                }
            }
        })
        bluetoothHeartRatePeripheral = peripheral
        publishHeartRateSharingState(heartRateSharingState.value.copy(active = true, bluetoothPeripheral = true, error = null))
        peripheral.start()
        hrTransportSetupTimeout?.cancel()
        hrTransportSetupTimeout = hrSharingScope.launch {
            delay(10_000)
            if (bluetoothHeartRatePeripheral === peripheral && !heartRateSharingState.value.advertised)
                retryBluetoothHeartRate(BluetoothHrPeripheralError.SERVICE)
        }
    }

    private fun retryBluetoothHeartRate(error: BluetoothHrPeripheralError) {
        val previous = bluetoothHeartRatePeripheral
        bluetoothHeartRatePeripheral = null // Invalidate delayed callbacks from the failed server.
        hrBleSentBase += previous?.confirmedSent ?: 0L
        previous?.stop()
        hrTransportSetupTimeout?.cancel()
        hrTransportSetupTimeout = null
        hrTransportStability?.cancel()
        hrTransportStability = null
        val rendered = when (error) {
            BluetoothHrPeripheralError.UNSUPPORTED -> SharingError.BLUETOOTH_UNSUPPORTED
            BluetoothHrPeripheralError.PERMISSION -> SharingError.BLUETOOTH_PERMISSION
            BluetoothHrPeripheralError.GATT_SERVER, BluetoothHrPeripheralError.SERVICE -> SharingError.BLUETOOTH_GATT
            BluetoothHrPeripheralError.ADVERTISING -> SharingError.BLUETOOTH_ADVERTISING
        }
        if (error == BluetoothHrPeripheralError.PERMISSION || error == BluetoothHrPeripheralError.UNSUPPORTED) {
            stopHeartRate(HeartRateFailure.SEND_FAILED)
            publishHeartRateSharingState(HeartRateSharingState(error = rendered))
            return
        }
        val retryDelay = hrTransportContinuity.nextFailureDelay()
        if (hrTransportContinuity.exhausted()) {
            stopHeartRate(HeartRateFailure.SEND_FAILED)
            publishHeartRateSharingState(HeartRateSharingState(error = rendered))
            return
        }
        watchBluetoothHeartRateDeadline()
        publishHeartRateSharingState(heartRateSharingState.value.copy(active = true, recovering = true, advertised = false, clients = 0, subscriptions = 0, error = null))
        showHeartRateSharingNotification()
        hrTransportRecovery?.cancel()
        hrTransportRecovery = hrSharingScope.launch {
            delay(retryDelay)
            if (hrTransportContinuity.expired()) {
                stopHeartRate(HeartRateFailure.SEND_FAILED)
                publishHeartRateSharingState(HeartRateSharingState(error = rendered))
            } else if (hrSharingIntent.method == HeartRateSharingMethod.BLUETOOTH && hrBluetoothAdapterOn) {
                runCatching { startBluetoothHeartRateTransport() }.onFailure {
                    stopHeartRate(HeartRateFailure.SEND_FAILED)
                }
            }
        }
    }

    private fun watchBluetoothHeartRateDeadline() {
        if (hrTransportDeadlineWatchdog?.isActive == true) return
        hrTransportDeadlineWatchdog = hrSharingScope.launch {
            while (hrSharingIntent.method == HeartRateSharingMethod.BLUETOOTH) {
                delay(500)
                if (hrTransportContinuity.expired() && hrTransportContinuity.recovering) {
                    stopHeartRate(HeartRateFailure.SEND_FAILED, false)
                    publishHeartRateSharingState(HeartRateSharingState(error = SharingError.BLUETOOTH_GATT))
                    break
                }
            }
        }
    }

    /** Called by the adapter receiver even when OEMs omit ACL disconnect. */
    fun onHeartRateBluetoothAdapterChanged(enabled: Boolean) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { onHeartRateBluetoothAdapterChanged(enabled) }
            return
        }
        hrBluetoothAdapterOn = enabled
        if (!enabled && heartRateState.value.running)
            stopHeartRate(HeartRateFailure.CONNECTION_LOST, connectionUsable = false, trigger = "bluetooth_disabled")
        if (hrSharingIntent.method != HeartRateSharingMethod.BLUETOOTH) return
        if (!enabled) {
            hrTransportContinuity.beginOutage()
            hrTransportRecovery?.cancel()
            hrTransportSetupTimeout?.cancel()
            hrTransportStability?.cancel()
            val old = bluetoothHeartRatePeripheral
            bluetoothHeartRatePeripheral = null
            hrBleSentBase += old?.confirmedSent ?: 0L
            old?.stop()
            watchBluetoothHeartRateDeadline()
            publishHeartRateSharingState(heartRateSharingState.value.copy(advertised = false, clients = 0, subscriptions = 0))
            showHeartRateSharingNotification()
        } else if (hrTransportContinuity.expired()) {
            stopHeartRate(HeartRateFailure.SEND_FAILED, false)
            publishHeartRateSharingState(HeartRateSharingState(error = SharingError.BLUETOOTH_GATT))
        } else if (bluetoothHeartRatePeripheral == null) {
            startBluetoothHeartRateTransport()
        }
    }

    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    private fun showHeartRateSharingNotification() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("heart_rate_sharing",
            getString(R.string.hrm_share_title), NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 731, Intent(this, AirPodsService::class.java)
            .setAction("io.automated.ventures.everypods.STOP_HR_SHARING"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val open = PendingIntent.getActivity(this, 732, Intent(this, MainActivity::class.java).putExtra(io.automated.ventures.everypods.EXTRA_OPEN_HEART_RATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(731, NotificationCompat.Builder(this, "heart_rate_sharing")
            .setSmallIcon(R.drawable.ic_bluetooth).setContentTitle(getString(R.string.hrm_share_title))
            .setContentText(getString(if (heartRateSharingState.value.recovering) R.string.hrs_reconnecting
                else if (heartRateState.value.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.STALE) R.string.hrm_stale
                else if (heartRateState.value.bpm == null) R.string.hrm_waiting
                else if (hrSharingIntent.method == HeartRateSharingMethod.TICKR) R.string.hrs_tickr_sending
                else if (hrSharingIntent.method == HeartRateSharingMethod.DIRCON) R.string.dircon_ready else R.string.hrs_ble_ready)).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true)
            .addAction(R.drawable.ic_bluetooth, getString(R.string.hrm_stop), stop).build())
    }

    fun startHeartRate(forSharing: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { startHeartRate(forSharing) }
            return
        }
        if (hrCaseStorage.confirmed(BluetoothConnectionManager.connectionGeneration())) {
            stopHeartRateForCaseStorage()
            return
        }
        if (heartRateState.value.running) return
        hrGeneration++
        val currentHrSocket = BluetoothConnectionManager.getCurrentSocket()
        val connected = currentHrSocket?.isConnected == true && device?.address != null
        val supported = io.automated.ventures.everypods.utils.isAacpCapable() &&
            airpodsInstance?.model?.capabilities?.contains(
                io.automated.ventures.everypods.data.Capability.HRM) == true
        val firmware = airpodsInstance?.version3.orEmpty()
        if (firmware.isBlank()) Log.i("EveryPodsHRM", "Firmware unknown; using legacy service 19")
        heartRateDevice = device?.address
        if (!heartRateSession.start(supported, connected, aacpManager.owns || isA2dpConnected(), firmware)) {
            heartRateDevice = null
            heartRateSocket = null
            Log.i("EveryPodsHRM", "Start rejected: ${heartRateState.value.failure}")
            return
        }
        heartRateSocket = currentHrSocket
        if (!forSharing && hrSharingIntent.method == null) {
            hrMonitor.start(heartRateDevice)
        }
        heartRateWatchdog?.cancel()
        heartRateWatchdog = hrSharingScope.launch {
            while (heartRateState.value.running) {
                delay(500)
                if (device?.address != null && heartRateDevice != device?.address) {
                    stopHeartRate(HeartRateFailure.DEVICE_CHANGED, false)
                } else if (device == null || BluetoothConnectionManager.getCurrentSocket() !== heartRateSocket ||
                    heartRateSocket?.isConnected != true) {
                    val trigger = when {
                        device == null -> "device_disconnected"
                        BluetoothConnectionManager.getCurrentSocket() !== heartRateSocket -> "control_socket_replaced"
                        else -> "control_socket_closed"
                    }
                    stopHeartRate(HeartRateFailure.CONNECTION_LOST, false, trigger = trigger)
                } else if (!aacpManager.owns && !isA2dpConnected()) {
                    stopHeartRate(HeartRateFailure.NOT_OWNER)
                } else {
                    val before = heartRateState.value.status
                    heartRateSession.tick()
                    publishHeartRateSharingState(heartRateSharingState.value)
                    if (before != io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.STALE &&
                        heartRateState.value.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.STALE) {
                        wahooDiagnosticBridge?.clearReading()
                        dirconSessionController?.clearReading()
                        if (hrSharingIntent.method == HeartRateSharingMethod.DIRCON) releaseHeartRateSharingWakeLock()
                        if (before != heartRateState.value.status && heartRateSharingState.value.active) showHeartRateSharingNotification()
                    }
                    if (!heartRateState.value.running) stopHeartRate(heartRateState.value.failure, trigger = "sensor_sample_timeout")
                    if (before != heartRateState.value.status)
                        Log.i("EveryPodsHRM", "Session ${heartRateState.value.status} reason=${heartRateState.value.failure}; ${aacpManager.heartRateDiagnostics()}")
                }
            }
        }
        Log.i("EveryPodsHRM", "Session waiting; firmware=$firmware service=${heartRateState.value.serviceId}")
    }

    fun stopHeartRate(
        reason: HeartRateFailure? = null,
        connectionUsable: Boolean = true,
        source: HeartRateSource = HeartRateSource.SYSTEM,
        trigger: String = "unspecified",
    ) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { stopHeartRate(reason, connectionUsable, source, trigger) }
            return
        }
        val wasActive = heartRateActiveNow()
        if (reason != null) Log.i("EveryPodsHRM", "Session interruption reason=$reason trigger=$trigger")
        stopHeartRateInternal(reason, connectionUsable, allowSensorRecovery = true)
        // A failure may enter bounded sensor recovery: ownership survives until it really ends.
        if (wasActive && !heartRateActiveNow()) HeartRateOwnerStore.write(this, null)
        // Only a deliberate user stop suppresses the gym rule's HR for this visit; the
        // automation's own stop, Gym Mode cleanup and failures are not user overrides.
        if (reason == null && source.isUserStop && gymAutomationAttached) {
            GymAutomationCoordinator.onHeartRateStopped(this)
        }
    }

    fun stopHeartRateFrom(source: HeartRateSource) = stopHeartRate(source = source)

    private fun heartRateActiveNow() = heartRateState.value.running || heartRateSharingState.value.active ||
        heartRateState.value.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.RECOVERING

    private fun hrBootId(): String = Settings.Global.getInt(contentResolver, Settings.Global.BOOT_COUNT, -1).toString()

    /** Records [source] as the owner of the session that is live now (no-op if the start was rejected). */
    private fun recordHeartRateOwner(source: HeartRateSource) {
        if (heartRateActiveNow()) {
            HeartRateOwnerStore.write(this, HrOwnerRecord(source, hrBootId(), System.currentTimeMillis(),
                sharing = hrSharingIntent.method?.name))
        }
    }

    fun heartRateOwner(): HeartRateSource? =
        HrOwnerRecord.liveOwner(HeartRateOwnerStore.read(this), heartRateActiveNow(), hrBootId())

    /**
     * The one shared "start heart rate like the case shortcut" step: starts only the
     * explicitly selected sharing method, never picks one, and leaves a running
     * session untouched. Permission UI stays with the caller (none for background).
     * Must run on the main thread.
     */
    fun ensureHeartRateStarted(source: HeartRateSource): HrStartDecision {
        val decision = HeartRateStartPlanner.decide(
            active = heartRateActiveNow(),
            selected = HeartRateSharingPrefs.configuredMethod(this),
            dirconEnabled = BuildConfig.DIRCON_ENABLED,
            sdkInt = Build.VERSION.SDK_INT,
        ) { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        if (decision is HrStartDecision.Start) startHeartRateSharingFrom(decision.method, source)
        Log.i("EveryPodsHRM", "ensureStarted source=$source decision=${decision.javaClass.simpleName}")
        return decision
    }

    fun startHeartRateSharingFrom(method: HeartRateSharingMethod, source: HeartRateSource) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { startHeartRateSharingFrom(method, source) }
            return
        }
        startHeartRateSharing(method, gym = source == HeartRateSource.AUTOMATION || source == HeartRateSource.GYM_MODE)
        recordHeartRateOwner(source)
    }

    fun startHeartRateFrom(source: HeartRateSource) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { startHeartRateFrom(source) }
            return
        }
        if (!heartRateActiveNow()) clearHeartRateLoss()
        startHeartRate()
        recordHeartRateOwner(source)
    }

    fun switchHeartRateToMonitorOnlyFrom(source: HeartRateSource) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { switchHeartRateToMonitorOnlyFrom(source) }
            return
        }
        switchHeartRateToMonitorOnly()
        recordHeartRateOwner(source)
    }

    @Volatile private var gymAutomationAttached = false
    private var lastGymConnectionDiagnostic: String? = null
    private var gymWasConnected = false
    private val gymHrWear = HeadGestureWearState()
    private val gymHrStartGate = io.automated.ventures.everypods.automation.GymHeartRateStartGate()

    private fun gymHeartRateReady(): Boolean {
        val generation = BluetoothConnectionManager.connectionGeneration()
        return isConnected() && io.automated.ventures.everypods.utils.isAacpCapable() &&
            airpodsInstance?.model?.capabilities?.contains(Capability.HRM) == true &&
            (aacpManager.owns || isA2dpConnected()) && gymHrWear.isWorn(generation) &&
            !hrCaseStorage.confirmed(generation)
    }

    /** Connection/wear/battery callbacks drive pending starts, even with the phone locked. */
    private fun reconcileGymHeartRateReadiness(wearHint: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { reconcileGymHeartRateReadiness(wearHint) }
            return
        }
        if (!::sharedPreferences.isInitialized || !::aacpManager.isInitialized) return
        val generation = BluetoothConnectionManager.connectionGeneration()
        gymHrWear.reconcile(generation, BluetoothConnectionManager.getCurrentSocket() != null)
        val rule = io.automated.ventures.everypods.automation.GymAutomationRepository.rule(this)
        val automationJournal = io.automated.ventures.everypods.automation.GymAutomationRepository.journal(this)
        val gymConnected = isConnected()
        if (gymWasConnected && !gymConnected) {
            io.automated.ventures.everypods.automation.GymAutomationJobs.scheduleDeparture(this, "airpods_disconnected")
        }
        gymWasConnected = gymConnected
        if (rule.enabled) {
            val connection = "generation=$generation aacp=${isConnected()} audio=${runCatching { isA2dpConnected() }.getOrDefault(false)} " +
                "wearKnown=${gymHrWear.isKnown(generation)} worn=${gymHrWear.isWorn(generation)} " +
                "hrReady=${gymHeartRateReady()} gym=${GymModePrefs.isEnabled(this)} pendingAnnouncement=${automationJournal.gymAnnouncementPending}"
            if (lastGymConnectionDiagnostic != connection) {
                lastGymConnectionDiagnostic = connection
                io.automated.ventures.everypods.automation.GymAutomationDiagnostics.record(this, "connection $connection")
            }
        } else lastGymConnectionDiagnostic = null
        val needed = (rule.enabled && rule.hrActionEnabled) ||
            (GymModePrefs.isEnabled(this) && HeartRateSharingPrefs.gymAuto(this)) ||
            automationJournal.gymAnnouncementPending
        if (gymHrWear.shouldRefresh(generation, SystemClock.elapsedRealtime(), needed, isConnected(), wearHint)) {
            aacpManager.sendDataPacketForGeneration(aacpManager.createRequestNotificationPacket(), generation)
        }
        val selected = HeartRateSharingPrefs.configuredMethod(this)
        val locationOwnsGym = automationJournal.ownsGym
        if (gymHrStartGate.shouldStart(
                enabled = GymModePrefs.isEnabled(this) && HeartRateSharingPrefs.gymAuto(this) &&
                    !io.automated.ventures.everypods.automation.GymAutomationCoordinator.writingGym &&
                    !locationOwnsGym && selected != null,
                ready = gymHeartRateReady(), active = heartRateActiveNow(),
                suppressed = hrSharingIntent.suppressedForGym,
                live = heartRateState.value.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.LIVE)) {
            startHeartRateSharingFrom(selected!!, HeartRateSource.GYM_MODE)
        }
        if (gymAutomationAttached) GymAutomationCoordinator.dispatch(this,
            io.automated.ventures.everypods.automation.Event.Reconcile)
    }

    private val ancProfilesHost = object : io.automated.ventures.everypods.utils.AncProfilesManager.Host {
        override fun connectionGeneration(): Long? =
            if (::aacpManager.isInitialized && isConnected()) BluetoothConnectionManager.connectionGeneration() else null

        override fun sendMode(mode: NoiseControlMode): Boolean {
            val capabilities = airpodsInstance?.model?.capabilities ?: return false
            if (Capability.LISTENING_MODE !in capabilities) return false
            if (mode == NoiseControlMode.ADAPTIVE && Capability.ADAPTIVE_AUDIO !in capabilities) return false
            return aacpManager.sendControlCommand(
                AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value, mode.ordinal + 1)
        }
    }

    private val gymAutomationHost = object : io.automated.ventures.everypods.automation.GymAutomationHost {
        override fun airPodsReady() = isConnected() && io.automated.ventures.everypods.utils.isAacpCapable()
        override fun heartRateReady() = gymHeartRateReady()
        override fun heartRateLive() = heartRateState.value.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.LIVE
        override fun heartRateActive() = heartRateActiveNow()
        override fun gymAnnouncementReady(): Boolean =
            ::sharedPreferences.isInitialized && ::aacpManager.isInitialized &&
                sharedPreferences.getBoolean("gym_voice_announcements_enabled", true) &&
                isConnected() && isA2dpConnected() &&
                gymHrWear.isWorn(BluetoothConnectionManager.connectionGeneration())
        override fun announceGymEnabled() = announceGymModeToggle()
        override fun announceGymDisabled() = announceGymModeToggle()
        override fun heartRateOwner() = this@AirPodsService.heartRateOwner()
        // Same shared step as the case shortcut; the service still rechecks Wahoo,
        // capability and ownership and publishes failures.
        override fun ensureHeartRateStarted() = ensureHeartRateStarted(HeartRateSource.AUTOMATION)
        override fun stopHeartRateFromAutomation() = stopHeartRate(source = HeartRateSource.AUTOMATION)
    }

    private fun stopHeartRateInternal(
        reason: HeartRateFailure?,
        connectionUsable: Boolean,
        allowSensorRecovery: Boolean,
        manualStop: Boolean = reason == null,
        stopReason: io.automated.ventures.everypods.bluetooth.hrm.HeartRateStopReason? = null,
    ) {
        if (allowSensorRecovery && (hrSharingIntent.method != null || (hrMonitor.requested && !hrMonitor.suspended)) &&
            reason in setOf(HeartRateFailure.CONNECTION_LOST, HeartRateFailure.NO_DATA)) {
            recoverHeartRate(reason!!, connectionUsable)
            return
        }
        if (reason == null) clearHeartRateLoss()
        else onHeartRateLost(ended = true,
            cause = HeartRateLossCause.SHARING.takeIf { reason == HeartRateFailure.SEND_FAILED && hrSharingIntent.method != null })
        hrGeneration++
        hrTransportRecovery?.cancel()
        hrTransportRecovery = null
        hrTransportSetupTimeout?.cancel()
        hrTransportSetupTimeout = null
        hrTransportStability?.cancel()
        hrTransportStability = null
        hrTransportDeadlineWatchdog?.cancel()
        hrTransportDeadlineWatchdog = null
        hrTransportContinuity.clear()
        hrBleSentBase = 0L
        hrRecovery?.cancel()
        hrRecovery = null
        hrRecoveryCause = null
        hrSharingIntent.stop(manual = manualStop)
        hrSharingDevice = null
        hrMonitor.clear()
        hrMonitorGraceJob?.cancel()
        hrMonitorGraceJob = null
        hrSensorContinuity.clear()
        runCatching { wahooDiagnosticBridge?.stop() }
            .onFailure { Log.w("EveryPodsHRM", "TICKR cleanup failed", it) }
        wahooDiagnosticBridge = null
        runCatching { bluetoothHeartRatePeripheral?.stop() }
            .onFailure { Log.w("EveryPodsHRM", "BLE cleanup failed", it) }
        bluetoothHeartRatePeripheral = null
        runCatching { dirconSessionController?.stop() }
            .onFailure { Log.w("EveryPodsHRM", "DIRCON cleanup failed", it) }
        dirconSessionController = null
        runCatching { releaseHeartRateSharingWakeLock() }
            .onFailure { Log.w("EveryPodsHRM", "Wake lock cleanup failed", it) }
        runCatching { getSystemService(NotificationManager::class.java).cancel(731) }
            .onFailure { Log.w("EveryPodsHRM", "Notification cleanup failed", it) }
        heartRateWatchdog?.cancel()
        heartRateWatchdog = null
        heartRateSession.stop(reason, connectionUsable, stopReason)
        heartRateDevice = null
        heartRateSocket = null
        publishHeartRateSharingState(HeartRateSharingState())
        Log.i("EveryPodsHRM", "Session ${heartRateState.value.status} reason=${heartRateState.value.failure}; ${aacpManager.heartRateDiagnostics()}")
    }

    /** Storage is an ordinary end to a session, even if the final stop command cannot be delivered. */
    private fun stopHeartRateForCaseStorage() {
        if (heartRateState.value.stopReason == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStopReason.AIRPODS_IN_CASE &&
            !heartRateActiveNow()) return
        Log.i("EveryPodsHRM", "Session ended trigger=airpods_in_case")
        val wanted = wantedHeartRate()
        val told = mutableHeartRateLoss.value != null
        val report = wanted != null && (heartRateLossWatch.outage() || told)
        stopHeartRateInternal(null,
            connectionUsable = heartRateSocket === BluetoothConnectionManager.getCurrentSocket() && heartRateSocket?.isConnected == true,
            allowSensorRecovery = false, manualStop = false,
            stopReason = io.automated.ventures.everypods.bluetooth.hrm.HeartRateStopReason.AIRPODS_IN_CASE)
        HeartRateOwnerStore.write(this, null)
        // Silent when this loss was already reported, e.g. when they came out of the ears.
        if (report && wanted != null) showHeartRateLoss(HeartRateLoss(HeartRateLossCause.IN_CASE, wanted.first, wanted.second,
            held = hrLinkReady(), peerName = null, ended = true), silent = told)
    }

    private fun recoverHeartRate(reason: HeartRateFailure, connectionUsable: Boolean, expected: Boolean = false) {
        // Silence on a live link means a bud left the ear: hold the session (and its
        // sharing) until the user stops it or the AirPods disconnect.
        if (reason == HeartRateFailure.NO_DATA && connectionUsable) hrSensorContinuity.beginHold()
        else hrSensorContinuity.beginOutage()
        if (hrRecoveryCause == null) hrRecoveryCause = reason
        wahooDiagnosticBridge?.clearReading()
        dirconSessionController?.clearReading()
        heartRateSession.stop(reason, connectionUsable)
        heartRateSocket = null
        heartRateSession.markRecovering()
        heartRateWatchdog?.cancel()
        heartRateWatchdog = null
        publishHeartRateSharingState(heartRateSharingState.value.copy(recovering = true))
        if (hrSharingIntent.method != null) showHeartRateSharingNotification()
        if (!expected) onHeartRateLost()
        if (hrRecovery?.isActive == true) return
        hrRecovery = hrSharingScope.launch {
            while (hrSharingIntent.method != null || (hrMonitor.requested && !hrMonitor.suspended)) {
                if (hrSensorContinuity.expired()) break
                val target = hrSharingDevice ?: hrMonitor.target
                if (device?.address != null && device?.address != target) {
                    stopHeartRate(HeartRateFailure.DEVICE_CHANGED, false)
                    return@launch
                }
                // A command write is not a recovered session. Wait for a real
                // measurement while retaining the original absolute deadline.
                if (heartRateState.value.running) {
                    delay(500)
                    continue
                }
                delay(hrSensorContinuity.nextDelay())
                if (hrSensorContinuity.expired()) break
                // Recovery uses an existing local connection and never requests takeover.
                val linkReady = device?.address == target &&
                    BluetoothConnectionManager.getCurrentSocket()?.isConnected == true &&
                    (aacpManager.owns || isA2dpConnected())
                if (!linkReady && hrSensorContinuity.held) {
                    // A disconnect or lost ownership ends an open hold within the usual window.
                    Log.i("EveryPodsHRM", "Hold became bounded recovery trigger=link_lost")
                    hrSensorContinuity.beginOutage()
                    hrRecoveryCause = HeartRateFailure.CONNECTION_LOST
                    onHeartRateLost()
                }
                if (linkReady) {
                    startHeartRate(forSharing = hrSharingIntent.method != null)
                    if (heartRateState.value.running) {
                        hrSensorContinuity.linkRestored()
                        hrSensorContinuity.commandAccepted()
                    }
                }
            }
            // End the retry budget with the original sensor cause; do not recurse
            // into a second recovery window or replace it with a generic send error.
            Log.i("EveryPodsHRM", "Recovery ended trigger=recovery_deadline reason=${hrRecoveryCause ?: reason}")
            stopHeartRateInternal(hrRecoveryCause ?: reason, false, allowSensorRecovery = false)
        }
    }

    private fun updateHeartRateHold() {
        val active = hrSharingIntent.method != null &&
            HeartRateSharingPrefs.protectFromHandover(this)
        if (active == heartRateHoldActive) return
        heartRateHoldActive = active
        if (!active) {
            heartRateHold.clear()
            dismissHeartRateRequest()
        }
        CoroutineScope(Dispatchers.IO).launch { CrossDevice.refreshHeartRateHold() }
    }

    /** Another device that wants the AirPods by itself must wait for the user's answer here. */
    fun heartRateKeepsAirPodsFrom(peer: String): Boolean = heartRateHoldActive && heartRateHold.protectsFrom(peer)

    /** [peer] asked for the AirPods and was refused because the heart rate is shared from here. */
    fun askAboutHeartRate(peer: String) {
        if (!heartRateHold.shouldAsk(peer)) return
        Handler(Looper.getMainLooper()).post {
            if (!heartRateKeepsAirPodsFrom(peer)) return@post
            val name = peerDisplayName(peer)
            Log.i(TAG, "Heart rate hold: asking whether $name may have the AirPods")
            fun answer(action: String, code: Int) = PendingIntent.getService(this, code,
                Intent(this, AirPodsService::class.java).setPackage(packageName).setAction(action)
                    .putExtra(EXTRA_HR_PEER, peer),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val builder = heartRateAlert(getString(R.string.hr_request_title, name), getString(R.string.hr_request_text))
                .setTimeoutAfter(HR_REQUEST_TIMEOUT_MS)
                .addAction(R.drawable.ic_bluetooth, getString(R.string.hr_request_release), answer(ACTION_HR_RELEASE, 733))
                .addAction(R.drawable.ic_bluetooth, getString(R.string.hr_request_ignore), answer(ACTION_HR_IGNORE, 734))
            val shown = runCatching { showHeartRateRequestIsland(peer, name) }
                .onFailure { Log.w(TAG, "heart rate request island failed: ${it.message}") }.getOrDefault(false)
            runCatching {
                getSystemService(NotificationManager::class.java).notify(HR_REQUEST_NOTIFICATION_ID, builder.setSilent(shown).build())
            }.onFailure { Log.w(TAG, "heart rate request notification failed: ${it.message}") }
        }
    }

    private fun showHeartRateRequestIsland(peer: String, name: String): Boolean {
        val surface = PopupPolicy.computerCallSurface(
            islandOn = sharedPreferences.getBoolean("show_island_popup", true),
            sheetOn = sharedPreferences.getBoolean("show_bottom_sheet_popup", false),
            inCall = isInAnyCall(),
            locked = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked,
            sinceShownMs = null,
        )
        if (surface != PopupSurface.ISLAND || islandOpen || !Settings.canDrawOverlays(this)) return false
        infoSheet?.close()
        val island = IslandWindow(applicationContext)
        island.onRelease = { releaseHeartRateTo(peer) }
        island.onIgnore = { ignoreHeartRateRequest(peer) }
        islandWindow = island
        infoIsland = island
        heartRateRequestIsland = island
        island.show(sharedPreferences.getString("name", "AirPods Pro").toString(), 0, this,
            IslandType.HEART_RATE_REQUEST, otherDeviceName = name)
        popupShownAtMs = SystemClock.elapsedRealtime()
        return true
    }

    private fun dismissHeartRateRequest() {
        Handler(Looper.getMainLooper()).post {
            getSystemService(NotificationManager::class.java).cancel(HR_REQUEST_NOTIFICATION_ID)
            heartRateRequestIsland?.takeIf { it.isVisible }?.close()
            heartRateRequestIsland = null
        }
    }

    /**
     * "Release": [peer] is told that the AirPods are free for it. It asks again if it still wants them, so nothing
     * is lost when its sound has already stopped.
     */
    private fun releaseHeartRateTo(peer: String) {
        Log.i(TAG, "Heart rate hold: the user released the AirPods to ${peerDisplayName(peer)}")
        allowHeartRateTakeover(peer)
        heartRateLossWatch.released()
    }

    private fun ignoreHeartRateRequest(peer: String) {
        Log.i(TAG, "Heart rate hold: the user ignored ${peerDisplayName(peer)}")
        heartRateHold.ignore(peer)
        dismissHeartRateRequest()
    }

    /** The user took the AirPods by hand on [peer]. The loss is still reported here. */
    fun onHeartRateTakenByHand(peer: String) = allowHeartRateTakeover(peer)

    private fun allowHeartRateTakeover(peer: String) {
        heartRateHold.release(peer)
        dismissHeartRateRequest()
        CoroutineScope(Dispatchers.IO).launch {
            CrossDevice.refreshHeartRateHold()
            delay(io.automated.ventures.everypods.utils.peer.HeartRateHold.RELEASE_MS + 500L)
            CrossDevice.refreshHeartRateHold()
            Handler(Looper.getMainLooper()).post { resumeHeartRateIfStillHere() }
        }
    }

    /**
     * The AirPods were released, but they are here again: the other device failed, or this Android took them back
     * (2 January 2027). Only EveryPods' own link is gone, so open it and go on; if that fails, the warning shows.
     */
    private fun resumeHeartRateIfStillHere() {
        if (!isA2dpConnected() || hrLinkReady() || hrTakeBack?.isActive == true) return
        val (method, source) = wantedHeartRate() ?: return
        Log.i("EveryPodsHRM", "The AirPods are still here after a release; going on with the heart rate")
        mutableHeartRateLoss.value = HeartRateLoss(HeartRateLossCause.NO_DATA, method, source, held = true,
            peerName = null, ended = false)
        takeBackForHeartRate()
    }

    private fun heartRateAlert(title: String, text: String): NotificationCompat.Builder {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(HR_ALERT_CHANNEL_ID, getString(R.string.hr_alert_channel_name),
                NotificationManager.IMPORTANCE_HIGH).apply { enableVibration(true) })
        @OptIn(ExperimentalMaterial3Api::class)
        val open = PendingIntent.getActivity(this, 732, Intent(this, MainActivity::class.java)
            .putExtra(io.automated.ventures.everypods.EXTRA_OPEN_HEART_RATE, true)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, HR_ALERT_CHANNEL_ID)
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
    }

    /** The AirPods' control link is up and they belong to this phone. */
    private fun hrLinkReady() = BluetoothConnectionManager.getCurrentSocket()?.isConnected == true &&
        (aacpManager.owns || isA2dpConnected())

    /** Heart rate that the user wants: what is lost if it stops. Null for a one-time spoken reading or none at all. */
    private fun wantedHeartRate(): Pair<HeartRateSharingMethod?, HeartRateSource>? {
        val method = hrSharingIntent.method
        val owner = heartRateOwner()
        if (method == null && (!hrMonitor.requested || hrMonitor.suspended || owner == null)) return null
        return method to (owner ?: HeartRateSource.SYSTEM)
    }

    /** No readings (main thread). Warns after a moment, or at once when the session [ended]. */
    private fun onHeartRateLost(ended: Boolean = false, cause: HeartRateLossCause? = null) {
        if (hrTakeBack?.isActive == true) return  // it reports itself
        val (method, source) = wantedHeartRate() ?: return
        mutableHeartRateLoss.value?.let {
            if (ended) mutableHeartRateLoss.value = it.copy(ended = true)
            return
        }
        if (!heartRateLossWatch.outage()) return
        hrLossCheck?.cancel()
        if (ended) warnHeartRateLost(method, source, ended = true, cause = cause)
        else hrLossCheck = hrSharingScope.launch {
            delay(HeartRateLossWatch.WARN_AFTER_MS)
            warnHeartRateLost(method, source)
        }
    }

    private fun warnHeartRateLost(method: HeartRateSharingMethod?, source: HeartRateSource,
                                  ended: Boolean = false, cause: HeartRateLossCause? = null) {
        if (!heartRateLossWatch.due()) return
        val held = hrLinkReady()
        val peer = if (held) null else CrossDevice.holders.firstOrNull()?.let(::peerDisplayName)
        val ears = resolvedEarState()
        showHeartRateLoss(HeartRateLoss(cause ?: HeartRateLossCause.of(held, ears.worn, ears.bothInCase, peer != null),
            method, source, held, peer, ended))
    }

    private fun showHeartRateLoss(loss: HeartRateLoss, silent: Boolean = false) {
        Log.i("EveryPodsHRM", "Heart rate lost cause=${loss.cause} ended=${loss.ended} held=${loss.held} sharing=${loss.method != null}")
        dismissHeartRateRequest()
        mutableHeartRateLoss.value = loss
        if (!HeartRateSharingPrefs.warnWhenLost(this)) return
        fun action(name: String, code: Int) = PendingIntent.getService(this, code,
            Intent(this, AirPodsService::class.java).setPackage(packageName).setAction(name),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = heartRateAlert(getString(loss.titleRes()), loss.text(this)).setSilent(silent)
        // Reading without sharing needs the heart rate screen, which a tap on the alert opens.
        if (loss.canResume && loss.method != null)
            builder.addAction(R.drawable.ic_bluetooth, getString(loss.resumeRes()), action(ACTION_HR_TAKE_BACK, 735))
        if (!loss.ended) builder.addAction(R.drawable.ic_bluetooth,
            getString(if (loss.method != null) R.string.hrm_share_stop else R.string.hrm_stop),
            action("io.automated.ventures.everypods.STOP_HR_SHARING", 736))
        runCatching { getSystemService(NotificationManager::class.java).notify(HR_LOST_NOTIFICATION_ID, builder.build()) }
            .onFailure { Log.w("EveryPodsHRM", "Loss notification failed: ${it.message}") }
    }

    /** The heart rate is read but may not get out: the transport failed, or the receiver left (main thread). */
    private fun checkHeartRateSending(transportRecovering: Boolean) {
        val state = mutableHeartRateSharing.value
        if (!hrSendingWatch.broken(hrSharingIntent.method, state.advertised, transportRecovering, state.subscriptions)) {
            hrSendingCheck?.cancel()
            hrSendingCheck = null
            if (hrSharingIntent.method != null && mutableHeartRateLoss.value?.cause == HeartRateLossCause.SHARING)
                clearHeartRateLoss()
            return
        }
        if (hrSendingCheck != null) return
        hrSendingCheck = hrSharingScope.launch {
            delay(HeartRateSendingWatch.WARN_AFTER_MS)
            val (method, source) = wantedHeartRate() ?: return@launch
            if (mutableHeartRateLoss.value == null)
                showHeartRateLoss(HeartRateLoss(HeartRateLossCause.SHARING, method, source, hrLinkReady(), null, ended = false))
        }
    }

    /** Sharing that was on when Android or an update ended the app: it never starts again by itself. */
    private fun warnAboutInterruptedSharing() {
        val left = HeartRateOwnerStore.read(this) ?: return
        HeartRateOwnerStore.write(this, null)
        val method = left.sharing?.let { runCatching { HeartRateSharingMethod.valueOf(it) }.getOrNull() } ?: return
        if (left.bootId != hrBootId()) return
        showHeartRateLoss(HeartRateLoss(HeartRateLossCause.RESTARTED, method, left.source, held = true, peerName = null, ended = true))
    }

    /** [readingsBack]: readings arrive again, which says nothing about whether they get out (main thread). */
    private fun clearHeartRateLoss(readingsBack: Boolean = false) {
        heartRateLossWatch.reset()
        hrLossCheck?.cancel()
        hrLossCheck = null
        hrTakeBack?.cancel()
        hrTakeBack = null
        val loss = mutableHeartRateLoss.value ?: return
        if (readingsBack && loss.cause == HeartRateLossCause.SHARING) return
        mutableHeartRateLoss.value = null
        getSystemService(NotificationManager::class.java).cancel(HR_LOST_NOTIFICATION_ID)
    }

    /** The user has seen the warning on the heart rate screen. */
    fun dismissHeartRateLoss() {
        mutableHeartRateLoss.value = null
        getSystemService(NotificationManager::class.java).cancel(HR_LOST_NOTIFICATION_ID)
    }

    /** "Take AirPods back" or "Start again": connects them here if needed and goes on as before. */
    fun takeBackForHeartRate() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { takeBackForHeartRate() }
            return
        }
        val loss = mutableHeartRateLoss.value ?: return
        clearHeartRateLoss()
        if (!hrLinkReady()) reconnectFromSavedMac()
        hrTakeBack = hrSharingScope.launch {
            repeat(HR_TAKE_BACK_SECONDS) {
                if (hrLinkReady() && !heartRateActiveNow()) {
                    if (loss.method != null) startHeartRateSharingFrom(loss.method, loss.source)
                    else startHeartRateFrom(loss.source)
                    if (heartRateActiveNow()) return@launch
                }
                delay(1_000)
            }
            // Not back in time: say so again.
            if (heartRateState.value.status != io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.LIVE &&
                heartRateLossWatch.outage()) warnHeartRateLost(loss.method, loss.source, ended = !heartRateActiveNow())
        }
    }

    fun reconnectWahooHeartRate(): Boolean {
        if (hrSharingIntent.method != HeartRateSharingMethod.TICKR) return false
        return wahooDiagnosticBridge?.reconnect() == true
    }

    private fun onGymHeartRateChanged(enabled: Boolean) {
        val wasGymOwned = hrSharingIntent.gymOwned
        if (!enabled) {
            gymHrStartGate.reset()
            if (wasGymOwned) stopHeartRate(source = HeartRateSource.GYM_MODE)
            hrSharingIntent.gymChanged(false)
        } else {
            reconcileGymHeartRateReadiness()
        }
    }


    data class ServiceConfig(
        var deviceName: String = "AirPods",
        var earDetectionEnabled: Boolean = true,
        var conversationalAwarenessPauseMusic: Boolean = false,
        var relativeConversationalAwarenessVolume: Boolean = true,
        // Master switch — when false, all head gesture features are disabled.
        var headGesturesEnabled: Boolean = false,
        var disconnectWhenNotWearing: Boolean = false,
        var conversationalAwarenessVolume: Int = 43,
        var qsClickBehavior: String = "cycle",
        var bleOnlyMode: Boolean = false,

        // AirPods state-based takeover
        var takeoverWhenDisconnected: Boolean = true,
        var takeoverWhenIdle: Boolean = true,
        var takeoverWhenMusic: Boolean = false,
        var takeoverWhenCall: Boolean = true,

        // Phone state-based takeover
        var takeoverWhenRingingCall: Boolean = true,
        var takeoverWhenVoipAnswered: Boolean = true,
        var takeoverWhenMediaStart: Boolean = true,

        var leftSinglePressAction: StemAction = StemPressDefaults.LEFT_SINGLE,
        var rightSinglePressAction: StemAction = StemPressDefaults.RIGHT_SINGLE,

        var leftDoublePressAction: StemAction = StemPressDefaults.LEFT_DOUBLE,
        var rightDoublePressAction: StemAction = StemPressDefaults.RIGHT_DOUBLE,

        var leftTriplePressAction: StemAction = StemPressDefaults.LEFT_TRIPLE,
        var rightTriplePressAction: StemAction = StemPressDefaults.RIGHT_TRIPLE,

        var leftLongPressAction: StemAction = StemPressDefaults.LEFT_LONG,
        var rightLongPressAction: StemAction = StemPressDefaults.RIGHT_LONG,

        // Gym mode
        var gymModeEnabled: Boolean = false,
        var leftGymDoublePressAction: StemAction = StemAction.GYM_TIMER_START_STOP,
        var rightGymDoublePressAction: StemAction = StemAction.GYM_TIMER_START_STOP,
        var leftGymTriplePressAction: StemAction = StemAction.GYM_TIMER_LAP,
        var rightGymTriplePressAction: StemAction = StemAction.GYM_TIMER_LAP,
        // null = gym long-press pref unset for this bud → falls back to Controls long-press.
        var leftGymLongPressAction: StemAction? = null,
        var rightGymLongPressAction: StemAction? = null,

        // AirPods device information
        var airpodsName: String = "",
        var airpodsModelNumber: String = "",
        var airpodsManufacturer: String = "",
        var airpodsSerialNumber: String = "",
        var airpodsLeftSerialNumber: String = "",
        var airpodsRightSerialNumber: String = "",
        var airpodsVersion1: String = "",
        var airpodsVersion2: String = "",
        var airpodsVersion3: String = "",
        var airpodsHardwareRevision: String = "",
        var airpodsUpdaterIdentifier: String = "",

        // phone's mac, needed for tipi
        var selfMacAddress: String = ""
    )

    private lateinit var config: ServiceConfig
    private var gymTimerAnnouncementListener: ((GymTimer.AnnouncementEvent) -> Unit)? = null
    private val gymTimerNotificationHandler = Handler(Looper.getMainLooper())
    private var gymTimerPausedRemoval: Runnable? = null
    private val gymModeStemPressHandler = Handler(Looper.getMainLooper())
    private val gymModeStemPressLock = Any()
    private var pendingGymModeSinglePress: PendingGymModeSinglePress? = null
    private val gymModeLastMultiPressAt = mutableMapOf<AACPManager.Companion.StemPressBudType, Long>()

    private class PendingGymModeSinglePress(
        val bud: AACPManager.Companion.StemPressBudType,
        val action: StemAction
    ) {
        lateinit var runnable: Runnable
    }

    inner class LocalBinder : Binder() {
        fun getService(): AirPodsService = this@AirPodsService
    }

    /** True when [onCreate] stopped early because BLUETOOTH_CONNECT is not granted; nothing is initialized then. */
    private var stoppedWithoutBluetoothPermission = false

    private lateinit var sharedPreferencesLogs: SharedPreferences
    private lateinit var sharedPreferences: SharedPreferences
    private val packetLogKey = "packet_log"
    private val _packetLogsFlow = MutableStateFlow<Set<String>>(emptySet())
    val packetLogsFlow: StateFlow<Set<String>> get() = _packetLogsFlow

    private lateinit var telephonyManager: TelephonyManager
    private lateinit var phoneStateListener: TelephonyCallback
    private val maxLogEntries = 1000
    private val inMemoryLogs = mutableSetOf<String>()

    private var handleIncomingCallOnceConnected = false

    lateinit var bleManager: BLEManager

    private lateinit var socket: BluetoothSocket

    companion object {
        const val EXTRA_CONNECTION_GENERATION = "io.automated.ventures.everypods.extra.CONNECTION_GENERATION"
        private const val ACTION_TOGGLE_GYM_MODE = "io.automated.ventures.everypods.TOGGLE_GYM_MODE"
        private const val ACTION_CONNECT_LAST_DEVICE = "io.automated.ventures.everypods.CONNECT_LAST_DEVICE"
        private const val ACTION_TAKE_FROM_COMPUTER = "io.automated.ventures.everypods.TAKE_FROM_COMPUTER"
        private const val COMPUTER_CALL_CHANNEL_ID = "computer_in_call"
        private const val ACTION_HR_RELEASE = "io.automated.ventures.everypods.HR_RELEASE"
        private const val ACTION_HR_IGNORE = "io.automated.ventures.everypods.HR_IGNORE"
        private const val ACTION_HR_TAKE_BACK = "io.automated.ventures.everypods.HR_TAKE_BACK"
        private const val EXTRA_HR_PEER = "hr_peer"
        private const val HR_ALERT_CHANNEL_ID = "heart_rate_alerts"
        private const val HR_REQUEST_NOTIFICATION_ID = 7441
        private const val HR_LOST_NOTIFICATION_ID = 7442
        private const val HR_REQUEST_TIMEOUT_MS = 30_000L
        private const val HR_TAKE_BACK_SECONDS = 60
        /** A start stopped by a peer's heart rate sharing is tried again if that ends within this time. */
        private const val HR_BLOCKED_RETRY_MS = 60_000L
        private const val COMPUTER_CALL_NOTIFICATION_ID = 7431
        private const val TAKE_FAILED_NOTIFICATION_ID = 7432
        /** Longer than Android's 30 s connect timeout on the other device. */
        private const val MOVED_AWAY_WAIT_MS = 35_000L
        /** A linked device answers a request well within this time. */
        private const val HANDOVER_OFF_ANSWER_MS = 10_000L
        private const val COMPUTER_CALL_NOTIFICATION_TIMEOUT_MS = 60_000L
        /** Desktop apps end a call's report after up to 10 s of quiet. */
        private const val CALL_RETRY_WINDOW_MS = 20_000L
        private const val CALL_RETRY_POLL_MS = 1_000L
        private const val CALL_LINK_POLL_MS = 250L
        /** A peer snapshot waits this long for phone, Telecom and playback state, then reports unknown audio use. */
        private const val PEER_AUDIO_READ_TIMEOUT_MS = 250L
        private const val GYM_MODE_NOTIFICATION_REQUEST_CODE = 73
        private const val CONNECT_LAST_DEVICE_NOTIFICATION_REQUEST_CODE = 75
        private const val GYM_TIMER_NOTIFICATION_ID = 4
        /** Ongoing EveryPods notification, shared by the AirPods service and an idle relay receiver. */
        const val FOREGROUND_NOTIFICATION_ID = 1
        @Volatile private var runningService: AirPodsService? = null

        /**
         * Re-asserts the foreground types after [io.automated.ventures.everypods.automation.GymLocationBurst]
         * started or stopped: adds the location type while a burst is active, drops it afterwards.
         * No-op when the service is not running (it promotes itself when it starts).
         */
        fun refreshForegroundTypes() {
            val service = runningService ?: return
            Handler(Looper.getMainLooper()).post {
                if (!io.automated.ventures.everypods.automation.GymLocationBurst.active) service.locationFgsFailed = false
                runCatching { service.startForegroundNotification() }
            }
        }
        private const val GYM_TIMER_NOTIFICATION_REQUEST_CODE = 74
        private const val GYM_TIMER_NOTIFICATION_CHANNEL = "gym_timer_lock_screen"
        private const val GYM_TIMER_PAUSED_VISIBILITY_MS = 60_000L

        private fun disconnectedIntent(generation: Long) =
            Intent(AirPodsNotifications.AIRPODS_DISCONNECTED)
                .putExtra(EXTRA_CONNECTION_GENERATION, generation)

        /**
         * Cooldown after a peer-initiated drop (ACL_DISCONNECTED).
         * While `SystemClock.elapsedRealtime() < peerDropCooldownUntilMs`, auto-reconnect
         * triggers (BLE listener, ACL_CONNECTED, bonded-devices probe) skip the connect.
         * A *manual* user-initiated connect ignores this gate.
         *
         * 30 s window: long enough for the iPhone/Mac that just took over the L2CAP
         * slot to finish its own handshake without us slamming a competing connect.
         */
        const val PEER_DROP_COOLDOWN_MS: Long = 10_000L
        @Volatile @JvmStatic var peerDropCooldownUntilMs: Long = 0L
        @Volatile @JvmStatic var peerRequestedDisconnectMs: Long = 0L

        /**
         * Event-based replacement for the fragile peerRequestedDisconnectMs time-window.
         *
         * Set true in [markPeerTakeoverAttempt] (called when we receive
         * REQUEST_DISCONNECT or REQUEST_HANDOVER from the peer). Cleared by:
         *   - ACL_DISCONNECTED for the AirPods (we observed the AirPods leave us);
         *   - inbound AIRPODS_CONNECTED packet from the peer (peer confirmed ownership);
         *   - the [EXPECTING_PEER_TAKEOVER_CEILING_MS] ceiling (safety net for the
         *     case where the peer never confirms — e.g. handover silently failed);
         *   - user-initiated manual reconnect (via the same code path that clears
         *     [peerDropCooldownUntilMs]).
         *
         * When set, an ACL_DISCONNECTED arms [peerDropCooldownUntilMs] unconditionally
         * — no timing arithmetic. This handles slow takeovers (cold-connect, retry
         * escalation) that exceeded the old 6 s window, AND avoids false positives
         * from unrelated ACL drops (case, range, BT flake) outside an active takeover.
         */
        @Volatile @JvmStatic var expectingPeerTakeover: Boolean = false
        const val EXPECTING_PEER_TAKEOVER_CEILING_MS: Long = 15_000L

        // Handler + runnable used to clear the expectingPeerTakeover ceiling.
        // Placed in the companion so they're reachable from inner BroadcastReceiver
        // anonymous classes alongside the @JvmStatic flag they protect.
        @JvmStatic val takeoverFlagHandler: Handler = Handler(Looper.getMainLooper())
        @JvmStatic val clearExpectingPeerTakeoverRunnable: Runnable = Runnable {
            if (expectingPeerTakeover) {
                Log.d(TAG, "expectingPeerTakeover ceiling reached — clearing without confirmation")
                expectingPeerTakeover = false
            }
        }

        /**
         * Timestamp when we initiated a CrossDevice (RFCOMM) takeover. Used as a guard
         * window: while we are within [CROSS_DEVICE_TAKEOVER_WINDOW_MS] of this, the
         * audio-source callback must not relinquish ownership — instead it should
         * actively re-claim, because AirPods are still reporting the previous owner's
         * MAC for a short while after the handover.
         */
        const val CROSS_DEVICE_TAKEOVER_WINDOW_MS: Long = 5_000L
        @Volatile @JvmStatic var lastCrossDeviceTakeoverMs: Long = 0L

        /**
         * Timestamp when the user initiated a music takeover here (pressed play on
         * this device). Used as a guard window: a cold-connect straight from the
         * case where the AirPods were last used on ANOTHER device makes them report
         * that device's MAC as the audio source for a while. While within
         * [MUSIC_TAKEOVER_WINDOW_MS] of this, the audio-source callback must not
         * relinquish ownership — it should re-claim instead, otherwise the AirPods
         * drop us and the user has to press play a second time.
         */
        const val MUSIC_TAKEOVER_WINDOW_MS: Long = 60_000L
        @Volatile @JvmStatic var lastMusicTakeoverMs: Long = 0L

        /**
         * Timestamp of the last LOCAL takeover *intent* — stamped by [takeOver] for
         * every reason (music, call, …), unlike [lastMusicTakeoverMs] which is
         * music-only. Reason-agnostic and with no effect on routeLandPoller / AACP
         * gating, it exists solely so the X1 autonomous-connect guard
         * ([isAutonomousPeerConnect]) can tell a user/app-initiated takeover apart
         * from an OS notification / ringtone / Apple auto-switch that connects our
         * A2DP to the AirPods without any intent on our part. Reuses
         * [MUSIC_TAKEOVER_WINDOW_MS] as its freshness window.
         */
        @Volatile @JvmStatic var lastTakeoverIntentMs: Long = 0L

        /**
         * X1 guard. True when an A2DP/AACP connection to the AirPods looks like an
         * OS-initiated *autonomous* connect — a notification chime, ringtone, or Apple
         * auto-switch — rather than a takeover this device intended. Three conditions,
         * all required:
         *   1. We did NOT recently call [takeOver] (no music/cross-device/intent stamp
         *      within its window) — i.e. no local intent to grab the AirPods.
         *   2. A peer currently holds the AirPods ([CrossDevice.isAvailable]). If no peer
         *      holds them, a connect here is a legitimate cold/manual connect — keep it.
         *   3. No media is playing locally. Active local media is real intent.
         * Exception to 2: a re-dial by the phone's own Bluetooth stack inside the peer-drop
         * cooldown ([peerDropCooldownUntilMs]) is autonomous even with no peer link (seen on
         * HyperOS, no BLUETOOTH_PRIVILEGED; 23 Dec 2026).
         *
         * When true, the caller must NOT announce ownership to peers: doing so tells the
         * legitimate holder (e.g. Windows) it lost the AirPods, bounces audio, and can
         * leave a split-brain ownership state. On devices with BLUETOOTH_PRIVILEGED the
         * caller can additionally force-release A2DP; without it we can only avoid the
         * announcement and let onAudioSourceReceived relinquish naturally.
         *
         * Lives in the companion (no instance state) so the non-inner connectionReceiver
         * object can call it too.
         */
        @JvmStatic
        fun isAutonomousPeerConnect(): Boolean {
            val nowMs = System.currentTimeMillis()
            val recentTakeover =
                (nowMs - lastCrossDeviceTakeoverMs < CROSS_DEVICE_TAKEOVER_WINDOW_MS) ||
                (nowMs - lastMusicTakeoverMs < MUSIC_TAKEOVER_WINDOW_MS) ||
                (nowMs - lastTakeoverIntentMs < MUSIC_TAKEOVER_WINDOW_MS)
            if (recentTakeover) return false
            if (io.automated.ventures.everypods.utils.MediaController.getMusicActive()) return false
            // A re-dial by the phone's own Bluetooth stack inside the peer-drop cooldown
            // (HyperOS, no BLUETOOTH_PRIVILEGED; 23 Dec 2026) is autonomous even when the
            // peer link is down.
            if (SystemClock.elapsedRealtime() < peerDropCooldownUntilMs) return true
            if (!CrossDevice.isAvailable) return false
            return true
        }

        /** True while this phone is handing the AirPods to a peer (takeover expected or cooldown running). */
        @JvmStatic
        fun isYieldingToPeer(): Boolean =
            expectingPeerTakeover || SystemClock.elapsedRealtime() < peerDropCooldownUntilMs

        /**
         * Why announcements must stay quiet right now, or null. A yielding phone without
         * BLUETOOTH_PRIVILEGED keeps A2DP up, so the route gate alone would let speech through
         * (23 Dec 2026: queued case-low alert spoke right after the yield).
         */
        @JvmStatic
        fun announcementQuietReason(): String? =
            if (isYieldingToPeer()) "yielding AirPods to peer" else null

        /** After a local takeover, let the new stream establish before speaking over it. */
        const val TAKEOVER_SETTLE_MS: Long = 15_000L

        @JvmStatic
        fun takeoverSettleRemainingMs(nowMs: Long = System.currentTimeMillis()): Long {
            var remaining = 0L
            for (t in longArrayOf(lastTakeoverIntentMs, lastMusicTakeoverMs, lastCrossDeviceTakeoverMs)) {
                if (t > 0L) remaining = maxOf(remaining, TAKEOVER_SETTLE_MS - (nowMs - t))
            }
            return remaining.coerceIn(0L, TAKEOVER_SETTLE_MS)
        }

        @JvmStatic
        fun isTakeoverSettling(nowMs: Long = System.currentTimeMillis()): Boolean =
            takeoverSettleRemainingMs(nowMs) > 0L

        /**
         * How fresh a local BLE proximity snapshot must be for the ear-state resolver to
         * use it. On limited-mode devices (no AACP) ear state comes only from BLE
         * advertisements arriving every few seconds. Older than this → ignored (unknown).
         */
        const val EAR_DATA_FRESHNESS_MS: Long = 10_000L

        /**
         * Timestamp of the last A2DP profile state transition (connect or disconnect)
         * for the saved AirPods MAC. When another device performs an A2DP handover,
         * our profile state briefly bounces (1→0→1→0). MediaController uses this to
         * suppress the auto-`takeOver()` that would otherwise misfire during a
         * passive A2DP loss — i.e. when the AirPods are being taken AWAY from us.
         * Without this guard the `onPlaybackConfigChanged` edge-trigger fires during
         * the disruption (lastKnownIsMusicActive resets to false, then sees music
         * active again) and Xiaomi/Pixel fights the peer for the connection.
         */
        const val A2DP_STATE_FLUX_WINDOW_MS: Long = 2_500L
        /** Grace period for the AirPods to bring up A2DP themselves after linking. */
        const val HEADSET_LINK_MEDIA_CHECK_DELAY_MS: Long = 2_000L
        /** Peer-forwarded advert battery/wear older than this is ignored or not sent. */
        const val PEER_BATTERY_FRESH_MS: Long = 60_000L
        /** Resend an unchanged peer battery reading at most this often. */
        const val PEER_BATTERY_RESEND_MS: Long = 30_000L
        /** Time for a yielding peer to pause and close its control link before we page. */
        const val MANUAL_HANDOVER_PEER_RELEASE_MS: Long = 600L
        /** Longer than Android's 30 s A2DP connect timeout plus one coordinator retry. */
        const val MANUAL_CONTROL_LINK_WAIT_MS: Long = 75_000L

        /** Debounce for lid-open Option-1 auto-grab (see AudioLeasePrefs). */
        const val LID_AUTOCONNECT_DEBOUNCE_MS: Long = AudioLeasePrefs.LID_AUTOCONNECT_DEBOUNCE_MS
        @Volatile @JvmStatic var lastLidAutoconnectAttemptElapsedMs: Long = 0L
        @Volatile @JvmStatic var lastA2dpStateChangeMs: Long = 0L

        /**
         * Last A2DP-connected status for the AirPods MAC, refreshed by [refreshA2dpState].
         * Used as the "is another device the active sink?" gate in [connectToSocket]
         * and the BLE listener: if A2DP says we are not the sink, another device owns
         * the AirPods and we must not snatch the L2CAP slot.
         *
         * Defaults to true so we never block the very first connect after install,
         * before the proxy has reported in.
         */
        @Volatile @JvmStatic var a2dpConnectedToOurMac: Boolean = true

        /**
         * System Bluetooth turned off (or BLE-only half-on). ACL/A2DP disconnect
         * broadcasts are often missing on Xiaomi — force the same cleanup path as
         * a real ACL drop so UI / prefs / socket do not stay "Connected".
         */
        @JvmStatic
        fun clearLocalConnectionForDisabledAdapter(context: Context, adapterState: Int) {
            Log.d(
                TAG,
                "<LogCollector:Conn> BT adapter state=$adapterState — clearing local connection " +
                    "(OEM may omit ACL/A2DP disconnect when BT is toggled off)"
            )
            a2dpConnectedToOurMac = false
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit {
                putBoolean("connection_successful", false)
            }
            io.automated.ventures.everypods.utils.MediaController.resetMusicActiveState()
            context.sendBroadcast(disconnectedIntent(
                io.automated.ventures.everypods.bluetooth.BluetoothConnectionManager.connectionGeneration()
            ).apply { `package` = context.packageName })
        }
    }

    private val bleStatusListener = object : BLEManager.AirPodsStatusListener {
        @SuppressLint("NewApi")
        override fun onDeviceStatusChanged(
            device: BLEManager.AirPodsStatus, previousStatus: BLEManager.AirPodsStatus?
        ) {
            sharePeerBattery(device)
            val caseNow = SystemClock.elapsedRealtime()
            recordHeadsetUse(device)
            submitPassiveBleAvailability(device, caseNow)
            if (bleConfirmsStored(device, caseNow) && !hasFreshAacpRemovalEvidence(caseNow)) {
                invalidateRemoteCaseEvidence()
                if (bleManager.isIdentityVerified(device.address)) withdrawLocalCaseObservations()
            }
            LidAutoconnectDiagnostics.recordBleObservation(device.isLeftInEar, device.isRightInEar,
                device.isLeftCharging, device.isRightCharging, device.connectionState)

            // Two reasons to trigger a connect from the BLE listener:
            //  1) BLE reports "Disconnected" — no device has taken over, we should.
            //  2) BLE reports any non-Disconnected state but our L2CAP isn't up yet —
            //     this covers the "app started after AirPods were already connected"
            //     boot path, where ACL_CONNECTED fired before we registered. Without
            //     this fallback the app stays "disconnected" until the next physical
            //     disconnect/reconnect cycle.
            // The [connectInFlight] gate in connectToSocket prevents 5-second-interval
            // BLE ticks from spawning concurrent attempts.
            val mac = sharedPreferences.getString("mac_address", "") ?: ""
            if (!isConnected() && mac.isNotEmpty() && !connectInFlight.isHeld) {
                val now = SystemClock.elapsedRealtime()
                val cooldownActive = now < peerDropCooldownUntilMs
                // Resolve A2DP only if cooldown is clear, to avoid extra IPC.
                val a2dpOurs = if (!cooldownActive && !expectingPeerTakeover) isA2dpConnectedTo(mac) else false
                when {
                    // We just yielded to a peer that is still connecting. Without
                    // the ability to drop A2DP ourselves it still looks "ours", and
                    // a socket connect here pages the AirPods back from the peer
                    // (2026-11-21: Pixel -> Xiaomi bounced back 2 s after the
                    // Xiaomi got audio). The cooldown arms once the peer confirms.
                    expectingPeerTakeover -> Log.d(
                        TAG,
                        "<LogCollector:Conn> BLE saw AirPods but a peer is taking them over — skip reconnect"
                    )
                    cooldownActive -> Log.d(
                        TAG,
                        "<LogCollector:Conn> BLE saw AirPods but peer-drop cooldown is active (${peerDropCooldownUntilMs - now} ms left) — skip reconnect"
                    )
                    !a2dpOurs -> Log.d(
                        TAG,
                        "<LogCollector:Conn> BLE saw AirPods but local A2DP is not confirmed — skip reconnect"
                    )
                    else -> {
                        Log.d(TAG, "<LogCollector:Conn> BLE listener kicking reconnect (BLE state=${device.connectionState})")
                        val bluetoothManager = getSystemService(BluetoothManager::class.java)
                        val bluetoothAdapter = bluetoothManager.adapter
                        val bluetoothDevice = bluetoothAdapter.getRemoteDevice(mac)
                        CoroutineScope(Dispatchers.IO).launch {
                            connectToSocket(bluetoothAdapter, bluetoothDevice)
                        }
                    }
                }
            }
            Log.d(TAG, "Device status changed")
            if (this@AirPodsService::socket.isInitialized && socket.isConnected) {
                // When AACP is connected, only update case battery from BLE.
                // Bud battery comes authoritatively from AACP packets.
                updateCaseBatteryFromBLE()
                return
            }
            val leftLevel = bleManager.getMostRecentStatus()?.leftBattery ?: 0
            val rightLevel = bleManager.getMostRecentStatus()?.rightBattery ?: 0
            val caseLevel = bleManager.getMostRecentStatus()?.caseBattery
            val leftCharging = bleManager.getMostRecentStatus()?.isLeftCharging
            val rightCharging = bleManager.getMostRecentStatus()?.isRightCharging
            val caseCharging = bleManager.getMostRecentStatus()?.isCaseCharging

            batteryNotification.setBatteryDirect(
                leftLevel = leftLevel,
                leftCharging = leftCharging == true,
                rightLevel = rightLevel,
                rightCharging = rightCharging == true,
                caseLevel = caseLevel,
                caseCharging = caseCharging == true
            )
            updateBattery()
        }

        override fun onBroadcastFromNewAddress(device: BLEManager.AirPodsStatus) {
            Log.d(TAG, "New address detected")
            // The AirPods rotate their address; a first advert from a new address carries
            // battery too, but only this callback fires for it.
            sharePeerBattery(device)
            submitPassiveBleAvailability(device, SystemClock.elapsedRealtime())
            // New address often means the case opened and rotated its MAC.
            // Refresh the case battery from the new advertisement.
            updateCaseBatteryFromBLE()
        }

        override fun onLidStateUnknown() {
            LidAutoconnectDiagnostics.logEvent("lid_unknown", mapOf("reason" to "ble_silent"))
            // Preserve only the existing bounded intent, never an indefinite open state.
            val deadline = passiveRecoveryDeadlineMs
            lidAutoconnectHandler.postDelayed({
                if (passiveRecoveryDeadlineMs == deadline &&
                    SystemClock.elapsedRealtime() >= deadline) {
                    lidOpenState = false
                    cancelPendingLidAutoconnect("lid_unknown_expired", expire = true)
                    CrossDevice.cancelPassiveAcquisition()
                }
            }, (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        }

        override fun onLidStateChanged(
            lidOpen: Boolean,
        ) {
            invalidateRemoteCaseEvidence()
            val status = bleManager.getMostRecentStatus()
            val now = SystemClock.elapsedRealtime()
            val aacpStored = confirmedAacpCaseStorage()
            val bleStored = status?.let { bleConfirmsStored(it, now) } == true && !hasFreshAacpRemovalEvidence(now)
            if (!lidOpen && bleStored && status?.let { bleManager.isIdentityVerified(it.address) } == true) {
                withdrawLocalCaseObservations()
            }
            val retainRecovery = !lidOpen && LidAutoconnectPolicy.preserveRecoveryAfterClose(
                now, passiveRecoveryDeadlineMs, aacpStored || bleStored,
            )
            lidOpenState = lidOpen || retainRecovery
            if (lidOpen) {
                status?.observedAtElapsedMs?.let { lastBlePassiveEvidenceMs = it }
                status?.let(::publishRemoteCaseObservation)
                Log.d(TAG, "Lid opened")
                LidAutoconnectDiagnostics.logEvent("lid_open", mapOf(
                    "feature" to AudioLeasePrefs.isFeatureEnabled(sharedPreferences),
                    "policyRevision" to AudioLeasePrefs.policySnapshot(sharedPreferences).revision,
                    "holder" to AudioLeasePrefs.isLeaseHolder(sharedPreferences),
                    "shared" to (CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()),
                    "peerHolding" to CrossDevice.isAvailable,
                    "macPresent" to macAddress.isNotBlank(),
                ))
                lidOtherOwnerNotifiedForOpen = false
                if (PopupPolicy.isPuttingAway(now, maxOf(bleManager.lastWornElapsedMs, lastWornOnLinkMs), lidClosedAtMs)) {
                    Log.d(TAG, "Lid opened to put the AirPods away: no popup")
                } else {
                    caseOpenedAtMs = now
                    showPopupFor(PopupEvent.CASE_OPENED)
                }
                // Try to update case battery immediately. If the BLE packet just arrived
                // it may not yet have a valid level (0xFF); updateCaseBatteryFromBLE()
                // will also be called from onDeviceStatusChanged / onBatteryChanged on
                // every subsequent scan result until a valid level is seen.
                if (this@AirPodsService::socket.isInitialized && socket.isConnected) {
                    updateCaseBatteryFromBLE()
                } else {
                    // Not connected via AACP — update everything from BLE.
                    val ble          = bleManager.getMostRecentStatus()
                    val leftLevel    = ble?.leftBattery ?: 0
                    val rightLevel   = ble?.rightBattery ?: 0
                    val caseLevel    = ble?.caseBattery
                    val leftCharging  = ble?.isLeftCharging
                    val rightCharging = ble?.isRightCharging
                    val caseCharging  = ble?.isCaseCharging

                    batteryNotification.setBatteryDirect(
                        leftLevel    = leftLevel,
                        leftCharging = leftCharging == true,
                        rightLevel   = rightLevel,
                        rightCharging = rightCharging == true,
                        caseLevel    = caseLevel,
                        caseCharging = caseCharging == true
                    )
                    sendBatteryBroadcast()
                }
                // Option 1: schedule leaseholder lid auto-grab (flag-gated). Never
                // sets manual=true — existing ACL/A2DP → L2CAP pipeline handles that.
                maybeScheduleLidAutoconnect()
            } else {
                Log.d(TAG, "Lid closed")
                lidClosedAtMs = now
                LidAutoconnectDiagnostics.logEvent("lid_closed", mapOf("reason" to "ble_lid_closed"))
                if (retainRecovery) {
                    LidAutoconnectDiagnostics.logEvent("lid_closed_recovery_retained",
                        mapOf("remainingMs" to passiveRecoveryDeadlineMs - SystemClock.elapsedRealtime()))
                } else {
                    cancelPendingLidAutoconnect("lid_closed")
                    CrossDevice.cancelPassiveAcquisition()
                }
                lidOtherOwnerNotifiedForOpen = false
            }
        }

        override fun onEarStateChanged(
            device: BLEManager.AirPodsStatus, leftInEar: Boolean, rightInEar: Boolean
        ) {
            invalidateRemoteCaseEvidence()
            Log.d(TAG, "Ear state changed - Left: $leftInEar, Right: $rightInEar")
            LidAutoconnectDiagnostics.logEvent("ble_ear_state", mapOf("left" to leftInEar, "right" to rightInEar))
            if (leftInEar || rightInEar) lastBlePassiveEvidenceMs = device.observedAtElapsedMs
            if (leftInEar || rightInEar) publishRemoteCaseObservation(device)
            submitPassiveBleAvailability(device, SystemClock.elapsedRealtime())
            gestureHandler.post { reconcileHeadGestures(wearHint = true) }
            reconcileGymHeartRateReadiness(wearHint = true)
            sharePeerBattery(device)
            if (leftInEar || rightInEar) {
                val settling = isTakeoverSettling()
                io.automated.ventures.everypods.utils.BatteryAlertWatcher.checkAndMaybeAlert(
                    this@AirPodsService,
                    batteryNotification.getBatteryForAlerts(),
                    true,
                    takeoverSettling = settling
                )
                if (settling) scheduleBatteryAlertRecheckAfterSettle()
                scheduleStartupBatteryAlertAfterInEar()
            }

            // In BLE-only mode, ear detection is purely based on BLE data
            if (config.bleOnlyMode) {
                Log.d(TAG, "BLE-only mode: ear detection from BLE data")
            }
        }

        override fun onBatteryChanged(device: BLEManager.AirPodsStatus) {
            sharePeerBattery(bleManager.getMostRecentStatus())
            if (this@AirPodsService::socket.isInitialized && socket.isConnected) {
                updateCaseBatteryFromBLE()
                return
            }
            val leftLevel = bleManager.getMostRecentStatus()?.leftBattery ?: 0
            val rightLevel = bleManager.getMostRecentStatus()?.rightBattery ?: 0
            val caseLevel = bleManager.getMostRecentStatus()?.caseBattery
            val leftCharging = bleManager.getMostRecentStatus()?.isLeftCharging
            val rightCharging = bleManager.getMostRecentStatus()?.isRightCharging
            val caseCharging = bleManager.getMostRecentStatus()?.isCaseCharging

            batteryNotification.setBatteryDirect(
                leftLevel = leftLevel,
                leftCharging = leftCharging == true,
                rightLevel = rightLevel,
                rightCharging = rightCharging == true,
                caseLevel = caseLevel,
                caseCharging = caseCharging == true
            )
            updateBattery()
            Log.d(TAG, "Battery changed")
        }

        override fun onDeviceDisappeared() {
            Log.d(TAG, "All disappeared")
            updateCaseBatteryFromBLE()
        }
    }

    /**
     * Forward the most recent case battery from BLE to [batteryNotification] and
     * broadcast it to the UI. Called from BLE callbacks when the AACP socket is
     * connected (so bud levels come from AACP, but case level only from BLE).
     *
     * Uses `getMostRecentStatus()` which returns the latest scan result across
     * ALL known addresses, so it picks up the new MAC the case advertises after
     * the lid opens even if `onBroadcastFromNewAddress` hasn't had time to run yet.
     */
    private fun updateCaseBatteryFromBLE() {
        val status = bleManager.getMostRecentStatus()
        val level = status?.caseBattery
        val charging = status?.isCaseCharging == true
        Log.d(TAG, "updateCaseBatteryFromBLE: level=$level charging=$charging")
        batteryNotification.updateCaseBattery(caseLevel = level, caseCharging = charging)
        updateBattery()
    }


    fun isBluetoothSocketExempted(): Boolean {
        return try {
            BluetoothSocket::class.java.declaredConstructors // will throw if still blocked
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }


    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag", "HardwareIds")
    override fun onCreate() {
        super.onCreate()
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            // Revoking the permission kills the app, and Android then restarts this sticky service
            // without the check it makes on a normal start. The Bluetooth calls below would throw.
            // The app starts a new instance once the permission is granted again.
            stoppedWithoutBluetoothPermission = true
            Log.w(StartupGate.TAG, "service onCreate without BLUETOOTH_CONNECT, stopping")
            startForegroundNotification()
            stopSelf()
            return
        }
        // Exempts the hidden BluetoothSocket constructors; needed before any AACP connection.
        System.loadLibrary("bluetooth_socket")
        runningService = this
        io.automated.ventures.everypods.automation.GymAutomationDiagnostics.record(this,
            "service created ${io.automated.ventures.everypods.automation.GymAutomationDiagnostics.environment(this)}")
        LidAutoconnectDiagnostics.logEvent("service_start")
        Handler(Looper.getMainLooper()).post {
            gymAutomationAttached = true
            io.automated.ventures.everypods.automation.GymAutomationCoordinator.attach(this, gymAutomationHost)
            io.automated.ventures.everypods.utils.AncProfilesManager.attach(this, ancProfilesHost)
            hrSharingScope.launch {
                io.automated.ventures.everypods.bluetooth.BluetoothConnectionManager.state.collect {
                    reconcileGymHeartRateReadiness()
                    io.automated.ventures.everypods.utils.AncProfilesManager.onConnectionChanged(this@AirPodsService)
                }
            }
        }
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.addObserver(hrProcessObserver)
        WahooDiagnosticBridge.resetInterruptedSession(this)
        runCatching { warnAboutInterruptedSharing() }
            .onFailure { Log.w("EveryPodsHRM", "Interrupted session check failed: ${it.message}") }
        getSystemService(NotificationManager::class.java).cancel(731)
        Log.i(
            StartupGate.TAG,
            "service onCreate pid=${android.os.Process.myPid()} btConnect=${
                checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
            }"
        )
        Log.i(TAG, "lib exempt worked: ${isBluetoothSocketExempted()}")
        // W5: log battery-optimization state only. Do NOT startActivity here —
        // ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS with NEW_TASK during onCreate
        // races MainActivity's first bind and leaves home stuck on "Starting…" until
        // force-stop. MainActivity prompts after bind + first frame (activity-owned).
        try {
            val pm = getSystemService(POWER_SERVICE) as android.os.PowerManager
            val isExempt = pm.isIgnoringBatteryOptimizations(packageName)
            Log.i(TAG, "W5 startup power state: battExempt=$isExempt doze=${pm.isDeviceIdleMode}")
            Log.i(StartupGate.TAG, "service power state battExempt=$isExempt (prompt is activity-owned)")
        } catch (e: Exception) { Log.w(TAG, "W5 battery state check failed: ${e.message}") }

        // Call startForeground BEFORE heavy init. startForegroundService requires
        // startForeground within the system timeout; typed connectedDevice for
        // Android 14+ / targetSdk 34+.
        startForegroundNotification()

        sharedPreferencesLogs = getSharedPreferences("packet_logs", MODE_PRIVATE)

        // Builds up to 1.3.1 saved the AirPods' keys here: remove them before anything can show the log.
        val savedLogs = sharedPreferencesLogs.getStringSet(packetLogKey, emptySet()) ?: emptySet()
        val cleanLogs = AirPodsKeyRedaction.withoutKeys(savedLogs)
        if (cleanLogs.size != savedLogs.size) sharedPreferencesLogs.edit { putStringSet(packetLogKey, cleanLogs) }
        inMemoryLogs.addAll(cleanLogs)
        _packetLogsFlow.value = inMemoryLogs.toSet()

        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)
        GymTimer.setPreparationCountdownEnabled(GymModePrefs.preparationCountdownEnabled(this))
        HeadGesturePrefs.migrate(sharedPreferences)
        initializeConfig()

        aacpManager = AACPManager()
        // Long-lived A2DP proxy so we can gate auto-reconnect on whether *this*
        // phone is the active audio sink for the AirPods. If another device owns
        // the sink, we must not snatch the L2CAP slot.
        acquireA2dpProxy()
        // Gate the L2CAP_CONNECTED broadcast on a real AACP frame from the peer.
        // AACPManager.receivePacket calls signalReceived() on the first valid frame.
        aacpManager.handshakeAckSource = io.automated.ventures.everypods.bluetooth.connection.DeferredHandshakeAckSource()
        initializeAACPManagerCallback()

        sharedPreferences.registerOnSharedPreferenceChangeListener(this)
        AnnouncementCoordinator.addSpeechStartListener(announcementSpeechStartListener)
        startNotifListenerWatchdog()
        startStaleNotificationCleanup()

        // Sync OS mic state + play confirmation sound when the user mutes/unmutes
        // from inside the VoIP app (Teams in-app button). Without this, pressing
        // the in-app button and then the stem would desync the two mute states.
        CallNotifListener.onMuteStateChanged = { muted ->
            if (isInAnyCall()) applyMuteStateFromAppNotif(muted)
        }
        CallNotifListener.onCallStateChanged = { ringing, active ->
            setupStemActions()
            if (!ringing && !active) {
                handleIncomingCallOnceConnected = false
                releaseOwnMicMuteAfterCall()
            }
            onVoipSignalsChanged()
            // The one controller owns incoming, active, announcement and ordinary contexts.
            reconcileHeadGestures()
        }

        localMac = config.selfMacAddress
        if (localMac.isEmpty()) {
            if (checkSelfPermission("android.permission.LOCAL_MAC_ADDRESS") == PackageManager.PERMISSION_GRANTED) {
                val bluetoothManager = getSystemService(BluetoothManager::class.java)
                val bluetoothAdapter = bluetoothManager.adapter
                localMac = bluetoothAdapter.address
            }
            config.selfMacAddress = localMac
            sharedPreferences.edit {
                putString("self_mac_address", localMac)
            }
        }

        ServiceManager.setService(this)
        // Experiment: keep Automatic Connection firmware pref OFF (easy revert: AutomaticConnection.FORCE_OFF).
        sharedPreferences.edit {
            putBoolean("automatic_connection_ctrl_cmd", false)
        }

        // startForegroundNotification() already ran at the top of onCreate.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            initGestureDetector()
            gestureControllerRunning = true
            gestureHandler.post(gestureTick)
        } else {
            gestureDetector = null
            config.headGesturesEnabled = false
            sharedPreferences.edit {
                putBoolean("head_gestures_enabled", false)
                putBoolean("head_gestures_answer_call", false)
                putBoolean("head_gestures_mute_call", false)
                putBoolean("head_gestures_stop_announcement", false)
                putBoolean("head_gestures_gym_timer", false)
            }
            Log.d(TAG, "Head gestures disabled as device is running Android 9 or below")
        }

        bleManager = BLEManager(this)
        bleManager.setAirPodsStatusListener(bleStatusListener)
        // hrProcessObserver's onResume may have fired before bleManager existed.
        if (androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
                .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) bleManager.onAppForeground()

        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)

        with(sharedPreferences) {
            edit {
                if (!contains("conversational_awareness_pause_music")) putBoolean(
                    "conversational_awareness_pause_music", false
                )
                if (!contains("personalized_volume")) putBoolean("personalized_volume", false)
                if (!contains("automatic_ear_detection")) putBoolean(
                    "automatic_ear_detection", true
                )
                if (!contains("long_press_nc")) putBoolean("long_press_nc", true)
                if (!contains("single_anc")) putBoolean("single_anc", true)
                if (!contains("long_press_transparency")) putBoolean(
                    "long_press_transparency", true
                )
                if (!contains("relative_conversational_awareness_volume")) putBoolean(
                    "relative_conversational_awareness_volume", true
                )
                if (!contains("long_press_adaptive")) putBoolean("long_press_adaptive", true)
                if (!contains("loud_sound_reduction")) putBoolean("loud_sound_reduction", true)
                if (!contains("long_press_off")) putBoolean("long_press_off", false)
                if (!contains("volume_control")) putBoolean("volume_control", true)
                if (!contains("head_gestures")) putBoolean("head_gestures", true)
                if (!contains("disconnect_when_not_wearing")) putBoolean(
                    "disconnect_when_not_wearing", false
                )

                // AirPods state-based takeover — handover is the core feature, so
                // fresh installs get all takeover toggles on by default. (These four
                // need AACP to act, so they are inert on limited-mode devices.)
                if (!contains("takeover_when_disconnected")) putBoolean(
                    "takeover_when_disconnected", true
                )
                if (!contains("takeover_when_idle")) putBoolean("takeover_when_idle", true)
                if (!contains("takeover_when_music")) putBoolean("takeover_when_music", true)
                if (!contains("takeover_when_call")) putBoolean("takeover_when_call", true)

                // Phone state-based takeover — handover (media-start + ringing-call)
                // is the core feature, so fresh installs get it on by default.
                if (!contains("takeover_when_ringing_call")) putBoolean(
                    "takeover_when_ringing_call", true
                )
                if (!contains("takeover_when_media_start")) putBoolean(
                    "takeover_when_media_start", true
                )

                // Answering a VoIP call used to follow the ringing-call switch: an update keeps that choice.
                if (!contains("takeover_when_voip_answered")) putBoolean(
                    "takeover_when_voip_answered",
                    !contains("handover_defaults_v2") ||
                        sharedPreferences.getBoolean("takeover_when_ringing_call", true)
                )

                // Handover master switch — core feature; fresh installs get it ON.
                // Missing key only (never overwrite an explicit false).
                if (!contains("cross_device_enabled")) putBoolean("cross_device_enabled", true)

                // One-time migration: existing installs had these two defaulting to
                // false. On a limited-mode (non-AACP) device the toggle is otherwise
                // unreachable, so flip them on once. The surfaced UI lets the user
                // turn handover back off afterward.
                if (!contains("handover_defaults_v2")) {
                    putBoolean("takeover_when_ringing_call", true)
                    putBoolean("takeover_when_media_start", true)
                    putBoolean("handover_defaults_v2", true)
                }

                if (!contains("adaptive_strength")) putInt("adaptive_strength", 51)
                if (!contains("tone_volume")) putInt("tone_volume", 75)
                if (!contains("conversational_awareness_volume")) putInt(
                    "conversational_awareness_volume", 43
                )

                if (!contains("qs_click_behavior")) putString("qs_click_behavior", "cycle")
                if (!contains("name")) putString("name", "AirPods")

                // Controls stem-press defaults: missing keys only, from the single
                // source of truth (StemPressDefaults).
                StemPressDefaults.allDefaults.forEach { (key, action) ->
                    if (!contains(key)) putString(key, action.name)
                }

            }
        }

        AudioLeasePrefs.ensureDefaultEnabled(sharedPreferences)
        initializeConfig()

        externalBroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == "io.automated.ventures.everypods.SET_ANC_MODE") {
                    if (intent.hasExtra("mode")) {
                        val mode = intent.getIntExtra("mode", -1)
                        if (mode in 1..4) {
                            aacpManager.sendControlCommand(
                                AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
                                mode
                            )
                        }
                    } else {
                        val currentMode = ancNotification.status
                        val configByte = sharedPreferences.getInt("long_press_byte", 0b0111)
                        val allowOffModeValue =
                            aacpManager.getControlCommandStatus(AACPManager.Companion.ControlCommandIdentifiers.ALLOW_OFF_OPTION)
                        val allowOffMode =
                            allowOffModeValue?.value?.takeIf { it.isNotEmpty() }?.get(0) == 0x01.toByte() || sharedPreferences.getBoolean("off_listening_mode", true)
                        val nextMode = getNextMode(currentMode = currentMode, configByte = configByte, allowOffMode)

                        aacpManager.sendControlCommand(
                            AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
                            nextMode
                        )
                        Log.d(
                            TAG,
                            "Cycling ANC mode from $currentMode to $nextMode"
                        )
                    }
                } else  if (intent?.action == "io.automated.ventures.everypods.CONVO_DETECT") {
                    if (intent.hasExtra("enabled")) {
                        val enabled = intent.getBooleanExtra("enabled", false)
                        aacpManager.sendControlCommand(
                            AACPManager.Companion.ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value,
                            enabled
                        )
                    }
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(externalBroadcastReceiver, externalBroadcastFilter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(
                externalBroadcastReceiver, externalBroadcastFilter
            )
        }
        val audioManager = this@AirPodsService.getSystemService(AUDIO_SERVICE) as AudioManager
        MediaController.initialize(
            audioManager, this@AirPodsService.getSharedPreferences(
                "settings", MODE_PRIVATE
            ),
            this@AirPodsService
        )
        PlaybackHold.wornProvider = { resolvedEarState().worn }
        PlaybackHold.init(
            this@AirPodsService, audioManager, this@AirPodsService.getSharedPreferences(
                "settings", MODE_PRIVATE
            )
        )
        io.automated.ventures.everypods.presentation.overlays.HoldOverlayController.start(this@AirPodsService)
        Log.d(TAG, "Initializing CrossDevice")
        CrossDevice.init(this@AirPodsService)
        CrossDevice.setPassiveAcquisitionReadyListener { ready ->
            Handler(Looper.getMainLooper()).post {
                val binding = audioPeerGrantBridge.ready(ready)
                if (binding == null || binding.intentId != passiveRecoveryDeadlineMs) {
                    LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "stale_peer_grant"))
                    return@post
                }
                if (offlineAudioCoordinator.snapshot.intent?.id == binding.intentId &&
                    offlineAudioCoordinator.snapshot.phase == io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Phase.COORDINATING) {
                    offlineAudioDriver.onCoordinationChanged(binding.intentId)
                    return@post
                }
                // A grant without a matching coordinating audio intent is stale.
                audioPeerGrantBridge.cancel(binding.intentId)
                LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "grant_without_audio_intent"))
            }
        }

        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)
        macAddress = sharedPreferences.getString("mac_address", "") ?: ""

        telephonyManager = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        phoneStateListener = object: TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                when (state) {
                    TelephonyManager.CALL_STATE_RINGING -> {
                        telephonyCallIsVoip = telecomCallIsVoip()
                        Log.d(TAG, "Call state: RINGING voip=$telephonyCallIsVoip")
                        if (!telephonyCallIsVoip) callLinkRepair.onRinging()
                        reconcileHeadGestures()
                        isCallRinging = true
                        onVoipSignalsChanged()
                        // Re-apply the stem config now that the call is ringing. The
                        // AirPods reset stem behavior when they enter the HFP incoming-
                        // call state, so without this the single/double press is neither
                        // reported to the app nor handled natively — see OFFHOOK/IDLE.
                        setupStemActions()
                        // A VoIP call rings on every device at once: it takes the AirPods only where
                        // it is answered (onVoipSignalsChanged).
                        if (!telephonyCallIsVoip) runBlocking { takeOverForCall(voip = false, "ringing") }
                        if (config.headGesturesEnabled) {
                            handleIncomingCall()
                        }
                    }

                    TelephonyManager.CALL_STATE_OFFHOOK -> {
                        telephonyCallIsVoip = telecomCallIsVoip()
                        Log.d(TAG, "Call state: OFFHOOK voip=$telephonyCallIsVoip")
                        reconcileHeadGestures()
                        isCallRinging = false
                        isInCall = true
                        if (telephonyCallIsVoip) onVoipSignalsChanged()
                        else {
                            callLinkRepair.onAnswered()
                            watchCallLink()
                            updatePopupsForCall()
                            CrossDevice.pushSnapshotIfChanged()
                            CoroutineScope(Dispatchers.IO).launch { takeOverForCall(voip = false, "answered") }
                        }
                        warmGestureAudio()
                        setupStemActions()
                        if (config.headGesturesEnabled) {
                            handleActiveCall()
                        }
                    }

                    TelephonyManager.CALL_STATE_IDLE -> {
                        PlaybackHold.onCallEnded()
                        callLinkRepair.onCallEnded()
                        watchCallLink()
                        Log.d(TAG, "Call state: IDLE")
                        reconcileHeadGestures()
                        isInCall = false
                        isCallRinging = false
                        telephonyCallIsVoip = false
                        onVoipSignalsChanged()
                        reconcileHeadGestures()
                        stopMutedReminder()
                        releaseOwnMicMuteAfterCall()
                        setupStemActions()
                        reconcileHeadGestures()
                    }
                }
            }
        }
        if (checkSelfPermission("android.permission.READ_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            telephonyManager.registerTelephonyCallback(mainExecutor, phoneStateListener)
        }

        val sysAudioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val modeListener = AudioManager.OnModeChangedListener { mode ->
            // First, so the reconciles below already see the new mode.
            callAudioState.onModeChanged(mode)
            Log.d(TAG, "Audio mode changed: $mode")
            if (mode == AudioManager.MODE_IN_COMMUNICATION) {
                reconcileHeadGestures()
                if (!isInCall && !isVoIPCallActive && !CallNotifListener.isVoipNotifRinging) {
                    isVoIPCallActive = true
                    Log.d(TAG, "VoIP call detected (audio mode IN_COMMUNICATION)")
                    warmGestureAudio()
                    setupStemActions()
                    if (config.headGesturesEnabled) handleActiveCall()
                }
            } else {
                if (isVoIPCallActive) {
                    isVoIPCallActive = false
                    PlaybackHold.onCallEnded()
                    Log.d(TAG, "VoIP call ended (audio mode changed to $mode)")
                    reconcileHeadGestures()
                    stopMutedReminder()
                    releaseOwnMicMuteAfterCall()
                    setupStemActions()
                    if (CallNotifListener.isVoipNotifRinging) handleIncomingCall()
                }
                reconcileHeadGestures()
            }
            onVoipSignalsChanged()
        }
        audioModeListener = modeListener
        // Registering and the first mode read are binder calls into AudioService, so they run on the audio-state
        // thread; the listener itself still runs on the main thread.
        callAudioState.start(register = {
            try {
                sysAudioManager.addOnModeChangedListener(mainExecutor, modeListener)
            } catch (e: RuntimeException) {
                Log.e(TAG, "Audio mode listener not registered", e)
            }
        }) {
            // Catch a VoIP call already in progress when the listener registered (skipped if the listener has
            // reported a mode since, as it handles that mode itself).
            gestureHandler.post {
                if (callAudioState.audioMode == AudioManager.MODE_IN_COMMUNICATION && !isInCall && !isVoIPCallActive) {
                    isVoIPCallActive = true
                    Log.d(TAG, "VoIP call already in progress at startup")
                    // Kept, but no reason to take the AirPods: the answer was before this app started.
                    communicationModeGate.alreadyOpen(SystemClock.elapsedRealtime())
                    voipAnswer.answered(localCallSignals())
                    warmGestureAudio()
                    setupStemActions()
                    if (config.headGesturesEnabled) handleActiveCall()
                }
            }
        }

        val serviceIntentFilter = IntentFilter().apply {
            addAction("android.bluetooth.device.action.ACL_CONNECTED")
            addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
            addAction("android.bluetooth.device.action.BOND_STATE_CHANGED")
            addAction("android.bluetooth.device.action.NAME_CHANGED")
            addAction("android.bluetooth.device.action.UUID")
            addAction("android.bluetooth.adapter.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.adapter.action.STATE_CHANGED")
            addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT")
            addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.a2dp.profile.action.PLAYING_STATE_CHANGED")
        }

        connectionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                Log.d(TAG, "connectionReceiver.onReceive: action=${intent?.action}")
                if (intent?.action == AirPodsNotifications.AIRPODS_CONNECTION_DETECTED) {
                    Log.d(TAG, "AIRPODS_CONNECTION_DETECTED received!")
                    device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra("device", BluetoothDevice::class.java)
                    } else {
                        intent.getParcelableExtra("device") as BluetoothDevice?
                    }

                    // Capture once: the field is mutable and a racing AIRPODS_DISCONNECTED
                    // nulls it, which crashed the IO coroutine below when it re-read `device!!`.
                    val detected = device
                    if (detected == null) {
                        Log.w(TAG, "Ignoring connection event without a device")
                        return
                    }
                    if (config.deviceName == "AirPods" && detected.name != null) {
                        config.deviceName = detected.name ?: "AirPods"
                        sharedPreferences.edit { putString("name", config.deviceName) }
                    }

//                    Log.d("AirPodsCrossDevice", CrossDevice.isAvailable.toString())
//                    if (!CrossDevice.isAvailable) {
                    Log.d(TAG, "${config.deviceName} connected")
                    CoroutineScope(Dispatchers.IO).launch {
                        val bluetoothManager = getSystemService(BluetoothManager::class.java)
                        val connected = io.automated.ventures.everypods.bluetooth.connection.connectIfStillCurrent(
                            detected, { device }
                        ) { connectToSocket(bluetoothManager.adapter, it) }
                        if (!connected) {
                            Log.d(TAG, "<LogCollector:Conn> connect skipped — device cleared or replaced since AIRPODS_CONNECTION_DETECTED")
                        }
                    }
                    Log.d(TAG, "Setting metadata")
                    setMetadatas(detected)
//                    isConnectedLocally = true
                    macAddress = detected.address
                    sharedPreferences.edit {
                        putString("mac_address", macAddress)
                    }
//                    }

                } else if (intent?.action == AirPodsNotifications.AIRPODS_DISCONNECTED) {
                    val generation = intent.getLongExtra(EXTRA_CONNECTION_GENERATION, -1L)
                    if (generation < 0L || !BluetoothConnectionManager.isCurrentConnectionGeneration(generation)) {
                        Log.d(TAG, "Ignoring stale/unscoped disconnect event generation=$generation current=${BluetoothConnectionManager.connectionGeneration()}")
                        return
                    }
                    device = null
                    sharedPreferences.edit { putBoolean("connection_successful", false) }
                    updateNotificationContent(false)
                    // Clear only the connection whose generation was captured when the
                    // disconnect source observed it; a queued old event cannot close a new socket.
                    if (!BluetoothConnectionManager.clearCurrentConnectionIfGeneration(generation)) return
                    io.automated.ventures.everypods.bluetooth.BluetoothConnectionManager.publishState(
                        io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Idle
                    )
                }
            }
        }
        val showIslandReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == "io.automated.ventures.everypods.cross_device_island") {
                    showPopupFor(PopupEvent.WORN)
                } else if (intent?.action == AirPodsNotifications.DISCONNECT_RECEIVERS) {
                    try {
                        context?.unregisterReceiver(this)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }
        }

        val showIslandIntentFilter = IntentFilter().apply {
            addAction("io.automated.ventures.everypods.cross_device_island")
            addAction(AirPodsNotifications.DISCONNECT_RECEIVERS)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(showIslandReceiver, showIslandIntentFilter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(
                showIslandReceiver, showIslandIntentFilter
            )
        }

        val deviceIntentFilter = IntentFilter().apply {
            addAction(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED)
            addAction(AirPodsNotifications.AIRPODS_DISCONNECTED)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(connectionReceiver, deviceIntentFilter, RECEIVER_NOT_EXPORTED)
            registerReceiver(bluetoothReceiver, serviceIntentFilter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(
                connectionReceiver, deviceIntentFilter
            )
            registerReceiver(bluetoothReceiver, serviceIntentFilter)
        }

        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter

        // Phase 3 fix: don't probe UUIDs at startup in shared mode. If another peer
        // is configured, calling fetchUuidsWithSdp() on the AirPods will page them
        // even if we don't immediately connect — and if the peer holds them, that
        // pages them away from the holder, disrupting their connection. In shared
        // mode, BLE discovery (constant, in background) and user intent (play button)
        // are sufficient; no proactive SDP needed. In standalone mode or when no
        // peers are configured, normal SDP/UUID discovery is safe.
        val inSharedMode = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
        if (!inSharedMode) {
            bluetoothAdapter.bondedDevices.forEach { device ->
                Log.d(TAG, "<LogCollector:Conn> Startup: calling fetchUuidsWithSdp() for ${device.address} (not in shared mode)")
                device.fetchUuidsWithSdp()
            if (device.uuids != null) {
                if (device.uuids.contains(ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a"))) {
                    bluetoothAdapter.getProfileProxy(
                        this, object : BluetoothProfile.ServiceListener {
                            @SuppressLint("NewApi")
                            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                                if (profile == BluetoothProfile.A2DP) {
                                    val connectedDevices = proxy.connectedDevices
                                    if (connectedDevices.isNotEmpty()) {
//                                        if (!CrossDevice.isAvailable) {
                                        CoroutineScope(Dispatchers.IO).launch {
                                            connectToSocket(bluetoothAdapter, device)
                                        }
                                        setMetadatas(device)
                                        macAddress = device.address
                                        sharedPreferences.edit {
                                            putString("mac_address", macAddress)
                                        }
//                                        }
                                        sendBroadcast(
                                            Intent(AirPodsNotifications.AIRPODS_CONNECTED).apply {
                                                setPackage(packageName)
                                            })
                                    }
                                }
                                bluetoothAdapter.closeProfileProxy(profile, proxy)
                            }

                            override fun onServiceDisconnected(profile: Int) {}
                        }, BluetoothProfile.A2DP
                    )
                }
            }
            }  // close forEach
        }  // close if (!inSharedMode)

//        if (!isConnectedLocally && !CrossDevice.isAvailable) {
//            clearPacketLogs()
//        }

        ensureBleScanning("onCreate")
        startBleScanWatchdog()
    }

    fun isCustomAction(
        action: StemAction?, default: StemAction?
    ): Boolean {
        return action != default
    }

    fun setupStemActions() {
        // Long press is left to the firmware (not reported to the app) only when
        // both buds use the firmware-native action (listening-mode cycle).
        val firmwareLongPress = StemPressDefaults.FIRMWARE_HANDLED_LONG_PRESS

        // During an active call, force both single and double press to be reported
        // so we can intercept them: the mute press for setMicrophoneMute() and the
        // end-call press for rejectCall(). The firmware's native HFP CHUP works for
        // telephony but Teams (and other non-Telecom VoIP apps) ignore it, so we
        // must route end-call through rejectCall() ourselves.
        val inCall = isInAnyCall()

        // Always report single press to the app so we can intercept it when an
        // announcement is playing (stop reading), and forward to normal action
        // when silent. The app handles PLAY_PAUSE via MediaController, so
        // the default behavior is identical to firmware-native handling.
        val gymMode = config.gymModeEnabled
        val singlePressCustomized = true
        val doublePressCustomized = true
        val triplePressCustomized = true
        val longPressCustomized = gymMode || isCustomAction(
            config.leftLongPressAction, firmwareLongPress
        ) || isCustomAction(
            config.rightLongPressAction, firmwareLongPress
        )
        val longPressNote = if (longPressCustomized) "" else
            " (Long=false → firmware handles long press, app gets no LONG_PRESS/resolveLongPress)"
        Log.i(
            "StemAction",
            "Setting up stem actions$longPressNote: inCall=$inCall, gymMode=$gymMode, Single=$singlePressCustomized, Double=$doublePressCustomized, Triple=$triplePressCustomized, Long=$longPressCustomized"
        )
        aacpManager.sendStemConfigPacket(
            singlePressCustomized,
            doublePressCustomized,
            triplePressCustomized,
            longPressCustomized,
        )

    }

    @ExperimentalEncodingApi
    private fun initializeAACPManagerCallback() {
        aacpManager.setPacketCallback(object : AACPManager.PacketCallback {
            @SuppressLint("MissingPermission")
            override fun onBatteryInfoReceived(batteryInfo: ByteArray) {
                // Capture evidence before audio routing changes or disconnect callbacks run.
                val hrBattery = batteryInfo.copyOf()
                val hrBatteryGeneration = BluetoothConnectionManager.connectionGeneration()
                val hrBatteryArrival = SystemClock.elapsedRealtime()
                Handler(Looper.getMainLooper()).post {
                    when (hrCaseStorage.report(hrBattery, hrBatteryGeneration, hrBatteryArrival,
                            BluetoothConnectionManager.connectionGeneration())) {
                        true -> {
                            io.automated.ventures.everypods.automation.GymAutomationJobs.scheduleDeparture(
                                this@AirPodsService, "airpods_stored")
                            invalidateRemoteCaseEvidence()
                            withdrawLocalCaseObservations()
                            if (heartRateActiveNow() || heartRateState.value.failure != null) stopHeartRateForCaseStorage()
                        }
                        false -> heartRateSession.caseStorageEnded()
                        null -> Unit
                    }
                    reconcileGymHeartRateReadiness()
                }
                batteryNotification.setBattery(batteryInfo)
                sendBroadcast(Intent(AirPodsNotifications.BATTERY_DATA).apply {
                    putParcelableArrayListExtra("data", ArrayList(batteryNotification.getBattery()))
                    setPackage(packageName)
                })
                updateBattery()
                updateNotificationContent(
                    true,
                    this@AirPodsService.getSharedPreferences("settings", MODE_PRIVATE)
                        .getString("name", device?.name),
                    batteryNotification.getBattery()
                )
                CrossDevice.sendRemotePacket(batteryInfo)
                CrossDevice.batteryBytes = batteryInfo

                for (battery in batteryNotification.getBattery()) {
                    Log.d(
                        "AirPodsParser",
                        "${battery.getComponentName()}: ${battery.getStatusName()} at ${battery.level}% "
                    )
                }

                // Only react to TRANSITIONS of the both-charging state (case
                // closed / opened). The previous unconditional call was firing
                // on every battery packet — and AACP sends 3+ battery packets
                // during initial handshake and then periodically. Each call
                // to connectAudio() invokes the hidden A2DP.connect() reflection,
                // which triggers Android's audio policy to re-evaluate routing.
                // During that re-evaluation the audio focus is briefly yanked
                // and media apps (VLC, Pocket Casts, etc.) pause.
                if (earReportAtMs != 0L && earReportGeneration == BluetoothConnectionManager.connectionGeneration()) {
                    rememberAacpInCase()
                }
                val bothChargingNow = batteryNotification.getBattery()[0].status.let { it == BatteryStatus.CHARGING || it == BatteryStatus.OPTIMIZED_CHARGING } &&
                    batteryNotification.getBattery()[1].status.let { it == BatteryStatus.CHARGING || it == BatteryStatus.OPTIMIZED_CHARGING }
                val prev = lastBothCharging
                lastBothCharging = bothChargingNow
                if (prev == null) {
                    // First battery packet after socket open. Don't touch A2DP —
                    // the audio route already matches reality (we either just
                    // took over or never had it). Subsequent transitions handle
                    // case-open and case-close events.
                } else if (bothChargingNow != prev) {
                    if (bothChargingNow) {
                        val status = bleManager.getMostRecentStatus()
                        val openLid = status?.let {
                            it.lidOpen && LidAutoconnectPolicy.isFreshBleObservation(
                                it.observedAtElapsedMs, SystemClock.elapsedRealtime())
                        } == true
                        if (openLid) {
                            // A charging report alone does not imply the lid is closed.
                            // Case opening is an intentional passive connection trigger.
                            LidAutoconnectDiagnostics.logEvent("stored_observation_deferred", mapOf("reason" to "fresh_lid_open"))
                        } else {
                            Log.d(TAG, "Battery: both pods now charging → disconnectAudio")
                            lidOpenState = false
                            cancelPendingLidAutoconnect("buds_stored")
                            CrossDevice.cancelPassiveAcquisition()
                            disconnectAudio(this@AirPodsService, device)
                        }
                    } else {
                        // Flux gate: if A2DP profile state recently changed (e.g.
                        // peer device is taking over), suppress connectAudio so we
                        // don't fight back during the handover window.
                        val fluxAgeMs = System.currentTimeMillis() - lastA2dpStateChangeMs
                        val inFlux = lastA2dpStateChangeMs > 0 && fluxAgeMs < A2DP_STATE_FLUX_WINDOW_MS
                        if (inFlux) {
                            Log.d(TAG, "Battery: case-opened transition but A2DP in flux (${fluxAgeMs}ms) — suppressing connectAudio")
                        } else {
                            submitPassiveAacpEvidence("battery_case_open")
                        }
                    }
                }
            }

            override fun onEarDetectionReceived(earDetection: ByteArray) {
                if (earDetection.size < 8) {
                    Log.w("HeadGestures", "Ignoring truncated wear report")
                    return
                }
                sendBroadcast(Intent(AirPodsNotifications.EAR_DETECTION_DATA).apply {
                    val bytes = earDetection.copyOfRange(6, 8)
                    putExtra("data", bytes)
                }.apply {
                    setPackage(packageName)
                })
                Log.d(
                    "AirPodsParser",
                    "Ear Detection: ${earDetection[6]} ${earDetection[7]}"
                )
                val generation = BluetoothConnectionManager.connectionGeneration()
                val wornMask = (if (earDetection[6] == 0x00.toByte()) 1 else 0) or
                    (if (earDetection[7] == 0x00.toByte()) 2 else 0)
                processEarDetectionChange(earDetection, firstOnLink = wearReportBaseline.isFirstOnLink(generation))
                earReportGeneration = generation
                earReportAtMs = SystemClock.elapsedRealtime()
                rememberAacpInCase()
                shareHolderEarState(earDetection, generation)
                gestureHandler.post {
                    // Sensor reports can precede the engine's Connected publication.
                    // Keep current-socket evidence; action eligibility still requires Connected.
                    gestureWear.report(generation, BluetoothConnectionManager.connectionGeneration(),
                        BluetoothConnectionManager.getCurrentSocket() != null, wornMask)
                    gymHrWear.report(generation, BluetoothConnectionManager.connectionGeneration(),
                        BluetoothConnectionManager.getCurrentSocket() != null, wornMask)
                    reconcileGymHeartRateReadiness()
                    reconcileHeadGestures()
                }
            }

            override fun onConversationAwarenessReceived(conversationAwareness: ByteArray) {
                conversationAwarenessNotification.setData(conversationAwareness)
                sendBroadcast(Intent(AirPodsNotifications.CA_DATA).apply {
                    putExtra("data", conversationAwarenessNotification.status)
                }.apply {
                    setPackage(packageName)
                })

                if (conversationAwarenessNotification.status == 1.toByte() || conversationAwarenessNotification.status == 2.toByte()) {
                    MediaController.startSpeaking()
                } else if (conversationAwarenessNotification.status == 6.toByte() ||conversationAwarenessNotification.status == 8.toByte() || conversationAwarenessNotification.status == 9.toByte()) {
                    MediaController.stopSpeaking()
                }

                Log.d(
                    "AirPodsParser",
                    "Conversation Awareness: ${conversationAwarenessNotification.status}"
                )
            }

            override fun onControlCommandReceived(controlCommand: ByteArray) {
                val command = AACPManager.ControlCommand.fromByteArray(controlCommand)
                if (command.identifier == AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value) {
                    ancNotification.setStatus(byteArrayOf(command.value.takeIf { it.isNotEmpty() }
                        ?.get(0) ?: 0x00.toByte()))
                    sendANCBroadcast()
                    updateNoiseControlWidget()
                }
            }

            override fun onOwnershipChangeReceived(owns: Boolean) {
                gestureHandler.post { reconcileHeadGestures() }
                reconcileGymHeartRateReadiness()
                if (!owns) {
                    if (heartRateState.value.running || heartRateSharingState.value.active) stopHeartRate(HeartRateFailure.NOT_OWNER)
                    Log.d(TAG, "ownership lost — Android will fire AUDIO_BECOMING_NOISY to pause the old device")
                    disconnectAudio(
                        this@AirPodsService, device
                    )
                    // Drop any pending takeover replay — we just lost the route, so
                    // a stale pendingMac shouldn't auto-resume on a later A2DP blip.
                    MediaController.cancelPendingMusicTakeover()
                    PlaybackHold.onOwnershipLost()
                    gestureHandler.post { callLinkRepair.onAirPodsLost() }
                }
            }

            override fun onOwnershipToFalseRequest(sender: String, reasonReverseTapped: Boolean) {
                val wasAudioHolder = isA2dpConnected()
                // TODO: Show a reverse button, but that's a lot of effort -- i'd have to change the UI too, which i hate doing, and handle other device's reverses too, and disconnect audio etc... so for now, just pause the audio and show the island without asking to reverse.
                // handling reverse is a problem because we'd have to disconnect the audio, but there's no option connect audio again natively, so notification would have to be changed. I wish there was a way to just "change the audio output device".
                // (20 minutes later) i've done it nonetheless :]
                val senderName =
                    aacpManager.connectedDevices.find { it.mac == sender }?.type ?: "Other device"
                Log.d(
                    TAG,
                    "other device has hijacked the connection, reasonReverseTapped: $reasonReverseTapped"
                )
                aacpManager.sendControlCommand(
                    AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value,
                    byteArrayOf(0x00)
                )
                disconnectAudio(
                    this@AirPodsService, device
                )
                // Clear any pending music-takeover replay — we just gave up ownership.
                MediaController.cancelPendingMusicTakeover()
                PlaybackHold.onOwnershipLost()
                gestureHandler.post { callLinkRepair.onAirPodsLost() }
                val inCase = areBothPodsInCase()
                if (reasonReverseTapped) {
                    Log.d(TAG, "reverse tapped (already disconnected above)")
                    disconnectedBecauseReversed = true
                    // NOTE: do NOT call disconnectAudio() again here — the prior
                    // unconditional call above already handled it. A duplicate call
                    // back-to-back through reflection caused BT-stack state confusion.
                    if (wasAudioHolder && !inCase) showPopupFor(
                        PopupEvent.MOVED_AWAY,
                        IslandType.MOVED_TO_OTHER_DEVICE,
                        reversed = true,
                        otherDeviceName = senderName
                    )
                }
                if (wasAudioHolder && !aacpManager.owns && !inCase) {
                    showPopupFor(
                        PopupEvent.MOVED_AWAY,
                        IslandType.MOVED_TO_OTHER_DEVICE,
                        reversed = reasonReverseTapped,
                        otherDeviceName = senderName
                    )
                }
            }

            override fun onShowNearbyUI(sender: String) {
                if (!isA2dpConnected()) return
                if (areBothPodsInCase()) {
                    Log.d(TAG, "Ignoring ShowNearbyUI from $sender — AirPods are in case")
                    return
                }
                val senderName =
                    aacpManager.connectedDevices.find { it.mac == sender }?.type ?: "Other device"
                showPopupFor(
                    PopupEvent.MOVED_AWAY,
                    IslandType.MOVED_TO_OTHER_DEVICE,
                    reversed = false,
                    otherDeviceName = senderName
                )
            }

            override fun onDeviceInformationReceived(deviceInformation: AACPManager.Companion.AirPodsInformation) {
                Log.d(
                    "AirPodsParser",
                    "Device Information: name: ${deviceInformation.name}, modelNumber: ${deviceInformation.modelNumber}, manufacturer: ${deviceInformation.manufacturer}, serialNumber: ${deviceInformation.serialNumber}, version1: ${deviceInformation.version1}, version2: ${deviceInformation.version2}, hardwareRevision: ${deviceInformation.hardwareRevision}, updaterIdentifier: ${deviceInformation.updaterIdentifier}, leftSerialNumber: ${deviceInformation.leftSerialNumber}, rightSerialNumber: ${deviceInformation.rightSerialNumber}, version3: ${deviceInformation.version3}"
                )
                // Store in SharedPreferences
                sharedPreferences.edit {
                    putString("airpods_name", deviceInformation.name)
                    putString("airpods_model_number", deviceInformation.modelNumber)
                    putString("airpods_manufacturer", deviceInformation.manufacturer)
                    putString("airpods_serial_number", deviceInformation.serialNumber)
                    putString("airpods_left_serial_number", deviceInformation.leftSerialNumber)
                    putString("airpods_right_serial_number", deviceInformation.rightSerialNumber)
                    putString("airpods_version1", deviceInformation.version1)
                    putString("airpods_version2", deviceInformation.version2)
                    putString("airpods_version3", deviceInformation.version3)
                    putString("airpods_hardware_revision", deviceInformation.hardwareRevision)
                    putString("airpods_updater_identifier", deviceInformation.updaterIdentifier)
                }
                // Update config
                config.airpodsName = deviceInformation.name
                config.airpodsModelNumber = deviceInformation.modelNumber
                config.airpodsManufacturer = deviceInformation.manufacturer
                config.airpodsSerialNumber = deviceInformation.serialNumber
                config.airpodsLeftSerialNumber = deviceInformation.leftSerialNumber
                config.airpodsRightSerialNumber = deviceInformation.rightSerialNumber
                config.airpodsVersion1 = deviceInformation.version1
                config.airpodsVersion2 = deviceInformation.version2
                config.airpodsVersion3 = deviceInformation.version3
                config.airpodsHardwareRevision = deviceInformation.hardwareRevision
                config.airpodsUpdaterIdentifier = deviceInformation.updaterIdentifier

                if ((heartRateState.value.running || heartRateSharingState.value.active) && airpodsInstance?.actualModelNumber != config.airpodsModelNumber)
                    stopHeartRate(HeartRateFailure.DEVICE_CHANGED, false)
                val model = AirPodsModels.getModelByModelNumber(config.airpodsModelNumber)
                if (model != null) {
                    airpodsInstance = AirPodsInstance(
                        name = config.airpodsName,
                        model = model,
                        actualModelNumber = config.airpodsModelNumber,
                        serialNumber = config.airpodsSerialNumber,
                        leftSerialNumber = config.airpodsLeftSerialNumber,
                        rightSerialNumber = config.airpodsRightSerialNumber,
                        version1 = config.airpodsVersion1,
                        version2 = config.airpodsVersion2,
                        version3 = config.airpodsVersion3,
                    )
                    if (device != null) setMetadatas(device!!)
                }
                sendBroadcast(
                    Intent(AirPodsNotifications.AIRPODS_INFORMATION_UPDATED).setPackage(
                        packageName
                    )
                )
            }

            @SuppressLint("NewApi")
            override fun onHeadTrackingReceived(headTracking: ByteArray) {
                // ~25 per second while head gestures listen: one line a minute, not one per sample (27 Nov:
                // 94,000 lines that pushed everything else out of logcat).
                headTrackingSamples++
                val nowMs = SystemClock.elapsedRealtime()
                if (nowMs - headTrackingLoggedAtMs >= 60_000L) {
                    Log.d(TAG, "onHeadTrackingReceived: active=$isHeadTrackingActive len=${headTracking.size} samples=$headTrackingSamples since last line")
                    headTrackingLoggedAtMs = nowMs
                    headTrackingSamples = 0
                }
                if (BuildConfig.DEBUG) io.automated.ventures.everypods.utils.HeadMotionRecorder.record(headTracking, SystemClock.elapsedRealtime())
                if (isHeadTrackingActive) {
                    val generation = BluetoothConnectionManager.connectionGeneration()
                    val epoch = gestureEpoch
                    val receivedAt = SystemClock.elapsedRealtime()
                    val samples = io.automated.ventures.everypods.bluetooth.HeadMotionProtocol.decodeAll(headTracking)
                    if (samples.isNotEmpty()) processHeadTrackingData(samples, generation, epoch, receivedAt)
                }
            }

            override fun onProximityKeysReceived(proximityKeys: ByteArray) {
                val keys = aacpManager.parseProximityKeysResponse(proximityKeys)
                Log.d("AirPodsParser", "Proximity keys: $keys")
                sharedPreferences.edit(commit = true) {
                    for (key in keys) {
                        Log.d("AirPodsParser", "Proximity key: ${key.key.name} (${key.value.size} bytes)")
                        putString(key.key.name, Base64.encode(key.value))
                    }
                }
                // Computers count only our AirPods' beacons once they have the keys.
                CrossDevice.shareAirPodsKeys()
            }

            override fun onStemPressReceived(stemPress: ByteArray) {
                val receivedAt = SystemClock.elapsedRealtime()
                Log.d(TAG, "onStemPressReceived: raw=${stemPress.joinToString(" ") { "%02X".format(it) }}")

                val (stemPressType, bud) = aacpManager.parseStemPressResponse(stemPress)
                Log.d(TAG, "onStemPressReceived: type=$stemPressType, bud=$bud")

                val inCall = isInAnyCall()
                Log.d(TAG, "onStemPressReceived: isInAnyCall=$inCall")

                // Handle the press first; the safety net below does an AACP socket
                // write and Telecom binder calls that would delay the mute tone.
                // Safety net: ensure stem config is sent whenever a call is
                // active. For self-managed VoIP (WhatsApp) the TelephonyManager
                // callback doesn't fire, so setupStemActions() may not have been
                // called yet. This re-applies the config so single press is
                // forwarded by the AirPods firmware.
                if (inCall) {
                    val handled = handleCallStemPress(stemPressType, receivedAt)
                    setupStemActions()
                    if (handled) {
                        Log.d(TAG, "onStemPressReceived: handled by call handler")
                        return
                    }
                }
                Log.d(TAG, "onStemPressReceived: falling through to normal actions")

                val now = SystemClock.elapsedRealtime()
                if (GymModeStemPressArbitration.suppressesSinglePressAfterMultiPress(
                        gymModeEnabled = config.gymModeEnabled,
                        lastMultiPressAtMs = gymModeLastMultiPressAt[bud],
                        nowMs = now,
                    )
                ) {
                    Log.d("AirPodsParser", "Single press consumed after Gym Mode multi-press")
                    return
                }

                if (stemPressType == StemPressType.SINGLE_PRESS && isAnnouncementAudible()) {
                    Log.d("AirPodsParser", "Single press consumed: stopping active announcement")
                    stopAnnouncement()
                    return
                }

                if (config.gymModeEnabled && stemPressType != StemPressType.SINGLE_PRESS) {
                    gymModeLastMultiPressAt[bud] = now
                    cancelPendingGymModeSinglePressIfSuperseded(bud, stemPressType)
                }

                val action = getActionFor(bud, stemPressType)
                Log.d("AirPodsParser", "$bud $stemPressType action: $action")
                action?.let {
                    if (GymModeStemPressArbitration.shouldDeferSinglePress(config.gymModeEnabled, stemPressType)) {
                        deferGymModeSinglePress(bud, it)
                    } else {
                        executeControlAction(it)
                    }
                }
            }

            override fun onAudioSourceReceived(audioSource: ByteArray) {
                Log.d(
                    "AirPodsParser",
                    "Audio source changed mac: ${aacpManager.audioSource?.mac}, type: ${aacpManager.audioSource?.type?.name}"
                )
                if (localMac!="" && (aacpManager.audioSource?.type != AACPManager.Companion.AudioSourceType.NONE && aacpManager.audioSource?.mac != localMac)) {
                    // Guard: if we just took over (via CrossDevice OR a cold music
                    // takeover here), the AirPods are still reporting the previous
                    // owner's MAC for a short while. Don't relinquish — re-assert.
                    // The music-takeover window covers a cold-connect straight from
                    // the case where the pods were last used on another device.
                    val now = System.currentTimeMillis()
                    val recentTakeover =
                        (now - AirPodsService.lastCrossDeviceTakeoverMs < AirPodsService.CROSS_DEVICE_TAKEOVER_WINDOW_MS) ||
                        (now - AirPodsService.lastMusicTakeoverMs < AirPodsService.MUSIC_TAKEOVER_WINDOW_MS)
                    if (recentTakeover) {
                        Log.d(
                            "AirPodsParser",
                            "Skipping OWNS_CONNECTION=0 during takeover window — re-asserting ownership"
                        )
                        aacpManager.sendControlCommand(
                            AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value, 1
                        )
                        aacpManager.sendMediaInformataion(localMac)
                        aacpManager.sendHijackRequest(localMac)
                        return
                    }
                    Log.d(
                        "AirPodsParser",
                        "Audio source is another device, better to give up aacp control"
                    )
                    aacpManager.sendControlCommand(
                        AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value,
                        byteArrayOf(0x00)
                    )
                    // this also means that the other device has start playing the audio, and if that's true, we can again start listening for audio config changes
//                    Log.d(TAG, "Another device started playing audio, listening for audio config changes again")
//                    MediaController.pausedForOtherDevice = false
// future me: what the heck is this? this just means it will not be taking over again if audio source doesn't change???
                }
            }

            override fun onConnectedDevicesReceived(connectedDevices: List<AACPManager.Companion.ConnectedDevice>) {
                for (device in connectedDevices) {
                    Log.d(
                        "AirPodsParser",
                        "Connected device: ${device.mac}, info1: ${device.info1}, info2: ${device.info2})"
                    )
                }
                val newDevices = connectedDevices.filter { newDevice ->
                    val notInOld =
                        aacpManager.oldConnectedDevices.none { oldDevice -> oldDevice.mac == newDevice.mac }
                    val notLocal = newDevice.mac != localMac
                    notInOld && notLocal
                }

                for (device in newDevices) {
                    Log.d(
                        "AirPodsParser",
                        "New connected device: ${device.mac}, info1: ${device.info1}, info2: ${device.info2})"
                    )
                    Log.d(
                        TAG,
                        "Sending new Tipi packet for device ${device.mac}, and sending media info to the device"
                    )
                    aacpManager.sendMediaInformationNewDevice(
                        selfMacAddress = localMac, targetMacAddress = device.mac
                    )
                    aacpManager.sendAddTiPiDevice(
                        selfMacAddress = localMac, targetMacAddress = device.mac
                    )
                }
            }

            override fun onEQPacketReceived(eqData: FloatArray) {
                sendBroadcast(
                    Intent(AirPodsNotifications.EQ_DATA).putExtra("eqData", eqData).apply {
                        setPackage(packageName)
                    })
            }

            override fun onHeartRateSample(bpm: Int, arrivedAtElapsedMs: Long) {
                if (Looper.myLooper() != Looper.getMainLooper()) {
                    val generation = hrGeneration
                    val sourceSocket = BluetoothConnectionManager.getCurrentSocket()
                    Handler(Looper.getMainLooper()).post {
                        if (generation == hrGeneration &&
                            sourceSocket === BluetoothConnectionManager.getCurrentSocket())
                            onHeartRateSample(bpm, arrivedAtElapsedMs)
                    }
                    return
                }
                if (heartRateDevice != device?.address) {
                    if (heartRateState.value.running) stopHeartRate(HeartRateFailure.DEVICE_CHANGED, false)
                    return
                }
                if (heartRateState.value.running && heartRateSocket !== BluetoothConnectionManager.getCurrentSocket()) {
                    stopHeartRate(HeartRateFailure.CONNECTION_LOST, false, trigger = "sample_socket_replaced")
                    return
                }
                if (hrSensorContinuity.expired()) {
                    stopHeartRateInternal(hrRecoveryCause ?: HeartRateFailure.NO_DATA,
                        connectionUsable = false, allowSensorRecovery = false)
                    return
                }
                val previousStatus = heartRateState.value.status
                if (heartRateSession.sample(bpm, arrivedAtElapsedMs)) {
                    if (previousStatus != io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.LIVE)
                        reconcileGymHeartRateReadiness()
                    hrSensorContinuity.sampleAccepted()
                    clearHeartRateLoss(readingsBack = true)
                    hrRecoveryCause = null
                    hrRecovery?.cancel()
                    hrRecovery = null
                    publishHeartRateSharingState(heartRateSharingState.value)
                    if (wahooDiagnosticBridge?.publish(bpm) == false) {
                        stopHeartRate(HeartRateFailure.SEND_FAILED)
                        return
                    }
                    bluetoothHeartRatePeripheral?.publish(bpm)
                    if (hrSharingIntent.method == HeartRateSharingMethod.DIRCON) {
                        val transport = dirconSessionController?.snapshot()
                        val hasActiveListener = transport?.transportPhase in setOf(
                            io.automated.ventures.everypods.bluetooth.hrm.HeartRateTransportPhase.STARTING,
                            io.automated.ventures.everypods.bluetooth.hrm.HeartRateTransportPhase.DISCOVERABLE,
                        )
                        if (transport?.active == true && hasActiveListener &&
                            heartRateState.value.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.LIVE) {
                            acquireHeartRateSharingWakeLock()
                        } else {
                            releaseHeartRateSharingWakeLock()
                        }
                    }
                    dirconSessionController?.publish(bpm)
                    if (heartRateSharingState.value.recovering && (wahooDiagnosticBridge != null || bluetoothHeartRatePeripheral != null || dirconSessionController != null)) {
                        publishHeartRateSharingState(heartRateSharingState.value.copy(
                            recovering = dirconSessionController?.snapshot()?.recovering == true,
                        ))
                        showHeartRateSharingNotification()
                    }
                    if (heartRateSharingState.value.active && previousStatus != io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.LIVE)
                        showHeartRateSharingNotification()
                    wahooDiagnosticBridge?.let { bridge ->
                        publishHeartRateSharingState(heartRateSharingState.value.copy(sent = bridge.sent))
                    }
                }
            }

            override fun onSensorDisconnected() {
                val generation = hrGeneration
                val sourceSocket = BluetoothConnectionManager.getCurrentSocket()
                Handler(Looper.getMainLooper()).post {
                    if (generation == hrGeneration &&
                        sourceSocket === BluetoothConnectionManager.getCurrentSocket() &&
                        heartRateState.value.running)
                        stopHeartRate(HeartRateFailure.CONNECTION_LOST, false, trigger = "sensor_disconnected")
                }
            }

            override fun onCustomEqReceived(customEq: CustomEq) {
                sendBroadcast(
                    Intent(AirPodsNotifications.CUSTOM_EQ_DATA)
                        .putExtra("state", customEq.state)
                        .putExtra("low",   customEq.low)
                        .putExtra("mid",   customEq.mid)
                        .putExtra("high",  customEq.high)
                        .apply { setPackage(packageName) }
                )
            }

            override fun onUnknownPacketReceived(packet: ByteArray) {
                Log.d(
                    "AACPManager",
                    "Unknown packet received: ${packet.joinToString(" ") { "%02X".format(it) }}"
                )
            }
        })
    }

    private fun getActionFor(
        bud: AACPManager.Companion.StemPressBudType, type: StemPressType
    ): StemAction? {
        return when (type) {
            StemPressType.SINGLE_PRESS -> if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftSinglePressAction else config.rightSinglePressAction
            StemPressType.DOUBLE_PRESS -> if (config.gymModeEnabled) {
                if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftGymDoublePressAction else config.rightGymDoublePressAction
            } else {
                if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftDoublePressAction else config.rightDoublePressAction
            }
            StemPressType.TRIPLE_PRESS -> if (config.gymModeEnabled) {
                if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftGymTriplePressAction else config.rightGymTriplePressAction
            } else {
                if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftTriplePressAction else config.rightTriplePressAction
            }
            StemPressType.LONG_PRESS -> {
                val normal = if (bud == AACPManager.Companion.StemPressBudType.LEFT) {
                    config.leftLongPressAction
                } else {
                    config.rightLongPressAction
                }
                val gym = if (bud == AACPManager.Companion.StemPressBudType.LEFT) {
                    config.leftGymLongPressAction
                } else {
                    config.rightGymLongPressAction
                }
                val resolved = GymModeStemPressArbitration.resolveLongPressAction(
                    config.gymModeEnabled,
                    normal,
                    gym,
                )
                Log.d(
                    "AirPodsParser",
                    "LONG_PRESS bud=$bud gymOn=${config.gymModeEnabled} controls=$normal gymMap=$gym → $resolved"
                )
                Log.i(
                    "StemAction",
                    "<LogCollector:StemAction> resolveLongPress bud=$bud gymOn=${config.gymModeEnabled} normal=$normal gym=${gym?.name ?: "unset"} result=$resolved"
                )
                resolved
            }
        }
    }

    private fun isAnnouncementAudible(): Boolean = AnnouncementCoordinator.isAudiblySpeaking()

    private fun deferGymModeSinglePress(
        bud: AACPManager.Companion.StemPressBudType,
        action: StemAction
    ) {
        val pending = PendingGymModeSinglePress(bud, action)
        pending.runnable = Runnable {
            val actionToRun = synchronized(gymModeStemPressLock) {
                if (pendingGymModeSinglePress !== pending) null
                else {
                    pendingGymModeSinglePress = null
                    pending.action
                }
            }
            actionToRun?.let(::executeControlAction)
        }
        synchronized(gymModeStemPressLock) {
            pendingGymModeSinglePress?.let { gymModeStemPressHandler.removeCallbacks(it.runnable) }
            pendingGymModeSinglePress = pending
            gymModeStemPressHandler.postDelayed(
                pending.runnable,
                GymModeStemPressArbitration.SINGLE_PRESS_DELAY_MS
            )
        }
    }

    private fun cancelPendingGymModeSinglePressIfSuperseded(
        bud: AACPManager.Companion.StemPressBudType,
        type: StemPressType
    ) {
        synchronized(gymModeStemPressLock) {
            val pending = pendingGymModeSinglePress ?: return
            if (GymModeStemPressArbitration.supersedesDeferredSinglePress(pending.bud, bud, type)) {
                gymModeStemPressHandler.removeCallbacks(pending.runnable)
                pendingGymModeSinglePress = null
            }
        }
    }

    private fun stopAnnouncement() {
        AnnouncementCoordinator.stop()
    }

    private fun executeControlAction(action: StemAction) {
        when (action) {
            StemAction.PLAY_PAUSE -> MediaController.sendPlayPause()
            StemAction.PREVIOUS_TRACK -> MediaController.sendPreviousTrack()
            StemAction.NEXT_TRACK -> MediaController.sendNextTrack()
            StemAction.DIGITAL_ASSISTANT -> {
                runCatching {
                    startActivity(Intent(this, io.automated.ventures.everypods.AssistantLaunchActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                    })
                }.onFailure { error ->
                    Log.w("AirPodsParser", "System assistant request could not start", error)
                    sendToast(getString(R.string.assistant_unavailable))
                }
            }

            StemAction.GOOGLE_VOICE_COMMAND -> {
                runCatching {
                    checkNotNull(device) { "No connected AirPods device" }
                    val locked = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked
                    Log.i("EveryPodsAssistant", "Google hands-free voice requested via headset-button long press: keyguardLocked=$locked")
                    io.automated.ventures.everypods.utils.GoogleVoiceCommand.launch(this)
                }.onFailure { error ->
                    Log.w("EveryPodsAssistant", "Google headset voice command launch failed", error)
                    sendToast(getString(R.string.google_voice_command_unavailable))
                }
            }

            StemAction.CHATGPT_VOICE -> {
                runCatching {
                    startActivity(io.automated.ventures.everypods.ChatGptVoiceLaunchActivity.intent(this))
                }.onFailure { error ->
                    Log.w("EveryPodsChatGptVoice", "ChatGPT voice launch activity could not start", error)
                    sendToast(getString(R.string.chatgpt_voice_unavailable))
                }
            }

            StemAction.CYCLE_NOISE_CONTROL_MODES -> {
                Log.d("AirPodsParser", "Cycling noise control modes")
                sendBroadcast(Intent("io.automated.ventures.everypods.SET_ANC_MODE").apply {
                    setPackage(packageName)
                })
            }

            StemAction.MUTE_CALL -> if (isInAnyCall()) toggleMicMute()

            StemAction.TOGGLE_GYM_MODE -> {
                GymModePrefs.setEnabled(this, !GymModePrefs.isEnabled(this))
            }

            StemAction.ANNOUNCE_HEART_RATE -> announceHeartRate()

            StemAction.TOGGLE_PAUSE_TRANSPARENCY -> {
                // Two independent actions: flip the listening mode (Transparency <-> Noise
                // Cancellation) from the AirPods' current mode, and send play/pause. Neither
                // waits for or depends on the other, so a player that ignores play/pause (or a
                // relay that never answers) cannot block the AirPods mode change.
                val target = if (ancNotification.status == NoiseControlMode.TRANSPARENCY.ordinal + 1)
                    NoiseControlMode.NOISE_CANCELLATION else NoiseControlMode.TRANSPARENCY
                sendBroadcast(Intent("io.automated.ventures.everypods.SET_ANC_MODE").apply {
                    setPackage(packageName)
                    putExtra("mode", target.ordinal + 1)  // wire value = ordinal + 1
                })
                runCatching { MediaController.sendPlayPause() }
                    .onFailure { Log.w("AirPodsParser", "Play/pause failed: ${it.message}") }
            }

            StemAction.GYM_TIMER_START_STOP -> {
                GymTimer.startStop()
            }
            StemAction.GYM_TIMER_LAP -> {
                GymTimer.lap()
            }
            StemAction.GYM_TIMER_RESET -> {
                GymTimer.reset()
            }
        }
    }

    private var heartRateAnnouncementJob: kotlinx.coroutines.Job? = null

    private fun announceHeartRate() {
        if (heartRateAnnouncementJob?.isActive == true) return
        heartRateAnnouncementJob = hrSharingScope.launch {
            val alreadyActive = heartRateActiveNow()
            val requestedAt = System.currentTimeMillis()
            if (!alreadyActive) startHeartRate()
            val temporaryGeneration = if (!alreadyActive && heartRateState.value.running) hrGeneration else null
            try {
                val sample = kotlinx.coroutines.withTimeoutOrNull(20_000L) {
                    heartRateState.first { it.status == io.automated.ventures.everypods.bluetooth.hrm.HeartRateStatus.LIVE &&
                        it.bpm != null && (it.sampleTimeMillis ?: 0L) >= requestedAt }
                }
                val language = AnnouncementPrefs.generatedSpeechLanguage(this@AirPodsService)
                val localized = AnnouncementPrefs.contextForLanguage(this@AirPodsService, language)
                val text = sample?.bpm?.let { localized.getString(R.string.speech_heart_rate_value, it) }
                    ?: localized.getString(R.string.speech_heart_rate_unavailable)
                announceGymText(LocalizedSpeech(text, language), AnnouncementCoordinator.Priority.CONTROL)
            } finally {
                if (temporaryGeneration != null && hrGeneration == temporaryGeneration &&
                    hrSharingIntent.method == null && heartRateActiveNow()) {
                    stopHeartRateInternal(null, connectionUsable = true,
                        allowSensorRecovery = false, manualStop = false)
                }
            }
        }
    }

    private fun announceGymModeToggle() {
        if (!sharedPreferences.getBoolean("gym_voice_announcements_enabled", true)) return
        val languageTag = AnnouncementPrefs.generatedSpeechLanguage(this)
        val localized = AnnouncementPrefs.contextForLanguage(this, languageTag)
        val text = if (config.gymModeEnabled) {
            val modeName = when (GymTimer.mode()) {
                GymTimer.Mode.COUNTDOWN -> localized.getString(R.string.speech_timer_name_countdown)
                GymTimer.Mode.STOPWATCH -> localized.getString(R.string.speech_timer_name_stopwatch)
                GymTimer.Mode.HIIT -> localized.getString(R.string.speech_timer_name_hiit)
            }
            localized.getString(R.string.speech_gym_mode_on, modeName)
        } else localized.getString(R.string.speech_gym_mode_off)
        announceGymText(LocalizedSpeech(text, languageTag), AnnouncementCoordinator.Priority.CONTROL)
    }

    /**
     * Routes gym timer announcements through the same TTS configuration as
     * notification announcements (ElevenLabs vs System TTS, language, voice).
     */
    private fun announceGymText(text: LocalizedSpeech, priority: AnnouncementCoordinator.Priority) {
        AnnouncementCoordinator.announceSpeech(this, text, priority)
    }

    /**
     * Handles a stem press during an active call. Returns true if the press was
     * consumed (mute or end-call); false otherwise (caller falls through to normal
     * stem-action handling).
     *
     * Both single and double press are forced customized during calls by
     * setupStemActions(), so the firmware no longer handles end-call natively via
     * HFP CHUP. We intercept both presses here and route end-call to rejectCall(),
     * which handles Teams and other VoIP apps that ignore HFP CHUP.
     */
    private fun handleCallStemPress(pressType: StemPressType, receivedAt: Long? = null): Boolean {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val notifRinging = CallNotifListener.isVoipNotifRinging
        val notifActive = CallNotifListener.isVoipNotifActive
        val voipRinging = !isCallRinging && !isInCall &&
            (audioManager.mode == AudioManager.MODE_RINGTONE ||
                (try { (getSystemService(TELECOM_SERVICE) as TelecomManager).isInCall } catch (_: Exception) { false } && !isVoIPCallActive))
        val isRinging = isCallRinging || voipRinging || notifRinging
        Log.d(TAG, "handleCallStemPress: pressType=$pressType, isCallRinging=$isCallRinging, isInCall=$isInCall, isVoIPCallActive=$isVoIPCallActive, audioMode=${audioManager.mode}, voipRinging=$voipRinging, notifRinging=$notifRinging, notifActive=$notifActive, isRinging=$isRinging")
        if (isRinging) {
            when (pressType) {
                StemPressType.SINGLE_PRESS -> {
                    Log.d(TAG, "handleCallStemPress: SINGLE_PRESS → answerCall() (voip=$voipRinging, notif=$notifRinging)")
                    answerCall(); return true
                }
                StemPressType.DOUBLE_PRESS -> {
                    Log.d(TAG, "handleCallStemPress: DOUBLE_PRESS → rejectCall() (voip=$voipRinging, notif=$notifRinging)")
                    rejectCall(); return true
                }
                else -> {
                    Log.d(TAG, "handleCallStemPress: unknown press type in ringing state → returning false")
                    return false
                }
            }
        }
        // Not ringing — must be an active call to proceed with mute/end.
        if (!isInCall && !isVoIPCallActive && !notifActive) {
            Log.d(TAG, "handleCallStemPress: not ringing and no active call → returning false")
            return false
        }
        // CALL_MANAGEMENT_CONFIG byte[1]: 0x02 = mute on double press (flipped), 0x03 = mute on single press (default)
        val callConfig = aacpManager.getControlCommandStatus(
            AACPManager.Companion.ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG
        )?.value
        val muteIsDoublePress = callConfig?.getOrNull(1) == 0x02.toByte()
        val isMutePress = (pressType == StemPressType.SINGLE_PRESS && !muteIsDoublePress) ||
            (pressType == StemPressType.DOUBLE_PRESS && muteIsDoublePress)
        val isEndCallPress = (pressType == StemPressType.DOUBLE_PRESS && !muteIsDoublePress) ||
            (pressType == StemPressType.SINGLE_PRESS && muteIsDoublePress)
        Log.d(TAG, "handleCallStemPress: active call mute/end, pressType=$pressType, muteIsDoublePress=$muteIsDoublePress, isMutePress=$isMutePress, isEndCallPress=$isEndCallPress")
        if (isMutePress) {
            Log.d(TAG, "handleCallStemPress: toggling mute")
            toggleMicMute(receivedAt)
            return true
        }
        if (isEndCallPress) {
            Log.d(TAG, "handleCallStemPress: ending call")
            rejectCall()
            return true
        }
        return false
    }

    // Tracks our own stem-press mute toggle so the resulting notification-update
    // echo doesn't double-chime. Some VoIP apps (Teams) post the active-call
    // notification *multiple* times in rapid succession while toggling — the
    // notification state can even flap mute→unmute→mute→unmute within 50 ms.
    // We must suppress ALL chime/state-apply within the echo window after our
    // own toggle, regardless of how many notification updates arrive.
    @Volatile private var lastSelfMuteAtMs: Long = 0L
    @Volatile private var lastSelfMuteCommanded: Boolean? = null
    private val selfMuteEchoWindowMs = 2000L

    private val muteToggleSeq = java.util.concurrent.atomic.AtomicLong()
    private val RESYNC_CHECK_MS = 1500L
    private val MIC_MUTE_RELEASE_CHECK_MS = 500L
    private val MIC_MUTE_RELEASE_CHECKS = 20
    private val RESYNC_MAX_ATTEMPTS = 2

    // Teams sometimes settles its mute UI on the opposite state, or ignores our
    // notification action. Check shortly after the burst of reposts and re-send.
    private fun scheduleMuteResync(commandedMuted: Boolean, seq: Long, attempt: Int) {
        Handler(Looper.getMainLooper()).postDelayed({
            if (!isInAnyCall()) return@postDelayed
            val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
            val appMuted = CallNotifListener.isMuteShownByAppNotif()
            val isLatest = seq == muteToggleSeq.get()
            when (CallMuteResync.decide(commandedMuted, isLatest, appMuted, audioManager.isMicrophoneMute, attempt, RESYNC_MAX_ATTEMPTS)) {
                CallMuteResync.Decision.DONE -> when {
                    attempt == 0 -> Unit
                    !isLatest -> Log.d(TAG, "muteResync: superseded by a newer press after $attempt resend(s)")
                    else -> Log.d(TAG, "muteResync: in sync after $attempt resend(s)")
                }
                CallMuteResync.Decision.RESEND -> {
                    Log.d(TAG, "muteResync: Teams shows muted=$appMuted but commanded=$commandedMuted, resending (attempt ${attempt + 1})")
                    // Re-arm the echo guard so the resulting notification burst isn't treated as an in-app toggle.
                    lastSelfMuteAtMs = SystemClock.elapsedRealtime()
                    CallNotifListener.setMuted(commandedMuted)
                    scheduleMuteResync(commandedMuted, seq, attempt + 1)
                }
                CallMuteResync.Decision.GIVE_UP ->
                    Log.w(TAG, "muteResync: Teams still shows muted=$appMuted after $attempt resends; leaving OS mic muted=$commandedMuted")
            }
        }, RESYNC_CHECK_MS)
    }

    private fun toggleMicMute(pressReceivedAtMs: Long? = null) {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        // Use the VoIP app's notification state as the canonical source of truth.
        // If the user muted from inside the app, isMicrophoneMute may still be false
        // and we'd get the wrong toggle direction without this. Right after our own
        // toggle that notification lags and flaps, so CallMuteToggle flips from what
        // we last commanded instead.
        val seq = muteToggleSeq.incrementAndGet()
        val startedAt = SystemClock.elapsedRealtime()
        val wasMuted = CallMuteToggle.previousState(
            nowMs = startedAt,
            lastSelfToggleAtMs = lastSelfMuteAtMs,
            lastCommandedMuted = lastSelfMuteCommanded,
            echoWindowMs = selfMuteEchoWindowMs,
            appNotifMuted = CallNotifListener.isMuteShownByAppNotif(),
            osMicMuted = audioManager.isMicrophoneMute,
        )
        val nowMuted = !wasMuted

        // Record the toggle timestamp BEFORE setting state — so any reactive
        // notification update (which can fire on a different thread before this
        // method returns) already sees the echo guard armed.
        lastSelfMuteAtMs = SystemClock.elapsedRealtime()
        lastSelfMuteCommanded = nowMuted

        // Confirmation tone first (same as head gestures: confirm_no for mute,
        // confirm_yes for unmute). SoundPool.play is async, so this gets audio out
        // before the binder calls below (AudioManager, PendingIntent send to Teams).
        initGestureDetector()
        gestureAudio.playConfirmation(!nowMuted)
        val toneAt = SystemClock.elapsedRealtime()

        // Hardware-level system mic mute. Cuts mic input at the audio HAL so the
        // other party hears silence even if the VoIP app's own UI shows "unmuted".
        // (Teams maintains its own UI state but the actual audio is silenced.)
        ownMicMute.onSet(nowMuted, alreadyMuted = audioManager.isMicrophoneMute)
        audioManager.setMicrophoneMute(nowMuted)
        val actualAfter = audioManager.isMicrophoneMute
        Log.d(TAG, "toggleMicMute: setMicrophoneMute($nowMuted) -> isMicrophoneMute=$actualAfter (was=$wasMuted)")

        sendToast(getString(if (nowMuted) R.string.toast_mic_muted else R.string.toast_mic_unmuted))
        if (nowMuted) startMutedReminder() else stopMutedReminder()

        // Sync Teams' in-app mute UI by firing the Mute/Unmute action from its
        // ongoing-call notification. Teams on Android skips the Telecom framework,
        // so this notification-listener route is the only path that works.
        CallNotifListener.setMuted(nowMuted)
        scheduleMuteResync(nowMuted, seq, 0)

        val doneAt = SystemClock.elapsedRealtime()
        val timing = if (pressReceivedAtMs != null) {
            "tone at +${toneAt - pressReceivedAtMs}ms, done at +${doneAt - pressReceivedAtMs}ms after stem press"
        } else {
            "tone at +${toneAt - startedAt}ms, done at +${doneAt - startedAt}ms after toggle start"
        }
        Log.d(TAG, "toggleMicMute: nowMuted=$nowMuted $timing")
    }

    /** Called when the watched VoIP app's in-notification mute state changes (user
     *  pressed the in-app Mute/Unmute button). Syncs the OS mic flag so the next stem
     *  press reads the right state, and plays the same confirmation tone as a stem
     *  press would.
     *
     *  If [lastSelfMuteAtMs] is within [selfMuteEchoWindowMs] of now, the notification
     *  update was caused by our own stem press firing CallNotifListener.setMuted() —
     *  so we skip both the OS mic write AND the chime to avoid playing it twice. The
     *  guard suppresses *all* updates within the window (some apps post 5+ flapping
     *  notification updates per toggle), not just the first matching one. */
    private fun applyMuteStateFromAppNotif(muted: Boolean) {
        val now = SystemClock.elapsedRealtime()
        val age = now - lastSelfMuteAtMs
        if (age < selfMuteEchoWindowMs) {
            Log.d(TAG, "applyMuteStateFromAppNotif: echo from our own stem press (muted=$muted, age=${age}ms) — skipping")
            return
        }
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        if (audioManager.isMicrophoneMute == muted) {
            Log.d(TAG, "applyMuteStateFromAppNotif: OS already in sync ($muted), skipping")
            return
        }
        ownMicMute.onSet(muted, alreadyMuted = !muted)
        audioManager.setMicrophoneMute(muted)
        Log.d(TAG, "applyMuteStateFromAppNotif: OS mic muted=$muted (synced from in-app button)")
        initGestureDetector()
        gestureAudio.playConfirmation(!muted)
        if (muted) startMutedReminder() else stopMutedReminder()
    }

    private val ownMicMute = io.automated.ventures.everypods.utils.OwnMicMute()
    private var micMuteReleaseJob: kotlinx.coroutines.Job? = null

    /**
     * Unmutes the microphone after a call that EveryPods muted. The call signals (audio mode, Telecom, the
     * app's notification) end at different times, so this waits until none of them shows a call. If one
     * lingers past the last check, its own end calls this again.
     */
    private fun releaseOwnMicMuteAfterCall() {
        if (!ownMicMute.isOwned()) return
        micMuteReleaseJob?.cancel()
        micMuteReleaseJob = CoroutineScope(Dispatchers.Default).launch {
            val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
            repeat(MIC_MUTE_RELEASE_CHECKS) {
                delay(MIC_MUTE_RELEASE_CHECK_MS)
                when (ownMicMute.onCallEnded(isInAnyCall(), audioManager.isMicrophoneMute)) {
                    io.automated.ventures.everypods.utils.OwnMicMute.Decision.WAIT -> Unit
                    io.automated.ventures.everypods.utils.OwnMicMute.Decision.NOTHING -> return@launch
                    io.automated.ventures.everypods.utils.OwnMicMute.Decision.UNMUTE -> {
                        audioManager.setMicrophoneMute(false)
                        Log.d(TAG, "Call ended muted: microphone unmuted -> isMicrophoneMute=${audioManager.isMicrophoneMute}")
                        return@launch
                    }
                }
            }
            Log.d(TAG, "Call ended muted: a call still shows, microphone left muted")
        }
    }

    private val wearReportBaseline = io.automated.ventures.everypods.utils.WearReportBaseline()

    private fun processEarDetectionChange(earDetection: ByteArray, firstOnLink: Boolean = false) {
        if (firstOnLink) {
            // The stored state is from the previous link: record this report as the
            // baseline instead of reading the difference as the user taking a bud out
            // (or putting one in). See WearReportBaseline.
            earDetectionNotification.setStatus(earDetection)
            val worn = earDetection[earDetection.size - 2] == 0x00.toByte() ||
                earDetection[earDetection.size - 1] == 0x00.toByte()
            if (worn) lastWornOnLinkMs = SystemClock.elapsedRealtime()
            Log.d("AirPodsParser", "First wear report on this link (${earDetection[earDetection.size - 2]} " +
                "${earDetection[earDetection.size - 1]}): baseline only, no play/pause")
            if (config.earDetectionEnabled && worn) {
                // Keep the wear evidence the old none→in path gave lid / passive recovery.
                submitPassiveAacpEvidence("ear_in")
            }
            return
        }
        var inEar: Boolean
        val inEarData = listOf(
            earDetectionNotification.status[0] == 0x00.toByte(),
            earDetectionNotification.status[1] == 0x00.toByte()
        )
        var justEnabledA2dp = false
        earDetectionNotification.setStatus(earDetection)
        if (inEarData.contains(true) || earDetectionNotification.status.contains(0x00.toByte())) {
            lastWornOnLinkMs = SystemClock.elapsedRealtime()
        }
        if (config.earDetectionEnabled) {
            val data = earDetection.copyOfRange(earDetection.size - 2, earDetection.size)
            inEar = data[0] == 0x00.toByte() && data[1] == 0x00.toByte()

            val newInEarData = listOf(
                data[0] == 0x00.toByte(), data[1] == 0x00.toByte()
            )

            if (inEarData.sorted() == listOf(false, false) && newInEarData.sorted() != listOf(
                    false, false
                ) && islandWindow?.isVisible != true
            ) {
                showPopupFor(PopupEvent.WORN)
            }

            // Only when they were just taken out: a repeated "both in the case" report closed the "connected"
            // island 1.2 s after it opened (25 Dec 2026).
            if (inEarData.contains(true) && newInEarData == listOf(false, false) && islandWindow?.isVisible == true) {
                islandWindow?.close()
            }

            if (newInEarData.contains(true) && inEarData == listOf(false, false)) {
                submitPassiveAacpEvidence("ear_in")
                justEnabledA2dp = true
                registerA2dpConnectionReceiver()
            } else if (newInEarData == listOf(false, false)) {
                // Only pause when the AirPods are actually the active audio route.
                // An out-of-ear packet while the pods sit in the case (lid open,
                // AACP still up) must NOT pause media playing on the phone speaker.
                val airPodsAreRoute = bluetoothA2dpProxy?.connectedDevices
                    ?.any { it.address == macAddress } == true
                if (airPodsAreRoute) {
                    MediaController.sendPause(force = true)
                    if (config.disconnectWhenNotWearing) {
                        disconnectAudio(this@AirPodsService, device)
                    }
                } else {
                    Log.d(TAG, "ear-out while AirPods not the audio route — not pausing speaker playback")
                }
            }
            val wasNone = inEarData == listOf(false, false)
            val nowSingle = newInEarData.count { it } == 1

            if (wasNone && nowSingle) {
                if (areBothPodsInCase()) {
                    Log.d(TAG, "ear-in transition while both pods in case — not auto-playing")
                } else {
                    MediaController.sendPlay()
                    MediaController.iPausedTheMedia = false
                }
                return
            }

            if (inEarData.contains(false) && newInEarData == listOf(true, true)) {
                Log.d("AirPodsParser", "User put in both AirPods from just one.")
                MediaController.userPlayedTheMedia = false
            }

            if (newInEarData.contains(false) && inEarData == listOf(true, true)) {
                Log.d("AirPodsParser", "User took one of two out.")
                MediaController.userPlayedTheMedia = false
            }

            Log.d(
                "AirPodsParser",
                "inEarData: ${inEarData.sorted()}, newInEarData: ${newInEarData.sorted()}"
            )

            if (newInEarData.sorted() != inEarData.sorted()) {
                if (inEar) {
                    if (!justEnabledA2dp) {
                        if (areBothPodsInCase()) {
                            Log.d(TAG, "ear-detection in-ear while both pods in case — not auto-playing")
                        } else {
                            MediaController.sendPlay()
                            MediaController.iPausedTheMedia = false
                        }
                    }
                } else {
                    MediaController.sendPause()
                }
            }
        }
    }

    private fun registerA2dpConnectionReceiver() {
        val a2dpConnectionStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED
                    )
                    val previousState = intent.getIntExtra(
                        BluetoothProfile.EXTRA_PREVIOUS_STATE, BluetoothProfile.STATE_DISCONNECTED
                    )
                    val device =
                        intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)

                    Log.d(
                        "MediaController",
                        "A2DP state changed: $previousState -> $state for device: ${device?.address}"
                    )

                    if (state == BluetoothProfile.STATE_CONNECTED && previousState != BluetoothProfile.STATE_CONNECTED && device?.address == this@AirPodsService.device?.address) {
                        val sinceLid = SystemClock.elapsedRealtime() - lastLidAutoconnectAttemptElapsedMs
                        if (lastLidAutoconnectAttemptElapsedMs > 0L && sinceLid < LID_AUTOCONNECT_DEBOUNCE_MS) {
                            Log.d(
                                "MediaController",
                                "A2DP connected after lid autoconnect (${sinceLid}ms) — not auto-playing"
                            )
                        } else if (areBothPodsInCase()) {
                            Log.d("MediaController", "A2DP connected but both pods in case — not auto-playing")
                        } else {
                            Log.d("MediaController", "A2DP connected, sending play command")
                            MediaController.sendPlay(routeToRelay = false)
                            MediaController.iPausedTheMedia = false
                        }

                        context.unregisterReceiver(this)
                    }
                }
            }
        }

        val a2dpIntentFilter =
            IntentFilter("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(a2dpConnectionStateReceiver, a2dpIntentFilter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(a2dpConnectionStateReceiver, a2dpIntentFilter)
        }
    }


    /** Resolve stem action from prefs; rewrite unknown values so downgrades cannot NPE. */
    private fun stemActionFromPrefs(key: String, defaultName: String): StemAction {
        val raw = sharedPreferences.getString(key, defaultName) ?: defaultName
        val resolved = StemAction.fromStringOrDefault(raw, defaultName)
        if (raw != resolved.name) {
            sharedPreferences.edit().putString(key, resolved.name).apply()
            Log.d(TAG, "<LogCollector:StemAction> migrated unknown prefs $key=$raw -> ${resolved.name}")
        }
        return resolved
    }

    /**
     * Gym long-press for one bud, or null when the key is absent ("Same as Controls").
     * Presence is checked explicitly so an unset key never turns into GYM_TIMER_RESET;
     * an explicitly saved value (including GYM_TIMER_RESET) is returned as-is.
     */
    private fun gymLongPressFromPrefs(key: String): StemAction? =
        if (sharedPreferences.contains(key)) stemActionFromPrefs(key, "GYM_TIMER_RESET") else null

    private fun initializeConfig() {
        config = ServiceConfig(
            deviceName = sharedPreferences.getString("name", "AirPods") ?: "AirPods",
            earDetectionEnabled = sharedPreferences.getBoolean("automatic_ear_detection", true),
            conversationalAwarenessPauseMusic = sharedPreferences.getBoolean(
                "conversational_awareness_pause_music", false
            ),
            relativeConversationalAwarenessVolume = sharedPreferences.getBoolean(
                "relative_conversational_awareness_volume", true
            ),
            headGesturesEnabled = sharedPreferences.getBoolean("head_gestures_enabled", false),
            disconnectWhenNotWearing = sharedPreferences.getBoolean(
                "disconnect_when_not_wearing", false
            ),
            conversationalAwarenessVolume = sharedPreferences.getInt(
                "conversational_awareness_volume", 43
            ),
            qsClickBehavior = sharedPreferences.getString("qs_click_behavior", "cycle") ?: "cycle",

            // AirPods state-based takeover (courtesy filter). Default true = permit
            // takeover regardless of holder state, matching first-run seeding; the
            // user opts into politeness by turning a specific state OFF.
            takeoverWhenDisconnected = sharedPreferences.getBoolean(
                "takeover_when_disconnected", true
            ),
            takeoverWhenIdle = sharedPreferences.getBoolean("takeover_when_idle", true),
            takeoverWhenMusic = sharedPreferences.getBoolean("takeover_when_music", true),
            takeoverWhenCall = sharedPreferences.getBoolean("takeover_when_call", true),

            // Phone state-based takeover
            takeoverWhenRingingCall = sharedPreferences.getBoolean(
                "takeover_when_ringing_call", false
            ),
            takeoverWhenVoipAnswered = sharedPreferences.getBoolean(
                "takeover_when_voip_answered", false
            ),
            takeoverWhenMediaStart = sharedPreferences.getBoolean(
                "takeover_when_media_start", false
            ),

            // Stem actions
            leftSinglePressAction = stemActionFromPrefs("left_single_press_action", StemPressDefaults.LEFT_SINGLE.name),
            rightSinglePressAction = stemActionFromPrefs("right_single_press_action", StemPressDefaults.RIGHT_SINGLE.name),

            leftDoublePressAction = stemActionFromPrefs("left_double_press_action", StemPressDefaults.LEFT_DOUBLE.name),
            rightDoublePressAction = stemActionFromPrefs("right_double_press_action", StemPressDefaults.RIGHT_DOUBLE.name),

            leftTriplePressAction = stemActionFromPrefs("left_triple_press_action", StemPressDefaults.LEFT_TRIPLE.name),
            rightTriplePressAction = stemActionFromPrefs("right_triple_press_action", StemPressDefaults.RIGHT_TRIPLE.name),

            leftLongPressAction = stemActionFromPrefs("left_long_press_action", StemPressDefaults.LEFT_LONG.name),
            rightLongPressAction = stemActionFromPrefs("right_long_press_action", StemPressDefaults.RIGHT_LONG.name),

            // Gym mode
            gymModeEnabled = sharedPreferences.getBoolean("gym_mode_enabled", false),
            leftGymDoublePressAction = stemActionFromPrefs("gym_left_double_press_action", "GYM_TIMER_START_STOP"),
            rightGymDoublePressAction = stemActionFromPrefs("gym_right_double_press_action", "GYM_TIMER_START_STOP"),
            leftGymTriplePressAction = stemActionFromPrefs("gym_left_triple_press_action", "GYM_TIMER_LAP"),
            rightGymTriplePressAction = stemActionFromPrefs("gym_right_triple_press_action", "GYM_TIMER_LAP"),
            leftGymLongPressAction = gymLongPressFromPrefs("gym_left_long_press_action"),
            rightGymLongPressAction = gymLongPressFromPrefs("gym_right_long_press_action"),

            // AirPods device information
            airpodsName = sharedPreferences.getString("airpods_name", "") ?: "",
            airpodsModelNumber = sharedPreferences.getString("airpods_model_number", "") ?: "",
            airpodsManufacturer = sharedPreferences.getString("airpods_manufacturer", "") ?: "",
            airpodsSerialNumber = sharedPreferences.getString("airpods_serial_number", "") ?: "",
            airpodsLeftSerialNumber = sharedPreferences.getString("airpods_left_serial_number", "")
                ?: "",
            airpodsRightSerialNumber = sharedPreferences.getString(
                "airpods_right_serial_number", ""
            ) ?: "",
            airpodsVersion1 = sharedPreferences.getString("airpods_version1", "") ?: "",
            airpodsVersion2 = sharedPreferences.getString("airpods_version2", "") ?: "",
            airpodsVersion3 = sharedPreferences.getString("airpods_version3", "") ?: "",
            airpodsHardwareRevision = sharedPreferences.getString("airpods_hardware_revision", "")
                ?: "",
            airpodsUpdaterIdentifier = sharedPreferences.getString("airpods_updater_identifier", "")
                ?: "",

            selfMacAddress = sharedPreferences.getString("self_mac_address", "") ?: ""
        )

        // Setup Gym Timer announcements listener
        setupGymTimerAnnouncementsListener()
    }

    private fun setupGymTimerAnnouncementsListener() {
        if (gymTimerAnnouncementListener != null) return
        gymTimerAnnouncementListener = { event ->
            if (GymModePrefs.voiceAnnouncementsEnabled(this@AirPodsService)) {
                GymTimerAnnouncementPolicy.eventForSpeech(
                    event = event,
                    intermediateAnnouncementsEnabled = GymModePrefs.intermediateAnnouncementsEnabled(this@AirPodsService),
                    finalCountdownEnabled = GymModePrefs.finalCountdownEnabled(this@AirPodsService)
                )?.let { speechEvent -> GymTimerAnnouncementText.forEvent(
                    context = this@AirPodsService,
                    languageTag = AnnouncementPrefs.generatedSpeechLanguage(this@AirPodsService),
                    event = speechEvent,
                    stopwatchIntervalMinutes = GymModePrefs.stopwatchAnnouncementIntervalMinutes(this@AirPodsService)
                ) }?.let { text -> announceGymText(text, event.gymAnnouncementPriority()) }
            }
            updateGymTimerLockScreenNotification(event)
        }
        GymTimer.addAnnouncementListener(gymTimerAnnouncementListener!!)
    }

    private fun GymTimer.AnnouncementEvent.gymAnnouncementPriority(): AnnouncementCoordinator.Priority =
        when (this) {
            is GymTimer.AnnouncementEvent.Started,
            is GymTimer.AnnouncementEvent.Resumed,
            is GymTimer.AnnouncementEvent.Paused,
            is GymTimer.AnnouncementEvent.Reset,
            is GymTimer.AnnouncementEvent.Completed -> AnnouncementCoordinator.Priority.CONTROL
            is GymTimer.AnnouncementEvent.PreparationCountdown,
                -> AnnouncementCoordinator.Priority.TIMER_SEQUENCE
            is GymTimer.AnnouncementEvent.HiitCountdown -> AnnouncementCoordinator.Priority.TIMER_TIMING
            is GymTimer.AnnouncementEvent.CountdownCue ->
                if (finalSecond != null) AnnouncementCoordinator.Priority.TIMER_TIMING
                else AnnouncementCoordinator.Priority.TIMER_PROGRESS
            is GymTimer.AnnouncementEvent.StopwatchInterval,
            is GymTimer.AnnouncementEvent.HiitPhaseStarted,
            is GymTimer.AnnouncementEvent.LapRecorded -> AnnouncementCoordinator.Priority.TIMER_PROGRESS
        }

    private fun updateGymTimerLockScreenNotification(event: GymTimer.AnnouncementEvent) {
        when (event) {
            is GymTimer.AnnouncementEvent.Completed,
            is GymTimer.AnnouncementEvent.Reset -> cancelGymTimerLockScreenNotification()

            is GymTimer.AnnouncementEvent.Paused -> showGymTimerLockScreenNotification(paused = true)

            is GymTimer.AnnouncementEvent.Started,
            is GymTimer.AnnouncementEvent.Resumed -> {
                showGymTimerLockScreenNotification(paused = false)
                if (GymModePrefs.wakeScreenOnTimerStart(this)) openGymTimerOnLockScreen()
            }

            is GymTimer.AnnouncementEvent.HiitPhaseStarted -> showGymTimerLockScreenNotification(paused = false)

            else -> Unit
        }
    }

    private fun openGymTimerOnLockScreen() {
        runCatching {
            startActivity(
                Intent(this, GymTimerLockScreenActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            )
        }.onFailure { error ->
            Log.w(TAG, "Unable to open Gym Timer on the lock screen", error)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    private fun showGymTimerLockScreenNotification(paused: Boolean) {
        gymTimerPausedRemoval?.let(gymTimerNotificationHandler::removeCallbacks)
        gymTimerPausedRemoval = null

        val mode = GymTimer.mode()
        val elapsedMs = GymTimer.elapsedMs()
        val hiitInfo = if (mode == GymTimer.Mode.HIIT) GymTimer.hiitPhaseInfo() else null
        val remainingMs = when (mode) {
            GymTimer.Mode.COUNTDOWN -> GymTimer.countdownRemainingMs()
            GymTimer.Mode.HIIT -> hiitInfo!!.third
            GymTimer.Mode.STOPWATCH -> 0L
        }
        val contentText = if (paused) {
            GymTimerNotificationText.pausedText(
                mode,
                if (mode == GymTimer.Mode.STOPWATCH) elapsedMs else remainingMs
            )
        } else {
            GymTimerNotificationText.runningText(
                mode,
                hiitInfo?.first,
                hiitInfo?.second,
                GymTimer.getHiitRounds()
            )
        }
        val notificationIntent = Intent(this, MainActivity::class.java)
            .setPackage(packageName)
            .putExtra(EXTRA_OPEN_GYM_TIMER, true)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentIntent = PendingIntent.getActivity(
            this,
            GYM_TIMER_NOTIFICATION_REQUEST_CODE,
            notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = NotificationCompat.Builder(this, GYM_TIMER_NOTIFICATION_CHANNEL)
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle(getString(R.string.ui_gym_timer))
            .setContentText(contentText)
            .setContentIntent(contentIntent)
            .setCategory(NotificationCompat.CATEGORY_STOPWATCH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(!paused)
            .setPriority(NotificationCompat.PRIORITY_HIGH)

        if (!paused) {
            builder.setUsesChronometer(true)
            when (mode) {
                GymTimer.Mode.COUNTDOWN,
                GymTimer.Mode.HIIT -> builder
                    .setWhen(System.currentTimeMillis() + remainingMs)
                    .setChronometerCountDown(true)
                GymTimer.Mode.STOPWATCH -> builder
                    .setWhen(System.currentTimeMillis() - elapsedMs)
                    .setChronometerCountDown(false)
            }
        }
        getSystemService(NotificationManager::class.java).notify(GYM_TIMER_NOTIFICATION_ID, builder.build())

        if (paused) {
            val removal = Runnable { cancelGymTimerLockScreenNotification() }
            gymTimerPausedRemoval = removal
            gymTimerNotificationHandler.postDelayed(removal, GYM_TIMER_PAUSED_VISIBILITY_MS)
        }
    }

    private fun cancelGymTimerLockScreenNotification() {
        gymTimerPausedRemoval?.let(gymTimerNotificationHandler::removeCallbacks)
        gymTimerPausedRemoval = null
        getSystemService(NotificationManager::class.java).cancel(GYM_TIMER_NOTIFICATION_ID)
    }

    override fun onSharedPreferenceChanged(preferences: SharedPreferences?, key: String?) {
        if (preferences == null || key == null) return
        if (key.startsWith("head_gesture") || key == "gym_mode_enabled") {
            gestureHandler.post {
                gestureSettings = null
                reconcileHeadGestures()
            }
        }

        if (key == AudioLeasePrefs.KEY_LID_OPEN_LAST_HOLDER_AUTOCONNECT) {
            val policy = AudioLeasePrefs.policySnapshot(preferences)
            LidAutoconnectDiagnostics.logEvent("policy_observed", mapOf(
                "source" to "preference_listener", "feature" to policy.enabled,
                "revision" to policy.revision, "persisted" to policy.persisted, "origin" to policy.origin,
            ))
        }
        if (key in setOf(
                AudioLeasePrefs.KEY_LID_OPEN_LAST_HOLDER_AUTOCONNECT,
                "cross_device_enabled", "cross_device_peers", "cross_device_peer_mac",
            )) {
            CrossDevice.cancelPassiveAcquisition()
        }

        when (key) {
            "name" -> config.deviceName = preferences.getString(key, "AirPods") ?: "AirPods"
            "mac_address" -> {
                macAddress = preferences.getString(key, "") ?: ""
                if (macAddress.isEmpty()) {
                    AudioLeasePrefs.releaseLease(sharedPreferences, "mac_address_cleared")
                }
            }
            "automatic_ear_detection" -> config.earDetectionEnabled =
                preferences.getBoolean(key, true)

            "conversational_awareness_pause_music" -> config.conversationalAwarenessPauseMusic =
                preferences.getBoolean(key, false)

            "relative_conversational_awareness_volume" -> config.relativeConversationalAwarenessVolume =
                preferences.getBoolean(key, true)

            "head_gestures_enabled" -> config.headGesturesEnabled = preferences.getBoolean(key, false)
            "disconnect_when_not_wearing" -> config.disconnectWhenNotWearing =
                preferences.getBoolean(key, false)

            "conversational_awareness_volume" -> config.conversationalAwarenessVolume =
                preferences.getInt(key, 43)

            "qs_click_behavior" -> config.qsClickBehavior =
                preferences.getString(key, "cycle") ?: "cycle"

            // AirPods state-based takeover
            "takeover_when_disconnected" -> config.takeoverWhenDisconnected =
                preferences.getBoolean(key, true)

            "takeover_when_idle" -> config.takeoverWhenIdle = preferences.getBoolean(key, true)
            "takeover_when_music" -> config.takeoverWhenMusic = preferences.getBoolean(key, true)
            "takeover_when_call" -> config.takeoverWhenCall = preferences.getBoolean(key, true)

            // Phone state-based takeover
            "takeover_when_ringing_call" -> config.takeoverWhenRingingCall =
                preferences.getBoolean(key, true)

            "takeover_when_voip_answered" -> config.takeoverWhenVoipAnswered =
                preferences.getBoolean(key, true)

            HeartRateSharingPrefs.PROTECT -> Handler(Looper.getMainLooper()).post { updateHeartRateHold() }

            "takeover_when_media_start" -> config.takeoverWhenMediaStart =
                preferences.getBoolean(key, true)

            "left_single_press_action" -> {
                config.leftSinglePressAction = stemActionFromPrefs(key, StemPressDefaults.LEFT_SINGLE.name)
                setupStemActions()
            }

            "right_single_press_action" -> {
                config.rightSinglePressAction = stemActionFromPrefs(key, StemPressDefaults.RIGHT_SINGLE.name)
                setupStemActions()
            }

            "left_double_press_action" -> {
                config.leftDoublePressAction = stemActionFromPrefs(key, StemPressDefaults.LEFT_DOUBLE.name)
                setupStemActions()
            }

            "right_double_press_action" -> {
                config.rightDoublePressAction = stemActionFromPrefs(key, StemPressDefaults.RIGHT_DOUBLE.name)
                setupStemActions()
            }

            "left_triple_press_action" -> {
                config.leftTriplePressAction = stemActionFromPrefs(key, StemPressDefaults.LEFT_TRIPLE.name)
                setupStemActions()
            }

            "right_triple_press_action" -> {
                config.rightTriplePressAction = stemActionFromPrefs(key, StemPressDefaults.RIGHT_TRIPLE.name)
                setupStemActions()
            }

            "left_long_press_action" -> {
                config.leftLongPressAction = stemActionFromPrefs(key, StemPressDefaults.LEFT_LONG.name)
                setupStemActions()
            }

            "right_long_press_action" -> {
                config.rightLongPressAction = stemActionFromPrefs(key, StemPressDefaults.RIGHT_LONG.name)
                setupStemActions()
            }

            "gym_mode_enabled" -> {
                config.gymModeEnabled = preferences.getBoolean(key, false)
                reconcileHeadGestures()
                onGymHeartRateChanged(config.gymModeEnabled)
                setupStemActions()
                // Automation announces its own changes only when the AirPods are worn.
                if (!GymAutomationCoordinator.writingGym) announceGymModeToggle()
                refreshGymModeNotification()
            }

            HeartRateSharingPrefs.GYM_AUTO -> {
                if (!HeartRateSharingPrefs.gymAuto(this)) {
                    gymHrStartGate.reset()
                    if (hrSharingIntent.gymOwned) stopHeartRate(source = HeartRateSource.GYM_MODE)
                } else onGymHeartRateChanged(config.gymModeEnabled)
            }

            "gym_left_double_press_action" -> {
                config.leftGymDoublePressAction = stemActionFromPrefs(key, "GYM_TIMER_START_STOP")
                setupStemActions()
            }
            "gym_right_double_press_action" -> {
                config.rightGymDoublePressAction = stemActionFromPrefs(key, "GYM_TIMER_START_STOP")
                setupStemActions()
            }
            "gym_left_triple_press_action" -> {
                config.leftGymTriplePressAction = stemActionFromPrefs(key, "GYM_TIMER_LAP")
                setupStemActions()
            }
            "gym_right_triple_press_action" -> {
                config.rightGymTriplePressAction = stemActionFromPrefs(key, "GYM_TIMER_LAP")
                setupStemActions()
            }
            "gym_left_long_press_action" -> {
                config.leftGymLongPressAction = gymLongPressFromPrefs(key)
                setupStemActions()
            }
            "gym_right_long_press_action" -> {
                config.rightGymLongPressAction = gymLongPressFromPrefs(key)
                setupStemActions()
            }

            // AirPods device information
            "airpods_name" -> config.airpodsName = preferences.getString(key, "") ?: ""
            "airpods_model_number" -> config.airpodsModelNumber =
                preferences.getString(key, "") ?: ""

            "airpods_manufacturer" -> config.airpodsManufacturer =
                preferences.getString(key, "") ?: ""

            "airpods_serial_number" -> config.airpodsSerialNumber =
                preferences.getString(key, "") ?: ""

            "airpods_left_serial_number" -> config.airpodsLeftSerialNumber =
                preferences.getString(key, "") ?: ""

            "airpods_right_serial_number" -> config.airpodsRightSerialNumber =
                preferences.getString(key, "") ?: ""

            "airpods_version1" -> config.airpodsVersion1 = preferences.getString(key, "") ?: ""
            "airpods_version2" -> config.airpodsVersion2 = preferences.getString(key, "") ?: ""
            "airpods_version3" -> config.airpodsVersion3 = preferences.getString(key, "") ?: ""
            "airpods_hardware_revision" -> config.airpodsHardwareRevision =
                preferences.getString(key, "") ?: ""

            "airpods_updater_identifier" -> config.airpodsUpdaterIdentifier =
                preferences.getString(key, "") ?: ""

            "self_mac_address" -> config.selfMacAddress = preferences.getString(key, "") ?: ""
        }
    }

    private fun logPacket(packet: ByteArray, @Suppress("SameParameterValue") source: String) {
        if (AirPodsKeyRedaction.hasKeys(packet)) return
        val packetHex = packet.joinToString(" ") { "%02X".format(it) }
        val logEntry = "$source: $packetHex"

        synchronized(inMemoryLogs) {
            inMemoryLogs.add(logEntry)
            if (inMemoryLogs.size > maxLogEntries) {
                inMemoryLogs.iterator().next().let {
                    inMemoryLogs.remove(it)
                }
            }

            _packetLogsFlow.value = inMemoryLogs.toSet()
        }

        CoroutineScope(Dispatchers.IO).launch {
            val logs =
                sharedPreferencesLogs.getStringSet(packetLogKey, mutableSetOf())?.toMutableSet()
                    ?: mutableSetOf()
            logs.add(logEntry)

            if (logs.size > maxLogEntries) {
                val toKeep = logs.toList().takeLast(maxLogEntries).toSet()
                sharedPreferencesLogs.edit { putStringSet(packetLogKey, toKeep) }
            } else {
                sharedPreferencesLogs.edit { putStringSet(packetLogKey, logs) }
            }
        }
    }

    private fun clearPacketLogs() {
        synchronized(inMemoryLogs) {
            inMemoryLogs.clear()
            _packetLogsFlow.value = emptySet()
        }
        sharedPreferencesLogs.edit { remove(packetLogKey) }
    }

    fun clearLogs() {
        clearPacketLogs()
        _packetLogsFlow.value = emptySet()
    }

    override fun onBind(intent: Intent?): IBinder {
        Log.i(StartupGate.TAG, "service onBind")
        return LocalBinder()
    }

    private var gestureDetector: GestureDetector? = null
    private val announcementSpeechStartListener: () -> Unit = {
        gestureHandler.post { reconcileHeadGestures() }
    }
    private var isInCall = false
    /** The call telephony reports (ringing or answered) belongs to a VoIP app, such as WhatsApp. */
    @Volatile private var telephonyCallIsVoip = false
    private val communicationModeGate = io.automated.ventures.everypods.utils.peer.CommunicationModeGate()
    private val communicationModeSettled = Runnable { onVoipSignalsChanged() }
    private val voipAnswer = io.automated.ventures.everypods.utils.peer.VoipAnswerLatch()
    /** The last call takeover was for a VoIP call; a Retry from the panel follows the same switch. */
    @Volatile private var callTakeoverIsVoip = false
    private val callRetryPending = java.util.concurrent.atomic.AtomicBoolean(false)
    private var isCallRinging = false
    /** The phone reports a call that was answered or dialled. */
    val phoneOffHook: Boolean get() = isInCall
    /** A phone or VoIP call is ringing on this device (set before Telecom changes the audio mode). */
    val callRinging: Boolean get() = isCallRinging || CallNotifListener.isVoipNotifRinging
    private var isVoIPCallActive = false
    private var callNumber: String? = null

    /**
     * WhatsApp-style VoIP calls reach telephony like a phone call, but Telecom does not manage them. True from
     * the first moment of the ring (Pixel 10, 22 Dec 2026). Unreadable: treated as a phone call.
     */
    @SuppressLint("MissingPermission")
    private fun telecomCallIsVoip(): Boolean = runCatching {
        !(getSystemService(TELECOM_SERVICE) as TelecomManager).isInManagedCall
    }.getOrDefault(false)

    private fun localCallSignals(audioMode: Int = callAudioState.audioMode, telecomInCall: Boolean = false) =
        io.automated.ventures.everypods.utils.peer.LocalCallSignals(
            ringing = isCallRinging,
            offHook = isInCall,
            telephonyCallIsVoip = telephonyCallIsVoip,
            telecomInCall = telecomInCall,
            communicationMode = audioMode == AudioManager.MODE_IN_COMMUNICATION &&
                communicationModeGate.isCall(SystemClock.elapsedRealtime()),
            voipNotificationRinging = CallNotifListener.isVoipNotifRinging,
            voipNotificationActive = CallNotifListener.isVoipNotifActive,
        )

    /** A call that keeps the AirPods here when a peer asks. A VoIP call that only rings is not one. */
    private fun callKeepsAirPods(): Boolean {
        val telecomInCall = try {
            (getSystemService(TELECOM_SERVICE) as TelecomManager).isInCall
        } catch (_: SecurityException) { false }
        val mode = (getSystemService(AUDIO_SERVICE) as AudioManager).mode
        val signals = localCallSignals(mode, telecomInCall)
        return io.automated.ventures.everypods.utils.peer.CallTakeoverRules.keepsAirPods(signals)
            .also { Log.d(TAG, "callKeepsAirPods: $it $signals") }
    }

    /** Takes the AirPods once per VoIP call, on whichever signal shows the answer first. */
    private fun onVoipSignalsChanged() {
        updatePopupsForCall()
        val now = SystemClock.elapsedRealtime()
        communicationModeGate.update(
            open = callAudioState.audioMode == AudioManager.MODE_IN_COMMUNICATION,
            ringing = callRinging,
            now = now,
        )
        gestureHandler.removeCallbacks(communicationModeSettled)
        communicationModeGate.msUntilTrusted(now)?.let { gestureHandler.postDelayed(communicationModeSettled, it) }
        CrossDevice.pushSnapshotIfChanged()
        if (!voipAnswer.answered(localCallSignals())) return
        Log.d(TAG, "VoIP call answered or started here")
        CoroutineScope(Dispatchers.IO).launch { takeOverForCall(voip = true, "voip answered") }
    }

    private fun takeOverForCall(voip: Boolean, stage: String) {
        // Out of ear does not block a call takeover; only pods known to be in the case do.
        if (resolvedEarState().bothInCase == true) return
        callTakeoverIsVoip = voip
        if (!callTakeoverEnabled()) {
            Log.d(TAG, "takeOver(call) off for ${if (voip) "VoIP" else "phone"} calls")
            return
        }
        // A peer in a connected call keeps the AirPods.
        if (CrossDevice.peerAudioActive) {
            skipTakeoverForComputerCall(CrossDevice.holders.concurrentCopy().toSet(), "call", "$stage, peer reports a call")
        } else {
            takeOver("call")
        }
    }

    private fun callTakeoverEnabled(): Boolean =
        if (callTakeoverIsVoip) config.takeoverWhenVoipAnswered else config.takeoverWhenRingingCall

    /**
     * A holder on an older version still counts its own VoIP ring as a call and refuses. When that ends shortly
     * after the answer here, ask again; a holder in a real call is left alone.
     */
    private fun retryCallTakeoverWhenPeersHangUp(peers: Set<String>) {
        if (!callRetryPending.compareAndSet(false, true)) return
        val voip = callTakeoverIsVoip
        val startedAt = SystemClock.elapsedRealtime()
        val handler = Handler(Looper.getMainLooper())
        fun check() {
            val signals = localCallSignals()
            val rules = io.automated.ventures.everypods.utils.peer.CallTakeoverRules
            val wanted = if (voip) rules.inVoipCall(signals) else rules.phoneRinging(signals) || isInCall
            if (!wanted || SystemClock.elapsedRealtime() - startedAt > CALL_RETRY_WINDOW_MS) {
                callRetryPending.set(false)
                return
            }
            val peerStillInCall = CrossDevice.peerAudioActive || io.automated.ventures.everypods.utils.ComputerReleaseGate
                .computersInCall(peers, CrossDevice.freshPeerAudioUse()).isNotEmpty()
            if (peerStillInCall) {
                handler.postDelayed(::check, CALL_RETRY_POLL_MS)
                return
            }
            callRetryPending.set(false)
            Log.d(TAG, "takeOver: the peer's call ended while ours goes on; asking again")
            getSystemService(NotificationManager::class.java).cancel(COMPUTER_CALL_NOTIFICATION_ID)
            CoroutineScope(Dispatchers.IO).launch { takeOverForCall(voip, "retry") }
        }
        handler.postDelayed(::check, CALL_RETRY_POLL_MS)
    }

    private fun isInAnyCall(): Boolean {
        val inCall = isInCall
        val ringing = isCallRinging
        val voip = isVoIPCallActive
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val audioMode = audioManager.mode
        val telecomInCall = try {
            (getSystemService(TELECOM_SERVICE) as TelecomManager).isInCall
        } catch (_: SecurityException) { false }
        val voipNotifRinging = CallNotifListener.isVoipNotifRinging
        val voipNotifActive = CallNotifListener.isVoipNotifActive
        Log.d(TAG, "isInAnyCall: isInCall=$inCall, isCallRinging=$ringing, isVoIPCallActive=$voip, audioMode=$audioMode, telecomInCall=$telecomInCall, voipNotifRinging=$voipNotifRinging, voipNotifActive=$voipNotifActive")
        if (inCall || ringing || voip) {
            Log.d(TAG, "isInAnyCall: true (cellular/Teams)")
            return true
        }
        if (audioMode == AudioManager.MODE_IN_COMMUNICATION) {
            Log.d(TAG, "isInAnyCall: true (MODE_IN_COMMUNICATION)")
            return true
        }
        if (telecomInCall) {
            Log.d(TAG, "isInAnyCall: true (TelecomManager.isInCall)")
            return true
        }
        // VoIP apps that bypass Telecom (Viber) — rely on the call-notification cache.
        if (voipNotifRinging || voipNotifActive) {
            Log.d(TAG, "isInAnyCall: true (CallNotifListener: ringing=$voipNotifRinging active=$voipNotifActive)")
            return true
        }
        Log.d(TAG, "isInAnyCall: false")
        return false
    }

    private fun initGestureDetector() {
        if (gestureDetector == null) {
            gestureDetector = GestureDetector { SystemClock.elapsedRealtime() }
        }
    }


    var islandOpen = false
    var islandWindow: IslandWindow? = null

    /** The pop-ups opened by [showPopupFor]; the handover progress has its own, in HoldOverlayController. */
    private var infoIsland: IslandWindow? = null
    private var infoSheet: PopupWindow? = null
    private var sheetShownAtMs: Long? = null
    private var popupShownAtMs: Long? = null
    private var computerCallShownAtMs: Long? = null
    private var caseOpenedAtMs = 0L
    private var lidClosedAtMs = 0L
    /** When the direct link last had a bud in an ear. */
    @Volatile private var lastWornOnLinkMs = 0L
    var audioDisconnectedAtMs = 0L

    /** Shows the pop-up that [PopupPolicy] picks for [event], if any. Safe to call from any thread. */
    fun showPopupFor(
        event: PopupEvent,
        type: IslandType = IslandType.CONNECTED,
        reversed: Boolean = false,
        otherDeviceName: String? = null
    ) {
        CoroutineScope(Dispatchers.Main).launch {
            val now = SystemClock.elapsedRealtime()
            val surface = PopupPolicy.surface(event, PopupPolicy.State(
                islandOn = sharedPreferences.getBoolean("show_island_popup", true),
                sheetOn = sharedPreferences.getBoolean("show_bottom_sheet_popup", false),
                inCall = isInAnyCall(),
                sheetOpen = infoSheet != null,
                sinceSheetMs = sheetShownAtMs?.let { now - it },
                sincePopupMs = popupShownAtMs?.let { now - it },
            ))
            Log.d(TAG, "Popup for $event: $surface")
            if (surface == PopupSurface.NONE) return@launch
            if (!Settings.canDrawOverlays(this@AirPodsService)) {
                Log.d(TAG, "No permission for SYSTEM_ALERT_WINDOW")
                return@launch
            }
            val name = sharedPreferences.getString("name", "AirPods Pro").toString()
            if (surface == PopupSurface.SHEET) {
                if (infoSheet != null) return@launch
                val ref = arrayOfNulls<PopupWindow>(1)
                val sheet = PopupWindow(applicationContext) { if (infoSheet === ref[0]) infoSheet = null }
                ref[0] = sheet
                infoSheet = sheet
                sheet.open(name, batteryNotification)
                sheetShownAtMs = now
            } else {
                // A second island would not open, but would replace the reference used to close the first.
                if (islandOpen) return@launch
                infoSheet?.close()
                val island = IslandWindow(applicationContext)
                islandWindow = island
                infoIsland = island
                island.show(name, 0, this@AirPodsService, type, reversed, otherDeviceName)
            }
            popupShownAtMs = now
        }
    }

    /**
     * Says that the AirPods stay in [computer]'s call while media plays here (main thread).
     * Returns false when only the notification should tell it.
     */
    private fun showComputerCallIsland(computer: String, heartRate: Boolean = false): Boolean {
        val now = SystemClock.elapsedRealtime()
        val surface = PopupPolicy.computerCallSurface(
            islandOn = sharedPreferences.getBoolean("show_island_popup", true),
            sheetOn = sharedPreferences.getBoolean("show_bottom_sheet_popup", false),
            inCall = isInAnyCall(),
            locked = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked,
            sinceShownMs = computerCallShownAtMs?.let { now - it },
        )
        if (surface != PopupSurface.ISLAND || islandOpen || !Settings.canDrawOverlays(this)) return false
        infoSheet?.close()
        val island = IslandWindow(applicationContext)
        island.onTake = ::takeFromComputer
        islandWindow = island
        // Closed by updatePopupsForCall() when a call comes in here.
        infoIsland = island
        island.show(sharedPreferences.getString("name", "AirPods Pro").toString(), 0, this,
            if (heartRate) IslandType.PEER_SHARES_HEART_RATE else IslandType.COMPUTER_IN_CALL, otherDeviceName = computer)
        computerCallShownAtMs = now
        popupShownAtMs = now
        return true
    }

    /** "Take AirPods" on the pop-up or the notification: the user wants them here despite the computer's call. */
    private fun takeFromComputer() {
        heartRateBlockedTakeover = null
        getSystemService(NotificationManager::class.java).cancel(COMPUTER_CALL_NOTIFICATION_ID)
        takeOver("music", manualTakeOverAfterReversed = true)
    }

    /** The handover progress opened a pop-up: connecting and wearing right after it need no second one. */
    fun notePopupShown() { popupShownAtMs = SystemClock.elapsedRealtime() }

    /** The AirPods' audio connected here. A takeover shows its own pop-up when the audio route is live. */
    fun onAudioConnectedForPopup() {
        if (PlaybackHold.isActive || MediaController.hasPendingMusicTakeover) return
        if (PopupPolicy.isBriefDrop(SystemClock.elapsedRealtime(), audioDisconnectedAtMs, caseOpenedAtMs)) return
        showPopupFor(PopupEvent.CONNECTED)
    }

    /** A call started ringing or was answered: clear pop-ups that could cover its buttons. */
    private fun updatePopupsForCall() {
        Handler(Looper.getMainLooper()).post {
            if (isInAnyCall()) {
                infoSheet?.close(immediately = true)
                infoIsland?.takeIf { it.isVisible }?.close()
            }
            io.automated.ventures.everypods.presentation.overlays.HoldOverlayController.onCallStateChanged()
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun startMainActivity() {
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    //    var isConnectedLocally = false
    var device: BluetoothDevice? = null

    private lateinit var earReceiver: BroadcastReceiver

    @OptIn(ExperimentalMaterial3Api::class)
    fun startForegroundNotification() {
        val disconnectedNotificationChannel = NotificationChannel(
            "background_service_status",
            getString(R.string.channel_airpods_connection),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_connection_background_description)
        }

        val socketFailureChannel = NotificationChannel(
            "socket_connection_failure",
            getString(R.string.channel_airpods_socket_issues),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.channel_socket_failure_description)
            enableLights(true)
            lightColor = Color.RED
            enableVibration(true)
        }

        val gymTimerChannel = NotificationChannel(
            GYM_TIMER_NOTIFICATION_CHANNEL,
            getString(R.string.channel_gym_timer),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = getString(R.string.channel_gym_timer_description)
            setSound(null, null)
            enableVibration(false)
        }

        val notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(disconnectedNotificationChannel)
        // Connection status now lives in the foreground notification (id 1).
        notificationManager.deleteNotificationChannel("airpods_connection_status")
        notificationManager.createNotificationChannel(socketFailureChannel)
        notificationManager.createNotificationChannel(gymTimerChannel)

        val notificationSettingsIntent =
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, "background_service_status")
            }
        val pendingIntentNotifDisable = PendingIntent.getActivity(
            this,
            0,
            notificationSettingsIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val foregroundText = listOfNotNull(
            getString(R.string.qs_maintaining_connection),
            gymModeNotificationStatus()
        ).joinToString(" · ")
        // One ongoing notification: AirPods status while connected, service status otherwise.
        val connected = connectedStatus
        val presentation = connected
            ?: statusPresentation(getString(R.string.qs_connection_active), foregroundText)
        val locationWanted = io.automated.ventures.everypods.automation.GymLocationBurst.active && !locationFgsFailed
        val types = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
            (if (locationWanted) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0)
        if (foregroundPresentation == presentation && foregroundTypes == types) return
        val contentIntent = if (connected != null) {
            PendingIntent.getActivity(this, 0,
                Intent(this, MainActivity::class.java).setPackage(packageName),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        } else {
            pendingIntentNotifDisable
        }
        val notificationBuilder = NotificationCompat.Builder(this, "background_service_status")
            .setSmallIcon(R.drawable.airpods).setContentTitle(presentation.title)
            .setContentText(presentation.text)
            .setContentIntent(contentIntent).setCategory(Notification.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW).setOngoing(true).setOnlyAlertOnce(true)
        addConnectLastDeviceNotificationAction(notificationBuilder)
        addGymModeNotificationAction(notificationBuilder)
        if (connected?.reversed == true) notificationBuilder.addAction(R.drawable.ic_bluetooth, "Reconnect",
            PendingIntent.getService(this, 0, Intent(this, AirPodsService::class.java)
                .setPackage(packageName).setAction("io.automated.ventures.everypods.RECONNECT_AFTER_REVERSE"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        val notification = notificationBuilder.build()

        try {
            try {
                startForeground(FOREGROUND_NOTIFICATION_ID, notification, types)
                foregroundTypes = types
            } catch (e: Exception) {
                if (!locationWanted) throw e
                // Location promotion is best effort: keep the normal service and run the burst throttled.
                locationFgsFailed = true
                io.automated.ventures.everypods.automation.GymAutomationDiagnostics.record(this,
                    "burst fgs_location_failed error=${e.javaClass.simpleName}")
                startForeground(FOREGROUND_NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
                foregroundTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            }
            foregroundPresentation = presentation
            foregroundNotification = notification
            io.automated.ventures.everypods.relay.RelayPreviewService.onSharedNotificationChanged()
            LidAutoconnectDiagnostics.logEvent("notification_publish", mapOf("id" to 1, "operation" to "foreground"))
            Log.i(TAG, "startForeground connectedDevice ok")
            Log.i(StartupGate.TAG, "startForeground connectedDevice ok")
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed: $e")
            Log.e(
                StartupGate.TAG,
                "startForeground FAILED btConnect=${
                    checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                }: $e",
                e
            )
            e.printStackTrace()
        }
    }

    /** Refreshes localized presentation after Android applies a per-app locale change. */
    fun refreshLocalizedPresentation() {
        if (heartRateSharingState.value.active) showHeartRateSharingNotification()
        startForegroundNotification()
        val connected = runCatching { isConnected() || isA2dpConnected() }.getOrDefault(false)
        if (connected) {
            updateNotificationContent(
                true,
                getSharedPreferences("settings", MODE_PRIVATE).getString("name", config.deviceName),
                batteryNotification.getBattery()
            )
        } else {
            requestStatusNotification(null)
        }
        updateNoiseControlWidget()
    }

    @Suppress("KotlinUnreachableCode")
    @OptIn(ExperimentalMaterial3Api::class)
    private fun showSocketConnectionFailureNotification(errorMessage: String) {
        return // something causes too many notifications. turning off for now
        val notificationManager = getSystemService(NotificationManager::class.java)

        val notificationIntent = Intent(this, MainActivity::class.java).setPackage(packageName)
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            notificationIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, "socket_connection_failure")
            .setSmallIcon(R.drawable.airpods).setContentTitle(getString(R.string.notification_airpods_connection_issue))
            .setContentText(getString(R.string.ui_unable_to_connect_to_airpods_o)).setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    getString(R.string.notification_airpods_l2cap_error, errorMessage)
                )
            ).setContentIntent(pendingIntent).setCategory(Notification.CATEGORY_ERROR)
            .setPriority(NotificationCompat.PRIORITY_HIGH).setAutoCancel(true).build()

        notificationManager.notify(3, notification)
    }

    fun sendANCBroadcast() {
        sendBroadcast(Intent(AirPodsNotifications.ANC_DATA).apply {
            putExtra("data", ancNotification.status)
            setPackage(packageName)
        })
    }

    fun sendBatteryBroadcast() {
        broadcastBatteryInformation()
        sendBroadcast(Intent(AirPodsNotifications.BATTERY_DATA).apply {
            putParcelableArrayListExtra("data", ArrayList(batteryNotification.getBattery()))
            setPackage(packageName)
        })
        val settling = isTakeoverSettling()
        io.automated.ventures.everypods.utils.BatteryAlertWatcher.checkAndMaybeAlert(
            this,
            batteryNotification.getBatteryForAlerts(),
            isAnyBudInEarFromBle(),
            takeoverSettling = settling
        )
        if (settling) scheduleBatteryAlertRecheckAfterSettle()
    }

    private var batteryAlertRecheckJob: kotlinx.coroutines.Job? = null

    /** One delayed re-check so an alert queued during a takeover is spoken once the stream is up. */
    private fun scheduleBatteryAlertRecheckAfterSettle() {
        batteryAlertRecheckJob?.cancel()
        batteryAlertRecheckJob = CoroutineScope(Dispatchers.IO).launch {
            delay(takeoverSettleRemainingMs() + 500L)
            batteryAlertRecheckJob = null
            io.automated.ventures.everypods.utils.BatteryAlertWatcher.checkAndMaybeAlert(
                this@AirPodsService,
                batteryNotification.getBatteryForAlerts(),
                isAnyBudInEarFromBle(),
                takeoverSettling = isTakeoverSettling()
            )
        }
    }

    @Volatile private var startupBatteryAlertArmed = false
    private var startupBatteryAlertJob: kotlinx.coroutines.Job? = null

    /** Pending lid-open auto-grab; cancelled if lid closes before connect starts. */
    private var pendingLidAutoconnectRunnable: Runnable? = null
    private val audioPeerGrantBridge by lazy {
        io.automated.ventures.everypods.bluetooth.audio.AudioPeerGrantBridge(
            io.automated.ventures.everypods.bluetooth.audio.CrossDeviceAudioGrantBackend(
                lastOwnerEligible = { AudioLeasePrefs.isLeaseHolder(sharedPreferences) && AudioLeasePrefs.leaseEverSet(sharedPreferences) },
                enabled = { AudioLeasePrefs.isFeatureEnabled(sharedPreferences) },
                lidOpen = { lidOpenState },
            )
        )
    }
    private val explicitAudioIntentIds = java.util.concurrent.atomic.AtomicLong(0L)
    private val explicitAudioTakeoverTokens = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    private val caseEpisodeWakeGuard by lazy {
        io.automated.ventures.everypods.bluetooth.audio.EpisodeWakeGuard { timeout ->
            val lock = getSystemService(android.os.PowerManager::class.java)
                .newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "EveryPods:CaseReconnect")
            lock.acquire(timeout)
            io.automated.ventures.everypods.bluetooth.audio.EpisodeWakeGuard.Lease {
                if (lock.isHeld) lock.release()
            }
        }
    }
    private val audioCommandFenceStore by lazy {
        io.automated.ventures.everypods.bluetooth.audio.AudioCommandFenceStore(
            getSharedPreferences("audio_command_fence", MODE_PRIVATE))
    }
    @Volatile private var headTrackingSamples = 0
    @Volatile private var headTrackingLoggedAtMs = 0L
    private val peerRefreshBudget = io.automated.ventures.everypods.bluetooth.audio.PeerRefreshBudget()
    private val offlineAudioCoordinator = io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator()
    private val offlineAudioDriver: io.automated.ventures.everypods.bluetooth.audio.AudioConnectionDriver by lazy {
        io.automated.ventures.everypods.bluetooth.audio.AudioConnectionDriver(offlineAudioCoordinator,
            object : io.automated.ventures.everypods.bluetooth.audio.AudioConnectionDriver.Port {
                override fun loadPendingCommand() = audioCommandFenceStore.load().also { pending ->
                    if (pending != null) LidAutoconnectDiagnostics.logEvent("audio_fence_restored", mapOf(
                        "observedConnecting" to pending.observedConnecting,
                        "valid" to (pending.headset.isNotBlank() && pending.token.isNotBlank())))
                }
                override fun persistPendingCommand(headset: String) = audioCommandFenceStore.begin(headset).also {
                    LidAutoconnectDiagnostics.logEvent("audio_fence_persist", mapOf("success" to (it != null)))
                }
                override fun markPendingConnecting(token: String) = audioCommandFenceStore.markConnecting(token).also {
                    LidAutoconnectDiagnostics.logEvent("audio_fence_connecting", mapOf("success" to it))
                }
                override fun resolvePendingCommand(token: String) = audioCommandFenceStore.resolve(token).also {
                    LidAutoconnectDiagnostics.logEvent("audio_fence_resolved", mapOf("success" to it))
                }
                override fun evidence(headset: String, intent: io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Intent?) = offlineAudioEvidence(headset, intent)
                override fun query(headset: String, complete: (io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Evidence) -> Unit) {
                    val adapter = getSystemService(BluetoothManager::class.java).adapter
                    if (adapter == null) { complete(offlineAudioEvidence(headset, offlineAudioCoordinator.snapshot.intent)); return }
                    io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter(
                        io.automated.ventures.everypods.bluetooth.audio.AndroidAudioProfileBackend(this@AirPodsService, adapter)
                    ).query(headset) { state -> complete(offlineAudioEvidence(headset, offlineAudioCoordinator.snapshot.intent).copy(profile = state)) }
                }
                override fun coordinate(intent: io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Intent, commandNumber: Int) {
                    // Reuse the existing authenticated reservation transport. Refresh on
                    // a bounded timer while this same intent is still coordinating.
                    LidAutoconnectDiagnostics.logEvent("audio_coordination", mapOf("intentId" to intent.id, "command" to commandNumber))
                    val started = requestSharedPassiveAcquisition("audio_coordinator", commandNumber)
                    if (!started && peerRefreshBudget.take(intent.id, SystemClock.elapsedRealtime())) {
                        CrossDevice.refreshPassiveOwnership()
                    }
                    lidAutoconnectHandler.postDelayed({
                        if (passiveRecoveryDeadlineMs == intent.id && lidOpenState &&
                            offlineAudioCoordinator.snapshot.phase == io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Phase.COORDINATING) {
                            offlineAudioDriver.onCoordinationChanged(intent.id)
                        }
                    }, 750L)
                }
                override fun connect(intentId: Long, headset: String, dispatch: (() -> Boolean, () -> Unit) -> Unit,
                                     notDispatched: () -> Unit, rejected: () -> Unit, dispatched: () -> Unit) {
                    val adapter = getSystemService(BluetoothManager::class.java).adapter
                    val target = runCatching { adapter?.getRemoteDevice(headset) }.getOrNull()
                    if (target == null) { notDispatched(); return }
                    val snapshot = offlineAudioCoordinator.snapshot
                    val commandNumber = snapshot.commands
                    LidAutoconnectDiagnostics.logEvent("audio_connect_requested", mapOf("intentId" to intentId, "command" to commandNumber))
                    val passive = snapshot.intent?.trigger == io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.PASSIVE
                    val shared = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
                    val grant = if (passive && shared && !mayRecoverOfflineLastHolder()) audioPeerGrantBridge.readyFor(intentId, commandNumber) else null
                    if (passive && shared && !mayRecoverOfflineLastHolder() && grant == null) { notDispatched(); return }
                    connectAudio(this@AirPodsService, target, lidDiagSource = if (passive) "lid" else null, passiveRequest = grant,
                        takeoverToken = explicitAudioTakeoverTokens[intentId], passiveCommandNumber = commandNumber,
                        coordinatorDispatch = dispatch,
                        secondaryProfileDispatch = { command -> offlineAudioDriver.dispatchIfIntentCurrent(intentId, headset, command) },
                        coordinatorResult = { result ->
                            LidAutoconnectDiagnostics.logEvent("audio_dispatch_result", mapOf("intentId" to intentId, "command" to commandNumber, "result" to result.name.lowercase()))
                            when (result) {
                                io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.NOT_DISPATCHED -> notDispatched()
                                io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.REJECTED -> rejected()
                                io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.ALREADY_CONNECTED ->
                                    offlineAudioDriver.onExistingProfile(intentId, io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.CONNECTED)
                                io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.ALREADY_CONNECTING ->
                                    offlineAudioDriver.onExistingProfile(intentId, io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.CONNECTING)
                                else -> dispatched() // Accepted or ambiguous: wait for an actual profile outcome.
                            }
                        })
                }
                override fun scheduleRetry(intentId: Long, callback: () -> Unit) {
                    lidAutoconnectHandler.postDelayed(callback, 1_000L)
                }
                override fun scheduleDeadline(delayMs: Long, callback: () -> Unit) {
                    lidAutoconnectHandler.postDelayed(callback, delayMs)
                }
                override fun outcome(intentId: Long, result: io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Result) {
                    if (result != io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Result.UNRESOLVED) {
                        explicitAudioTakeoverTokens.remove(intentId)
                    }
                    caseEpisodeWakeGuard.release(intentId)
                    LidAutoconnectDiagnostics.logEvent("audio_coordinator_outcome", mapOf("intentId" to intentId, "reason" to result.name.lowercase()))
                }
            })
    }
    @Volatile private var lastAacpPassiveEvidenceMs = 0L
    @Volatile private var lastBlePassiveEvidenceMs = 0L
    private val remoteCaseRevision = java.util.concurrent.atomic.AtomicLong()
    private data class LocalCaseObservation(val id: java.util.UUID, val headset: java.util.UUID, val observedAtMs: Long)
    private val localCaseObservationLock = Any()
    private val localCaseObservations = LinkedHashMap<java.util.UUID, LocalCaseObservation>()
    @Volatile private var localCaseObservation: LocalCaseObservation? = null
    @Volatile private var remoteCaseEvidence: io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceExchange.Accepted? = null
    @Volatile private var passiveRecoveryDeadlineMs = 0L
    /** Single pending a2dp_flux follow-up; never more than one at a time. */
    private var pendingFluxRecheckRunnable: Runnable? = null
    /** A2DP connect timestamp attributable to the current passive lid attempt. */
    private var lidAutoconnectA2dpConnectedAtMs: Long = 0L
    /** Passive lid attempts are quiet briefly after an ownership contention. */
    private var lidAutoconnectContentionUntilMs: Long = 0L
    private val lidAutoconnectHandler = Handler(Looper.getMainLooper())
    /** One soft UX notify per lid-open when we skip because another device holds audio. */
    private var lidOtherOwnerNotifiedForOpen: Boolean = false
    @Volatile private var lidOpenState: Boolean = false

    private data class A2dpOwnerHint(
        /** `peer_cross_device` when CrossDevice.holders is non-empty; else `foreign_or_unknown`. */
        val kind: String,
        val ownerMac: String?,
        val displayName: String?,
    )

    private fun armStartupBatteryAlert() {
        startupBatteryAlertArmed = true
        startupBatteryAlertJob?.cancel()
        startupBatteryAlertJob = CoroutineScope(Dispatchers.IO).launch {
            delay(15_000L)
            runStartupBatteryAlert()
        }
        if (isAnyBudInEarFromBle()) scheduleStartupBatteryAlertAfterInEar()
    }

    private fun scheduleStartupBatteryAlertAfterInEar() {
        if (!startupBatteryAlertArmed) return
        startupBatteryAlertJob?.cancel()
        startupBatteryAlertJob = CoroutineScope(Dispatchers.IO).launch {
            delay(2_000L)
            runStartupBatteryAlert()
        }
    }

    private fun runStartupBatteryAlert() {
        if (!startupBatteryAlertArmed) return
        startupBatteryAlertArmed = false
        startupBatteryAlertJob = null
        val settling = isTakeoverSettling()
        io.automated.ventures.everypods.utils.BatteryAlertWatcher.checkAndMaybeAlert(
            this@AirPodsService,
            batteryNotification.getBatteryForAlerts(),
            anyBudInEar = isAnyBudInEarFromBle(),
            forceSpeakIfLow = true,
            takeoverSettling = settling
        )
        if (settling) scheduleBatteryAlertRecheckAfterSettle()
    }

    private fun isAnyBudInEarFromBle(): Boolean = resolvedEarState().worn == true

    /** Any bud in an ear by the best available evidence; null when nothing fresh is known. */
    fun isAnyBudWornOrNull(): Boolean? = resolvedEarState().worn

    // --- Battery shared between phones (see PeerBatteryPacket) ---
    private var lastSharedBattery: ByteArray? = null
    private var lastSharedBatteryAtMs = 0L

    /** Last report per peer (uppercase MAC), so a non-holder's forwarded advert cannot overwrite the holder's. */
    private val peerReports =
        java.util.concurrent.ConcurrentHashMap<String, Pair<io.automated.ventures.everypods.utils.peer.PeerBatteryPacket.Reading, Long>>()

    /** Elapsed time and link generation of the last AACP ear report, so a report from an earlier link is not used. */
    @Volatile private var earReportAtMs = 0L
    @Volatile private var earReportGeneration = -1L

    /**
     * Best known ear state across our control link, our BLE advert and peer reports
     * (see [io.automated.ventures.everypods.utils.peer.EarStateResolver]).
     */
    private fun resolvedEarState(): io.automated.ventures.everypods.utils.peer.EarStateResolver.Result {
        val now = SystemClock.elapsedRealtime()
        val socketUp = ::socket.isInitialized && socket.isConnected
        val aacp = if (socketUp && earReportAtMs != 0L &&
            earReportGeneration == BluetoothConnectionManager.connectionGeneration()) {
            aacpObservation(earReportAtMs)
        } else null
        val bleStatus = bleManager.getMostRecentStatus()
        val ble = bleStatus?.let {
            val at = if (it.observedAtElapsedMs != 0L) it.observedAtElapsedMs
            else now - (System.currentTimeMillis() - it.lastSeen)
            val lidClosed = !it.lidOpen &&
                it.leftBattery?.let { l -> l in 0..100 } == true &&
                it.rightBattery?.let { r -> r in 0..100 } == true
            io.automated.ventures.everypods.utils.peer.EarStateResolver.Observation(
                it.isLeftInEar, it.isRightInEar, it.isLeftCharging, it.isRightCharging, at, lidClosed,
                lidOpen = it.lidOpen)
        }
        val peers = peerReports.mapValues { (_, v) ->
            io.automated.ventures.everypods.utils.peer.EarStateResolver.Observation(
                v.first.leftInEar, v.first.rightInEar, v.first.leftCharging, v.first.rightCharging, v.second)
        }
        // Remember a confirmed "in the case" so it survives the control link dropping and the closed case
        // going silent (see EarStateResolver stored memory).
        if (aacp != null) {
            if (isInCase(aacp)) inCaseMemory = aacp
        } else if (ble != null && ble.lidClosed && now - ble.atElapsedMs < EAR_DATA_FRESHNESS_MS && isInCase(ble)) {
            val memory = inCaseMemory
            if (memory == null || ble.atElapsedMs > memory.atElapsedMs) inCaseMemory = ble
        }
        return io.automated.ventures.everypods.utils.peer.EarStateResolver.resolve(
            aacp, ble, peers, CrossDevice.holders.concurrentCopy(), now, EAR_DATA_FRESHNESS_MS, PEER_BATTERY_FRESH_MS,
            inCaseMemory)
    }

    /** Last observation that confirmed both buds in the case; survives the link dropping. */
    @Volatile private var inCaseMemory: io.automated.ventures.everypods.utils.peer.EarStateResolver.Observation? = null

    private fun isInCase(o: io.automated.ventures.everypods.utils.peer.EarStateResolver.Observation) =
        !o.leftInEar && !o.rightInEar && o.leftCharging && o.rightCharging

    /** Our AACP ear and battery state as an observation taken at [atMs], whether or not the socket is up. */
    private fun aacpObservation(atMs: Long): io.automated.ventures.everypods.utils.peer.EarStateResolver.Observation {
        val ear = earDetectionNotification.status
        val batt = batteryNotification.getBattery()
        fun charging(component: Int) = batt.find { it.component == component }?.status.let {
            it == BatteryStatus.CHARGING || it == BatteryStatus.OPTIMIZED_CHARGING
        }
        return io.automated.ventures.everypods.utils.peer.EarStateResolver.Observation(
            ear[0] == 0x00.toByte(), ear[1] == 0x00.toByte(),
            charging(BatteryComponent.LEFT), charging(BatteryComponent.RIGHT), atMs,
        )
    }

    /** Snapshot the AACP in-case state when a report arrives, before the socket can close. */
    private fun rememberAacpInCase() {
        val at = SystemClock.elapsedRealtime()
        val obs = aacpObservation(at)
        val ear = earDetectionNotification.status
        val bothReportedInCase = ear[0] == 0x02.toByte() && ear[1] == 0x02.toByte()
        inCaseMemory = if (bothReportedInCase || isInCase(obs)) obs else null
    }

    private var lastHolderEar: Pair<Boolean, Boolean>? = null
    private var lastHolderEarGeneration = -1L

    /** Our AACP ear bits (true = in ear) when the control link is up and has reported on this link. */
    private fun aacpEarBits(): Pair<Boolean, Boolean>? {
        if (!(::socket.isInitialized && socket.isConnected) || earReportAtMs == 0L ||
            earReportGeneration != BluetoothConnectionManager.connectionGeneration()) return null
        val ear = earDetectionNotification.status
        return (ear[0] == 0x00.toByte()) to (ear[1] == 0x00.toByte())
    }

    private fun io.automated.ventures.everypods.data.Battery?.isCharging() =
        this?.status == BatteryStatus.CHARGING || this?.status == BatteryStatus.OPTIMIZED_CHARGING

    /** Our control link's battery, charging and ear state, so a lagging advert never contradicts it. */
    private fun holderEarPacket(ear: Pair<Boolean, Boolean>): ByteArray {
        val batteries = batteryNotification.getBattery()
        fun level(component: Int) = batteries.firstOrNull { it.component == component }
            ?.takeIf { it.status != BatteryStatus.DISCONNECTED }
        val left = level(BatteryComponent.LEFT)
        val right = level(BatteryComponent.RIGHT)
        val case = level(BatteryComponent.CASE)
        return io.automated.ventures.everypods.utils.peer.PeerBatteryPacket.encode(
            io.automated.ventures.everypods.utils.peer.PeerBatteryPacket.Reading(
                left?.level, right?.level, case?.level,
                left.isCharging(), right.isCharging(), case.isCharging(),
                ear.first, ear.second,
            ))
    }

    /**
     * We hold the AirPods (their control link reported wear): tell the peers when the ear state changes, so a
     * phone taking them over knows a bud is worn and holds its playback, and a phone resolving ear state
     * (see EarStateResolver) does not rely on an old advert. Connected AirPods advertise rarely, so the
     * advert-based [sharePeerBattery] alone left that evidence minutes old.
     * Sent only on a change, and once at the start of each control link.
     */
    private fun shareHolderEarState(earDetection: ByteArray, generation: Long) {
        if (earDetection.size < 8 || !CrossDevice.isPeerConnected) return
        // Bytes 6 and 7 are the primary and secondary bud; 0x00 = in an ear.
        val ear = (earDetection[6] == 0x00.toByte()) to (earDetection[7] == 0x00.toByte())
        if (generation == lastHolderEarGeneration && ear == lastHolderEar) return
        lastHolderEar = ear
        lastHolderEarGeneration = generation
        Log.d(TAG, "Sharing our ear state with peers: ${ear.first} ${ear.second}")
        CrossDevice.sendToConnectedPeers(holderEarPacket(ear))
    }

    /** A peer link came up: send it our control-link ear state once, if we have one. */
    fun resendHolderEarState(peerMac: String) {
        val ear = aacpEarBits() ?: return
        Log.d(TAG, "Sharing our ear state with new peer link $peerMac: ${ear.first} ${ear.second}")
        CrossDevice.sendTo(peerMac, holderEarPacket(ear))
    }

    /** Forward our advert-derived battery (ear bits from the control link when it is up) to linked peers. */
    private fun sharePeerBattery(status: BLEManager.AirPodsStatus?) {
        if (status == null || !CrossDevice.isPeerConnected) return
        val now = SystemClock.elapsedRealtime()
        if (now - status.observedAtElapsedMs > PEER_BATTERY_FRESH_MS) return
        if (status.leftBattery == null && status.rightBattery == null) return
        // With our control link up, send its state instead of the advert's (see holderEarPacket).
        val aacpEar = aacpEarBits()
        val packet = if (aacpEar != null) holderEarPacket(aacpEar) else
            io.automated.ventures.everypods.utils.peer.PeerBatteryPacket.encode(
                io.automated.ventures.everypods.utils.peer.PeerBatteryPacket.Reading(
                    status.leftBattery, status.rightBattery, status.caseBattery,
                    status.isLeftCharging, status.isRightCharging, status.isCaseCharging,
                    status.isLeftInEar, status.isRightInEar,
                ))
        if (packet.contentEquals(lastSharedBattery) && now - lastSharedBatteryAtMs < PEER_BATTERY_RESEND_MS) return
        lastSharedBattery = packet
        lastSharedBatteryAtMs = now
        CrossDevice.sendToConnectedPeers(packet)
    }

    /**
     * A peer forwarded battery from the AirPods' advert. Use it only while we hold the audio
     * without a control link of our own; the control link is authoritative when present.
     */
    fun onPeerBattery(source: String, reading: io.automated.ventures.everypods.utils.peer.PeerBatteryPacket.Reading) {
        Handler(Looper.getMainLooper()).post {
            val at = SystemClock.elapsedRealtime()
            peerReports[source.uppercase()] = reading to at
            lastPeerReading = reading
            lastPeerReadingAtMs = at
            applyPeerBattery("received from $source")
        }
    }

    @Volatile private var lastPeerReading: io.automated.ventures.everypods.utils.peer.PeerBatteryPacket.Reading? = null
    @Volatile private var lastPeerReadingAtMs = 0L

    /**
     * Apply the latest fresh peer reading if we hold the audio without our own control link.
     * Called on receipt, when audio lands here and when our control link fails: the peer's
     * last advert often arrives just before we get the audio, and while the buds stay in
     * the ear a new one can be minutes away.
     */
    fun applyPeerBattery(reason: String) {
        Handler(Looper.getMainLooper()).post {
            val reading = lastPeerReading ?: return@post
            if (SystemClock.elapsedRealtime() - lastPeerReadingAtMs > PEER_BATTERY_FRESH_MS) return@post
            if (isConnected() || reading.left == null || reading.right == null) return@post
            val mac = sharedPreferences.getString("mac_address", null) ?: return@post
            if (!isA2dpConnectedTo(mac)) return@post
            Log.d(TAG, "Peer battery applied ($reason): L=${reading.left} R=${reading.right} " +
                "C=${reading.case} inEar=${reading.leftInEar || reading.rightInEar}")
            batteryNotification.setBatteryDirect(
                leftLevel = reading.left, leftCharging = reading.leftCharging,
                rightLevel = reading.right, rightCharging = reading.rightCharging,
                caseLevel = reading.case, caseCharging = reading.caseCharging,
            )
            updateBattery()
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    fun sendBatteryNotification() {
        updateNotificationContent(
            true,
            getSharedPreferences("settings", MODE_PRIVATE).getString("name", device?.name),
            batteryNotification.getBattery()
        )
    }

    fun setBatteryMetadata() {
        if (checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") != PackageManager.PERMISSION_GRANTED) {
            device?.let { it ->
                SystemApisUtils.setMetadata(
                    it,
                    it.METADATA_UNTETHERED_CASE_BATTERY,
                    batteryNotification.getBattery()
                        .find { it.component == BatteryComponent.CASE }?.level.let { it ?: -1 }.toString()
                        .toByteArray()
                )
                SystemApisUtils.setMetadata(
                    it,
                    it.METADATA_UNTETHERED_CASE_CHARGING,
                    (if (batteryNotification.getBattery()
                            .find { it.component == BatteryComponent.CASE }?.status.let { it == BatteryStatus.CHARGING || it == BatteryStatus.OPTIMIZED_CHARGING }
                    ) "1".toByteArray() else "0".toByteArray())
                )
                SystemApisUtils.setMetadata(
                    it,
                    it.METADATA_UNTETHERED_LEFT_BATTERY,
                    batteryNotification.getBattery()
                        .find { it.component == BatteryComponent.LEFT }?.level.toString()
                        .toByteArray()
                )
                SystemApisUtils.setMetadata(
                    it,
                    it.METADATA_UNTETHERED_LEFT_CHARGING,
                    (if (batteryNotification.getBattery()
                            .find { it.component == BatteryComponent.LEFT }?.status.let { it == BatteryStatus.CHARGING || it == BatteryStatus.OPTIMIZED_CHARGING }
                    ) "1".toByteArray() else "0".toByteArray())
                )
                SystemApisUtils.setMetadata(
                    it,
                    it.METADATA_UNTETHERED_RIGHT_BATTERY,
                    batteryNotification.getBattery()
                        .find { it.component == BatteryComponent.RIGHT }?.level.toString()
                        .toByteArray()
                )
                SystemApisUtils.setMetadata(
                    it,
                    it.METADATA_UNTETHERED_RIGHT_CHARGING,
                    (if (batteryNotification.getBattery()
                            .find { it.component == BatteryComponent.RIGHT }?.status.let { it == BatteryStatus.CHARGING || it == BatteryStatus.OPTIMIZED_CHARGING }
                    ) "1".toByteArray() else "0".toByteArray())
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    @OptIn(ExperimentalMaterial3Api::class)
    fun updateBattery() {
        setBatteryMetadata()
        sendBatteryBroadcast()
        sendBatteryNotification()
    }

    fun updateNoiseControlWidget() {
        val appWidgetManager = AppWidgetManager.getInstance(this)
        val componentName = ComponentName(this, NoiseControlWidget::class.java)
        val widgetIds = appWidgetManager.getAppWidgetIds(componentName)
        val remoteViews = RemoteViews(packageName, R.layout.noise_control_widget).also { it ->
            val ancStatus = ancNotification.status
            val allowOffModeValue =
                aacpManager.getControlCommandStatus(AACPManager.Companion.ControlCommandIdentifiers.ALLOW_OFF_OPTION)
            val allowOffMode =
                allowOffModeValue?.value?.takeIf { it.isNotEmpty() }?.get(0) == 0x01.toByte() || sharedPreferences.getBoolean("off_listening_mode", true)
            it.setInt(
                R.id.widget_off_button,
                "setBackgroundResource",
                if (ancStatus == 1) R.drawable.widget_button_checked_shape_start else R.drawable.widget_button_shape_start
            )
            it.setInt(
                R.id.widget_transparency_button,
                "setBackgroundResource",
                if (ancStatus == 3) (if (allowOffMode) R.drawable.widget_button_checked_shape_middle else R.drawable.widget_button_checked_shape_start) else (if (allowOffMode) R.drawable.widget_button_shape_middle else R.drawable.widget_button_shape_start)
            )
            it.setInt(
                R.id.widget_adaptive_button,
                "setBackgroundResource",
                if (ancStatus == 4) R.drawable.widget_button_checked_shape_middle else R.drawable.widget_button_shape_middle
            )
            it.setInt(
                R.id.widget_anc_button,
                "setBackgroundResource",
                if (ancStatus == 2) R.drawable.widget_button_checked_shape_end else R.drawable.widget_button_shape_end
            )
            it.setViewVisibility(
                R.id.widget_off_button, if (allowOffMode) View.VISIBLE else View.GONE
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                it.setViewLayoutMargin(
                    R.id.widget_transparency_button,
                    RemoteViews.MARGIN_START,
                    if (allowOffMode) 2f else 12f,
                    TypedValue.COMPLEX_UNIT_DIP
                )
            } else {
                it.setViewPadding(
                    R.id.widget_transparency_button,
                    if (allowOffMode) 2.dpToPx() else 12.dpToPx(),
                    12.dpToPx(),
                    2.dpToPx(),
                    12.dpToPx()
                )
            }
        }

        appWidgetManager.updateAppWidget(widgetIds, remoteViews)
    }

    private data class StatusPresentation(
        val title: String, val text: String, val locale: String,
        val gymEnabled: Boolean, val hasSavedDevice: Boolean, val reversed: Boolean,
    )
    private val notificationUpdateHandler = Handler(Looper.getMainLooper())
    @Volatile private var notificationUpdatesStopped = false
    private var pendingNotificationUpdate: Runnable? = null
    private var foregroundPresentation: StatusPresentation? = null
    private var foregroundTypes = 0
    /** Set once the location type was rejected; cleared when the burst ends. */
    private var locationFgsFailed = false
    /** Last notification posted as id [FOREGROUND_NOTIFICATION_ID]; an idle relay receiver shares it. */
    @Volatile var foregroundNotification: Notification? = null
        private set
    /** AirPods status shown in the foreground notification while connected; null otherwise. */
    private var connectedStatus: StatusPresentation? = null
    private val statusPublisherDelegate = lazy {
        io.automated.ventures.everypods.utils.LatestStatePublisher<StatusPresentation>(
            nowMs = SystemClock::elapsedRealtime,
            schedule = { delay, task ->
                val runnable = Runnable { pendingNotificationUpdate = null; task() }
                pendingNotificationUpdate = runnable
                notificationUpdateHandler.postDelayed(runnable, delay)
            },
            cancelScheduled = {
                pendingNotificationUpdate?.let(notificationUpdateHandler::removeCallbacks)
                pendingNotificationUpdate = null
            },
            publish = ::publishStatusNotification,
        )
    }
    private val statusPublisher by statusPublisherDelegate

    private fun statusPresentation(title: String, text: String) = StatusPresentation(
        title, text, resources.configuration.locales.toLanguageTags(),
        GymModePrefs.isEnabled(this), getSharedPreferences("settings", MODE_PRIVATE)
            .getString("mac_address", "").orEmpty().isNotBlank(), disconnectedBecauseReversed,
    )

    private fun requestStatusNotification(state: StatusPresentation?) {
        notificationUpdateHandler.post {
            if (!notificationUpdatesStopped) statusPublisher.submit(state)
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    fun updateNotificationContent(
        connected: Boolean, airpodsName: String? = null, batteryList: List<Battery>? = null
    ) {
        val a2dpConnected = runCatching { isA2dpConnected() }.getOrDefault(false)
        val socketReady = ::socket.isInitialized && socket.isConnected
        // A disappearing BLE advertisement is not a disconnected audio route.
        if (!a2dpConnected && !(connected && (config.bleOnlyMode || socketReady))) {
            requestStatusNotification(null)
            return
        }
        val displayedBatteries = batteryList ?: batteryNotification.getBattery()
        fun batterySegment(component: Int, label: String): String? =
            displayedBatteries.find { it.component == component && it.status != BatteryStatus.DISCONNECTED }?.let {
                val charging = it.status == BatteryStatus.CHARGING || it.status == BatteryStatus.OPTIMIZED_CHARGING
                "$label: ${if (charging) "⚡ " else ""}${it.level}%"
            }
        val batteryText = listOfNotNull(
            batterySegment(BatteryComponent.LEFT, "L"),
            batterySegment(BatteryComponent.RIGHT, "R"),
            batterySegment(BatteryComponent.CASE, "Case"),
        ).joinToString(" ")

        // Limited mode: AirPods are connected over standard Bluetooth (A2DP) but
        // the AACP socket isn't up (e.g. non-rooted Xiaomi). Surface that status
        // in the notification, mirroring the app's main screen, instead of an
        // apparently empty content line.
        val isLimitedMode = a2dpConnected && !isConnected()
        val connectionText = when {
            isLimitedMode && batteryText.isNotBlank() ->
                "${getString(R.string.connected_via_bluetooth)} · $batteryText"
            isLimitedMode -> getString(R.string.connected_via_bluetooth)
            else -> batteryText
        }
        val notificationText = listOfNotNull(
            connectionText.takeIf { it.isNotBlank() },
            gymModeNotificationStatus()
        ).joinToString(" · ")

        requestStatusNotification(statusPresentation(airpodsName ?: config.deviceName, notificationText))
    }

    private fun publishStatusNotification(state: StatusPresentation?) {
        connectedStatus = state
        // Older versions posted status as a second notification (id 2).
        getSystemService(NotificationManager::class.java).cancel(2)
        startForegroundNotification()
        LidAutoconnectDiagnostics.logEvent("notification_publish", mapOf("id" to 1,
            "operation" to if (state == null) "service" else "status"))
    }

    private fun addGymModeNotificationAction(builder: NotificationCompat.Builder) {
        val enabled = GymModePrefs.isEnabled(this)
        val label = if (enabled) "Gym Mode Off" else "Gym Mode On"
        val pendingIntent = PendingIntent.getService(
            this,
            GYM_MODE_NOTIFICATION_REQUEST_CODE,
            Intent(this, AirPodsService::class.java)
                .setPackage(packageName)
                .setAction(ACTION_TOGGLE_GYM_MODE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(R.drawable.airpods, label, pendingIntent)
    }

    private fun addConnectLastDeviceNotificationAction(builder: NotificationCompat.Builder) {
        val lastDeviceMac = getSharedPreferences("settings", MODE_PRIVATE)
            .getString("mac_address", "")
            .orEmpty()
        if (lastDeviceMac.isBlank()) return

        val pendingIntent = PendingIntent.getService(
            this,
            CONNECT_LAST_DEVICE_NOTIFICATION_REQUEST_CODE,
            Intent(this, AirPodsService::class.java)
                .setPackage(packageName)
                .setAction(ACTION_CONNECT_LAST_DEVICE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(R.drawable.ic_bluetooth, "Connect", pendingIntent)
    }

    private fun gymModeNotificationStatus(): String =
        if (GymModePrefs.isEnabled(this)) "Gym Mode on" else "Gym Mode off"

    private fun refreshGymModeNotification() {
        startForegroundNotification()
        if (runCatching { isConnected() || isA2dpConnected() }.getOrDefault(false)) {
            updateNotificationContent(true, config.deviceName, batteryNotification.getBattery())
        }
    }

    fun handleIncomingCall() { reconcileHeadGestures() }

    private var mutedReminderJob: kotlinx.coroutines.Job? = null
    private var notifListenerWatchdogJob: kotlinx.coroutines.Job? = null
    private var bleScanWatchdogJob: kotlinx.coroutines.Job? = null
    private var staleNotificationCleanupJob: kotlinx.coroutines.Job? = null
    @Volatile private var lastBleRecoverAtMs: Long = 0L
    private val bleScanWatchdogIntervalMs = 20_000L
    private val bleRecoverThrottleMs = 15_000L

    private fun startMutedReminder() {
        mutedReminderJob?.cancel()
        mutedReminderJob = CoroutineScope(Dispatchers.Default).launch {
            while (true) {
                delay(15_000)
                val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                if (isInAnyCall() && (CallNotifListener.isMuteShownByAppNotif() ?: audioManager.isMicrophoneMute)) {
                    gestureAudio.playMuteReminder()
                    Log.d(TAG, "Mute reminder beep played")
                } else {
                    break
                }
            }
        }
    }

    private fun stopMutedReminder() {
        mutedReminderJob?.cancel()
        mutedReminderJob = null
    }

    private fun startNotifListenerWatchdog() {
        notifListenerWatchdogJob?.cancel()
        notifListenerWatchdogJob = CoroutineScope(Dispatchers.Default).launch {
            // A missed start after an update is certain only a minute later, before the next regular check.
            launch {
                delay(70_000L)
                runCatching { BackgroundAccessNotifier.update(applicationContext) }
            }
            val schedule = ListenerReconnectSchedule()
            while (isActive) {
                delay(schedule.nextCheckDelayMs())
                val missing = NotificationListenerReconnect.missing(applicationContext)
                if (schedule.onCheck(missing.isNotEmpty())) {
                    Log.w(TAG, "Watchdog: notification listeners not connected, reconnecting: ${missing.joinToString { it.shortClassName }}")
                    runCatching { NotificationListenerReconnect.reconnect(applicationContext, missing) }
                        .onFailure { Log.w(TAG, "Watchdog: reconnect failed: ${it.message}") }
                }
                NotificationListenerReconnect.attemptsFailed = schedule.isStuck
                runCatching { BackgroundAccessNotifier.update(applicationContext) }
            }
        }
    }

    /**
     * One-shot delayed check that cancels a stale "connected" notification
     * if the AirPods aren't actually connected after service startup.
     *
     * Handles the Xiaomi scenario where the notification persists from a
     * previous session because no AIRPODS_DISCONNECTED broadcast fires
     * (the A2DP connection silently dropped without an ACL event).
     */
    private fun startStaleNotificationCleanup() {
        staleNotificationCleanupJob?.cancel()
        staleNotificationCleanupJob = CoroutineScope(Dispatchers.Default).launch {
            delay(10_000L) // let connections establish
            val a2dpConnected = try { isA2dpConnected() } catch (_: Exception) { false }
            val socketReady = ::socket.isInitialized && socket.isConnected
            val hasSavedMac = macAddress.isNotEmpty()
            if (hasSavedMac && !socketReady && !a2dpConnected) {
                requestStatusNotification(null)
                Log.d(TAG, "Stale notification cleanup: cancelled (no active connection after startup)")
            }
        }
    }

    fun handleActiveCall() { reconcileHeadGestures() }

    /**
     * Dispatch a media-button KeyEvent (DOWN+UP) directly to Telecom's
     * HeadsetMediaButton MediaSession via MediaController.dispatchMediaButtonEvent.
     *
     * This is the ONLY third-party-viable path to reach Telecom's call MediaSession
     * because:
     *   - MediaSessionService.dispatchMediaKeyEvent drops third-party callers
     *     when a FLAG_EXCLUSIVE_GLOBAL_PRIORITY session is active (Telecom's
     *     HeadsetMediaButton session sets that flag during calls).
     *   - MediaController.dispatchMediaButtonEvent goes session→session via its
     *     own binder and bypasses the global-priority gatekeeping.
     *   - MediaSessionManager.getActiveSessions(notificationListenerCn) returns
     *     the Telecom session as element 0 when our NLS (CallNotifListener) is
     *     enabled by the user.
     *
     * Telecom routes HEADSETHOOK to CallsManager.onMediaButton(SHORT_PRESS):
     *   - Ringing  → answers the call (any ConnectionService, including self-managed)
     *   - Active   → ends the call
     *
     * @return true if the event was successfully dispatched to Telecom's controller.
     */
    private fun dispatchHeadsethookToTelecom(keyCode: Int = KeyEvent.KEYCODE_HEADSETHOOK): Boolean {
        return try {
            val msm = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
            val nlsCn = android.content.ComponentName(this, CallNotifListener::class.java)

            val controllers = try {
                msm.getActiveSessions(nlsCn)
            } catch (se: SecurityException) {
                Log.e(TAG, "dispatchHeadsethookToTelecom: getActiveSessions SecurityException — NLS not enabled? ${se.message}")
                return false
            }

            val telecom = controllers.firstOrNull {
                it.packageName == "com.android.server.telecom" ||
                    it.packageName == "android" ||
                    it.tag == "HeadsetMediaButton"
            }
            if (telecom == null) {
                Log.w(TAG, "dispatchHeadsethookToTelecom: no Telecom session in active sessions (${controllers.size} total)")
                controllers.forEachIndexed { i, c ->
                    Log.d(TAG, "  [$i] pkg=${c.packageName} tag=${c.tag}")
                }
                return false
            }

            val now = SystemClock.uptimeMillis()
            val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0)
            val up = KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0)
            val rDown = telecom.dispatchMediaButtonEvent(down)
            val rUp = telecom.dispatchMediaButtonEvent(up)
            Log.d(TAG, "dispatchHeadsethookToTelecom: keyCode=$keyCode pkg=${telecom.packageName} tag=${telecom.tag} DOWN=$rDown UP=$rUp")
            rDown && rUp
        } catch (e: Exception) {
            Log.e(TAG, "dispatchHeadsethookToTelecom: EXCEPTION ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun answerCall() {
        Log.d(TAG, "answerCall called")

        // A watched VoIP notification gives us the exact call's Answer action.
        // Prefer it over a global Telecom answer so a second waiting call cannot
        // be answered accidentally. A successful send is only dispatch; the
        // notification/audio state transition remains the confirmation.
        if (CallNotifListener.isVoipNotifRinging) {
            if (CallNotifListener.answerCall()) {
                Log.d(TAG, "answerCall: dispatched current VoIP notification action; awaiting call-state transition")
                scheduleTelecomVoipAnswerFallback()
                islandWindow?.close()
                return
            }
            if (CallNotifListener.hasPendingCallAction()) {
                Log.d(TAG, "answerCall: notification answer is already pending; waiting for its state transition")
                islandWindow?.close()
                return
            }
            if (!hasActiveCallForTelecomFallback() &&
                CallNotifListener.hasUnambiguousVoipCallTarget() && dispatchHeadsethookToTelecom()
            ) {
                Log.d(TAG, "answerCall: no notification action was dispatched; used Telecom for the sole incoming VoIP call")
                islandWindow?.close()
                return
            }
            Log.w(TAG, "answerCall: current VoIP notification has no usable Answer action; avoiding a global Telecom answer")
            islandWindow?.close()
            return
        }

        // Primary path: HEADSETHOOK → Telecom's HeadsetMediaButton session.
        // Works for cellular calls AND self-managed VoIP (WhatsApp etc.).
        // Telecom maps a SHORT_PRESS during RINGING → answer.
        if (dispatchHeadsethookToTelecom()) {
            Log.d(TAG, "answerCall: dispatched to Telecom session — call should be answered")
            islandWindow?.close()
            return
        }

        // Fallback 1: TelecomManager.acceptRingingCall() — works for non-self-managed.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val telecomManager = getSystemService(TELECOM_SERVICE) as TelecomManager
                if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                    telecomManager.acceptRingingCall()
                    Log.d(TAG, "answerCall: TelecomManager.acceptRingingCall() called")
                } else {
                    Log.w(TAG, "answerCall: ANSWER_PHONE_CALLS permission not granted")
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "answerCall: TelecomManager.acceptRingingCall failed: ${e.message}")
        }

        // Fallback 2: notification "Answer" action PendingIntent. Self-managed VoIP
        // apps don't always honor this (the answer PendingIntent often launches an
        // Activity that gets blocked from a service context), but it's harmless.
        CallNotifListener.answerCall()

        islandWindow?.close()
    }

    /** Some call apps expose an Activity Answer PendingIntent that Android blocks
     *  when invoked by our background notification listener. Give the app a brief
     *  chance to transition first, then use Telecom only for the sole still-ringing
     *  notification-backed call. */
    private fun scheduleTelecomVoipAnswerFallback() {
        Handler(Looper.getMainLooper()).postDelayed({
            val activeCallObserved = hasActiveCallForTelecomFallback()
            if (activeCallObserved) {
                Log.d(TAG, "answerCall: system/audio already reports an active call; skipping Telecom answer fallback")
            }
            if (!CallNotifListener.claimTelecomAnswerFallback(activeCallObserved)) return@postDelayed

            if (CallNotifListener.isVoipNotifRinging && dispatchHeadsethookToTelecom()) {
                Log.d(TAG, "answerCall: notification action did not transition; dispatched Telecom fallback for sole incoming VoIP call")
                return@postDelayed
            }

            CallNotifListener.cancelPendingTelecomAnswerFallback()
            Log.w(TAG, "answerCall: Telecom fallback unavailable for the still-ringing VoIP call")
        }, CallNotifListener.ANSWER_TELECOM_FALLBACK_DELAY_MS)
    }

    private fun hasActiveCallForTelecomFallback(): Boolean {
        val mode = (getSystemService(AUDIO_SERVICE) as AudioManager).mode
        return isInCall || isVoIPCallActive || CallNotifListener.isVoipNotifActive ||
            mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION
    }

    private fun rejectCall() {
        Log.d(TAG, "rejectCall called")

        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val telecomInCall = try {
            (getSystemService(TELECOM_SERVICE) as TelecomManager).isInCall
        } catch (_: SecurityException) { false }
        val notifRinging = CallNotifListener.isVoipNotifRinging
        val notifActive = CallNotifListener.isVoipNotifActive
        val systemRinging = !isInCall && !isVoIPCallActive && !notifActive &&
            (audioManager.mode == AudioManager.MODE_RINGTONE || telecomInCall)
        val ringing = notifRinging || isCallRinging || systemRinging
        val active = !ringing && (notifActive || isInCall || isVoIPCallActive || telecomInCall)
        Log.d(TAG, "rejectCall: ringing=$ringing active=$active (telephonyRinging=$isCallRinging notifRinging=$notifRinging notifActive=$notifActive isInCall=$isInCall isVoIPCallActive=$isVoIPCallActive telecomInCall=$telecomInCall audioMode=${audioManager.mode})")

        if (notifRinging) {
            // Never send a short HEADSETHOOK while a notification says incoming:
            // Telecom interprets that event as ANSWER. Use this call's Decline PI.
            if (CallNotifListener.declineCall()) {
                Log.d(TAG, "rejectCall: dispatched current VoIP decline action; awaiting call-state transition")
                islandWindow?.close()
                return
            }
            Log.w(TAG, "rejectCall: incoming VoIP notification has no usable decline action; not sending a headset toggle")
            islandWindow?.close()
            return
        }

        if (ringing) {
            // The notification listener may not have an action (or access) for a
            // cellular ring. Telecom endCall is safe here; HEADSETHOOK is not.
            if (endTelecomCall()) {
                sendToast(getString(R.string.toast_call_ended))
            } else {
                Log.w(TAG, "rejectCall: Telecom could not reject the incoming call")
            }
            islandWindow?.close()
            return
        }

        if (active) {
            // For notification-backed calls, use that notification's exact Hang
            // up action first so a different Telecom call cannot be ended.
            if (notifActive && CallNotifListener.hangUp()) {
                Log.d(TAG, "rejectCall: dispatched current VoIP hang-up action; awaiting call-state transition")
                islandWindow?.close()
                return
            }
            if (notifActive) {
                if (CallNotifListener.hasPendingCallAction()) {
                    Log.d(TAG, "rejectCall: notification-backed call action is still pending; not dispatching another route")
                    islandWindow?.close()
                    return
                }
                if (!CallNotifListener.hasUnambiguousVoipCallTarget()) {
                    Log.w(TAG, "rejectCall: multiple notification-backed calls are active; avoiding a global Telecom hang-up")
                    islandWindow?.close()
                    return
                }
                if (!CallNotifListener.beginCurrentHangUpFallback()) {
                    Log.w(TAG, "rejectCall: could not claim the current notification-backed call for Telecom fallback")
                    islandWindow?.close()
                    return
                }
                // A short headset event ends an active Telecom call. Claim the
                // current call first so repeated gestures cannot dispatch twice.
                if (dispatchHeadsethookToTelecom()) {
                    Log.d(TAG, "rejectCall: dispatched Telecom end-call event; awaiting call-state transition")
                    islandWindow?.close()
                    return
                }
                CallNotifListener.cancelPendingHangUpFallback()
                Log.w(TAG, "rejectCall: no safe action is available for the current VoIP call")
                islandWindow?.close()
                return
            } else if (dispatchHeadsethookToTelecom()) {
                Log.d(TAG, "rejectCall: dispatched Telecom end-call event; awaiting call-state transition")
                islandWindow?.close()
                return
            }
        }

        if (!active && !ringing) {
            Log.w(TAG, "rejectCall: no ringing or active call state to act on")
            islandWindow?.close()
            return
        }

        if (endTelecomCall()) {
            sendToast(getString(R.string.toast_call_ended))
        } else {
            Log.w(TAG, "rejectCall: no safe action succeeded for the current call stage")
        }
        islandWindow?.close()
    }

    /** TelecomManager.endCall or legacy platform fallback for a call whose stage is known. */
    private fun endTelecomCall(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val telecomManager = getSystemService(TELECOM_SERVICE) as TelecomManager
                val ended = checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED &&
                    telecomManager.endCall()
                Log.d(TAG, "endTelecomCall: TelecomManager.endCall() returned $ended")
                ended
            } else {
                val telephonyService = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
                val telephonyClass = Class.forName(telephonyService.javaClass.name)
                val method = telephonyClass.getDeclaredMethod("getITelephony").apply { isAccessible = true }
                val telephonyInterface = method.invoke(telephonyService)
                val endCallMethod = telephonyInterface.javaClass.getDeclaredMethod("endCall")
                endCallMethod.invoke(telephonyInterface) as? Boolean ?: true
            }
        } catch (e: Exception) {
            Log.w(TAG, "endTelecomCall failed: ${e.message}")
            false
        }
    }

    fun sendToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun processHeadTrackingData(
        samples: List<io.automated.ventures.everypods.bluetooth.HeadMotionProtocol.Sample>,
        receivedGeneration: Long, receivedEpoch: Long, receivedAt: Long,
    ) {
        gestureHandler.post {
            // Delayed/old-connection packets cannot complete a gesture in a different context.
            if (!gestureControllerRunning || receivedGeneration != BluetoothConnectionManager.connectionGeneration() ||
                receivedEpoch != gestureEpoch || SystemClock.elapsedRealtime() - receivedAt > 250) return@post
            gestureStream.onSample(receivedGeneration, receivedAt)
            motionServiceChoice?.let { if (it.onData()) sharedPreferences.edit { putBoolean(MOTION_SERVICE_PREF, it.alternate) } }
            val previous = gestureSnapshot
            reconcileHeadGestures()
            if (previous != gestureSnapshot || receivedEpoch != gestureEpoch || !isHeadTrackingActive) return@post
            HeadTracking.processSamples(samples)
            if (!gestureDetectionRequested) return@post
            val snapshot = gestureSnapshot ?: return@post
            val detector = gestureDetector ?: return@post
            if (BuildConfig.DEBUG && receivedAt - lastMotionDiagnosticAt >= 2000) {
                lastMotionDiagnosticAt = receivedAt
                Log.d("HeadGestures", "Motion samples=${samples.size} h=${samples.minOf { it.horizontal }}..${samples.maxOf { it.horizontal }} " +
                    "v=${samples.minOf { it.vertical }}..${samples.maxOf { it.vertical }} waitingNeutral=${detector.awaitingNeutral} " +
                    "epoch=$receivedEpoch current=$gestureEpoch progress=${detector.status}")
            }
            for (sample in samples) {
                val event = detector.process(sample.horizontal, sample.vertical,
                    snapshot.settings.tuningFor(HeadGesture.NOD, snapshot.gym),
                    snapshot.settings.tuningFor(HeadGesture.SHAKE, snapshot.gym),
                    // Shake/tilt separation needs the turning signal, verified on one service only.
                    sample.lateral.takeIf { verifiedMotion(sample) },
                    snapshot.settings.tuningFor(HeadGesture.TILT, snapshot.gym).takeIf { verifiedMotion(sample) })
                _headGestureStatus.value = detector.status
                detector.outcome?.let { outcome ->
                    if (_headGestureLog.value.firstOrNull()?.outcome != outcome) {
                        _headGestureLog.value = (listOf(HeadGestureLogEntry(System.currentTimeMillis(), outcome)) + _headGestureLog.value).take(30)
                    }
                }
                if (event == null) continue
                reconcileHeadGestures()
                if (snapshot != gestureSnapshot || !gestureDetectionRequested) return@post
                val dispatch = snapshot.settings.resolve(event, snapshot.context, snapshot.announcementAudible)
                Log.d("HeadGestures", "Detected $event context=${snapshot.context} dispatch=$dispatch")
                if (BuildConfig.DEBUG) io.automated.ventures.everypods.utils.HeadMotionRecorder.mark("detected:$event", SystemClock.elapsedRealtime())
                when (dispatch) {
                    is HeadGestureDispatch.Action -> {
                        // Mute owns its own feedback based on the resulting call state.
                        if (dispatch.action != StemAction.MUTE_CALL) gestureAudio.playConfirmation(event == HeadGesture.NOD)
                        executeControlAction(dispatch.action)
                    }
                    is HeadGestureDispatch.Call -> when (dispatch.action) {
                        HeadGestureCallAction.ANSWER -> { gestureAudio.playConfirmation(true); answerCall(); handleIncomingCallOnceConnected = false }
                        HeadGestureCallAction.DECLINE, HeadGestureCallAction.HANG_UP -> { gestureAudio.playConfirmation(false); rejectCall(); handleIncomingCallOnceConnected = false }
                        HeadGestureCallAction.MUTE_TOGGLE -> toggleMicMute()
                    }
                    HeadGestureDispatch.StopAnnouncement -> stopAnnouncement()
                    HeadGestureDispatch.Test -> gestureAudio.playConfirmation(event == HeadGesture.NOD)
                    HeadGestureDispatch.None -> Unit
                }
                // Never interpret the tail of this same radio batch as another action.
                return@post
            }
        }
    }

    private lateinit var connectionReceiver: BroadcastReceiver

    private fun resToUri(resId: Int): Uri? {
        return try {
            Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
                .authority(applicationContext.packageName)
                .appendPath(applicationContext.resources.getResourceTypeName(resId))
                .appendPath(applicationContext.resources.getResourceEntryName(resId)).build()
        } catch (_: Resources.NotFoundException) {
            null
        }
    }

    @Suppress("PrivatePropertyName")
    private val VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV = "+IPHONEACCEV"

    @Suppress("PrivatePropertyName")
    private val VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV_BATTERY_LEVEL = 1

    @Suppress("PrivatePropertyName")
    private val APPLE = 0x004C

    @Suppress("PrivatePropertyName")
    private val ACTION_BATTERY_LEVEL_CHANGED =
        "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED"

    @Suppress("PrivatePropertyName")
    private val EXTRA_BATTERY_LEVEL = "android.bluetooth.device.extra.BATTERY_LEVEL"

    @Suppress("PrivatePropertyName")
    private val PACKAGE_ASI = "com.google.android.settings.intelligence"

    @Suppress("PrivatePropertyName")
    private val ACTION_ASI_UPDATE_BLUETOOTH_DATA = "batterywidget.impl.action.update_bluetooth_data"

    @SuppressLint("MissingPermission")
    fun broadcastBatteryInformation() {
        if (device == null || checkSelfPermission("android.permission.INTERACT_ACROSS_USERS") != PackageManager.PERMISSION_GRANTED) return

        val batteryList = batteryNotification.getBattery()
        val leftBattery = batteryList.find { it.component == BatteryComponent.LEFT }
        val rightBattery = batteryList.find { it.component == BatteryComponent.RIGHT }

        // Calculate unified battery level (minimum of left and right)
        val batteryUnified = minOf(
            leftBattery?.level ?: 100, rightBattery?.level ?: 100
        )

        // Check charging status
        val isLeftCharging = leftBattery?.status == BatteryStatus.CHARGING || leftBattery?.status == BatteryStatus.OPTIMIZED_CHARGING
        val isRightCharging = rightBattery?.status == BatteryStatus.CHARGING || rightBattery?.status == BatteryStatus.OPTIMIZED_CHARGING
        isLeftCharging && isRightCharging

        // Create arguments for vendor-specific event
        val arguments = arrayOf<Any>(
            1, // Number of key/value pairs
            VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV_BATTERY_LEVEL, // IndicatorType: Battery Level
            batteryUnified // Battery Level
        )

        // Broadcast vendor-specific event
        val intent = Intent(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT).apply {
            putExtra(
                BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD,
                VENDOR_SPECIFIC_HEADSET_EVENT_IPHONEACCEV
            )
            putExtra(
                BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD_TYPE,
                BluetoothHeadset.AT_CMD_TYPE_SET
            )
            putExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS, arguments)
            putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            putExtra(BluetoothDevice.EXTRA_NAME, device?.name)
            addCategory("${BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY}.$APPLE")
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sendBroadcastAsUser(
                    intent,
                    UserHandle.getUserHandleForUid(-1),
                    Manifest.permission.BLUETOOTH_CONNECT
                )
            } else {
                sendBroadcastAsUser(intent, UserHandle.getUserHandleForUid(-1))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send vendor-specific event: ${e.message}")
        }

        // Broadcast battery level changes
        val batteryIntent = Intent(ACTION_BATTERY_LEVEL_CHANGED).apply {
            putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            putExtra(EXTRA_BATTERY_LEVEL, batteryUnified)
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                sendBroadcast(batteryIntent, Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                sendBroadcastAsUser(batteryIntent, UserHandle.getUserHandleForUid(-1))
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send battery level broadcast: ${e.message}")
        }

        // Update Android Settings Intelligence's battery widget
        val statusIntent = Intent(ACTION_ASI_UPDATE_BLUETOOTH_DATA).apply {
            setPackage(PACKAGE_ASI)
            putExtra(ACTION_BATTERY_LEVEL_CHANGED, intent)
        }

        try {
            sendBroadcastAsUser(statusIntent, UserHandle.getUserHandleForUid(-1))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send ASI battery level broadcast: ${e.message}")
        }

        Log.d(TAG, "Broadcast battery level $batteryUnified% to system")
    }

    private fun setMetadatas(d: BluetoothDevice) {
        if (checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") != PackageManager.PERMISSION_GRANTED) {
            Log.d(TAG, "no permission BLUETOOTH_PRIVILEGED, returning")
            return
        }
        Log.d(TAG, "has permission BLUETOOTH_PRIVILEGED, proceeding")
        d.let { device ->
            val instance = airpodsInstance
            if (instance != null) {
                val metadataSet = SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_MAIN_ICON,
                    resToUri(instance.model.budCaseRes).toString().toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device, device.METADATA_MODEL_NAME, instance.model.name.toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_DEVICE_TYPE,
                    device.DEVICE_TYPE_UNTETHERED_HEADSET.toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_UNTETHERED_CASE_ICON,
                    resToUri(instance.model.caseRes).toString().toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_UNTETHERED_RIGHT_ICON,
                    resToUri(instance.model.rightBudsRes).toString().toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_UNTETHERED_LEFT_ICON,
                    resToUri(instance.model.leftBudsRes).toString().toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_MANUFACTURER_NAME,
                    instance.model.manufacturer.toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device, device.METADATA_COMPANION_APP, "io.automated.ventures.everypods".toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_UNTETHERED_CASE_LOW_BATTERY_THRESHOLD,
                    "20".toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_UNTETHERED_LEFT_LOW_BATTERY_THRESHOLD,
                    "20".toByteArray()
                ) && SystemApisUtils.setMetadata(
                    device,
                    device.METADATA_UNTETHERED_RIGHT_LOW_BATTERY_THRESHOLD,
                    "20".toByteArray()
                )
                Log.d(TAG, "Metadata set: $metadataSet")
            } else {
                Log.w(
                    TAG,
                    "AirPods instance is not of type AirPodsInstance, skipping metadata setting"
                )
            }
        }
    }

    @Suppress("ClassName")
    private object bluetoothReceiver : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent) {
            val bluetoothDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(
                    "android.bluetooth.device.extra.DEVICE", BluetoothDevice::class.java
                )
            } else {
                intent.getParcelableExtra("android.bluetooth.device.extra.DEVICE") as BluetoothDevice?
            }
            val action = intent.action
            val context = context?.applicationContext
            val name = context?.getSharedPreferences("settings", MODE_PRIVATE)
                ?.getString("name", bluetoothDevice?.name)

            // ACTION_STATE_CHANGED has no EXTRA_DEVICE, so it never enters the
            // device!=null branch below. Xiaomi (and some Pixel paths) often skip
            // ACL_DISCONNECTED / A2DP disconnect when the user turns system BT off
            // (or leaves BLE-only on), leaving the UI stuck on "Connected".
            if (action == BluetoothAdapter.ACTION_STATE_CHANGED && context != null) {
                val state = intent.getIntExtra(
                    BluetoothAdapter.EXTRA_STATE,
                    BluetoothAdapter.ERROR
                )
                LidAutoconnectDiagnostics.logEvent("bluetooth_state", mapOf("state" to state))
                // Classic audio needs STATE_ON. STATE_OFF / TURNING_OFF / BLE_ON
                // (half-on OEM mode) cannot route A2DP — clear local connected state.
                // 15 = STATE_BLE_ON (hidden from public SDK; Xiaomi half-on).
                val classicAudioGone = state == BluetoothAdapter.STATE_OFF ||
                    state == BluetoothAdapter.STATE_TURNING_OFF ||
                    state == 15
                if (classicAudioGone) {
                    ServiceManager.getService()?.let { svc ->
                        synchronized(svc.localCaseObservationLock) {
                            svc.localCaseObservation = null
                            svc.localCaseObservations.clear()
                        }
                        svc.invalidateRemoteCaseEvidence()
                        svc.headsetLinkedHere = false
                    }
                    CrossDevice.onBluetoothStateChanged(context, enabled = false)
                    ServiceManager.getService()?.onHeartRateBluetoothAdapterChanged(false)
                    clearLocalConnectionForDisabledAdapter(context, state)
                } else if (state == BluetoothAdapter.STATE_ON) {
                    CrossDevice.onBluetoothStateChanged(context, enabled = true)
                    MediaController.onBluetoothTurnedOn()
                    // Scan is started once in onCreate and is otherwise sticky-dead after
                    // BT off/on or a failed startScan. Re-arm without requiring force-stop.
                    ServiceManager.getService()?.let { svc ->
                        svc.onHeartRateBluetoothAdapterChanged(true)
                        svc.ensureBleScanning("bt_state_on", force = true)
                        svc.ensureA2dpProxyBound("bt_state_on")
                    }
                }
            }

            if (bluetoothDevice != null && !action.isNullOrEmpty()) {
                Log.d(TAG, "Received bluetooth connection broadcast: action=$action, device=${bluetoothDevice.address}")
                if (BluetoothDevice.ACTION_ACL_CONNECTED == action) {
                    ServiceManager.getService()?.onHeadsetAclConnected(bluetoothDevice.address)

                    val uuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
                    if (isNeverAirPods(bluetoothDevice)) {
                        // A peer phone or computer is never AirPods. Its cached UUIDs never contain the AirPods
                        // service, so the SDP lookup below ran on every connect and paged the peer over classic
                        // Bluetooth (95 lookups to a PC in 2.5 h, and back-to-back to a phone during setup).
                        Log.d(TAG, "Skipping AirPods SDP check for ${bluetoothDevice.address} (peer phone or computer)")
                    } else if (bluetoothDevice.uuids != null && bluetoothDevice.uuids.contains(uuid)) {
                        // UUIDs already cached — fire immediately
                        Log.d(TAG, "UUIDs already cached for ${bluetoothDevice.address}")
                        val intent = Intent(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED).setPackage(context?.packageName)
                        intent.putExtra("name", name)
                        intent.putExtra("device", bluetoothDevice)
                        context?.sendBroadcast(intent)
                    } else {
                        // UUIDs not cached yet — trigger async SDP; ACTION_UUID will follow
                        Log.d(TAG, "UUIDs not cached for ${bluetoothDevice.address}, calling fetchUuidsWithSdp()")
                        bluetoothDevice.fetchUuidsWithSdp()
                        // Fallback: if ACTION_UUID doesn't fire (older Android versions),
                        // check again after SDP should complete (2s) to see if UUIDs got cached
                        Handler(Looper.getMainLooper()).postDelayed({
                            Log.d(TAG, "SDP timeout check for ${bluetoothDevice.address}")
                            if (bluetoothDevice.uuids != null && bluetoothDevice.uuids.contains(uuid)) {
                                Log.d(TAG, "SDP fallback: UUIDs now cached for ${bluetoothDevice.address}, firing broadcast")
                                val detectedIntent = Intent(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED)
                                detectedIntent.putExtra("name", name)
                                detectedIntent.putExtra("device", bluetoothDevice)
                                detectedIntent.setPackage(context?.packageName)
                                context?.sendBroadcast(detectedIntent)
                            } else {
                                Log.w(TAG, "SDP fallback: UUIDs still not cached for ${bluetoothDevice.address}")
                            }
                        }, 2_000L)
                    }
                } else if (BluetoothDevice.ACTION_UUID == action) {
                    // Fires after fetchUuidsWithSdp() completes — catches devices whose UUID
                    // cache was empty at ACL_CONNECTED time (e.g. first connection on a new device)
                    val uuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
                    @Suppress("UNCHECKED_CAST")
                    val uuids = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID, ParcelUuid::class.java)
                    } else {
                        intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID) as? Array<ParcelUuid>
                    }
                    Log.d(TAG, "ACTION_UUID received for ${bluetoothDevice.address}, uuids=${uuids?.map { it.uuid }}")
                    if (uuids != null && uuids.contains(uuid)) {
                        Log.d(TAG, "AirPods UUID found in ACTION_UUID for ${bluetoothDevice.address}")
                        val detectedIntent = Intent(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED)
                        detectedIntent.putExtra("name", name)
                        detectedIntent.putExtra("device", bluetoothDevice)
                        detectedIntent.setPackage(context?.packageName)
                        context?.sendBroadcast(detectedIntent)
                    }
                } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED == action) {
                    // The OS dropped the ACL link for this device. If it's our AirPods,
                    // fire the internal AIRPODS_DISCONNECTED broadcast so our connection
                    // receiver closes the L2CAP socket. Arm peer-drop cooldown only
                    // when `expectingPeerTakeover` is set — i.e. we received a
                    // REQUEST_DISCONNECT/REQUEST_HANDOVER recently enough that the
                    // ceiling hasn't cleared the flag. This is event-based: no timing
                    // arithmetic, no false positives from unrelated ACL drops (case,
                    // range, BT flake), no false negatives from slow takeovers.
                    val savedMac = context?.getSharedPreferences("settings", MODE_PRIVATE)
                        ?.getString("mac_address", null)
                    if (savedMac != null && bluetoothDevice.address == savedMac) {
                        ServiceManager.getService()?.onHeadsetAclDisconnected()
                        val now = SystemClock.elapsedRealtime()
                        // A1 fix: confirmPeerOwnership() clears expectingPeerTakeover early
                        // (when the peer's kAirPodsConnected arrives) and arms the cooldown.
                        // Check the cooldown as a fallback so ACL_DISCONNECTED still recognises
                        // the drop as peer-initiated even after the flag was cleared.
                        val peerTookOver = expectingPeerTakeover || now < peerDropCooldownUntilMs
                        LidAutoconnectDiagnostics.logEvent("acl_disconnected", mapOf(
                            "peerTakeover" to peerTookOver,
                            "reasonCode" to intent.getIntExtra("android.bluetooth.device.extra.DISCONNECT_REASON", -1),
                        ))
                        Log.d(
                            TAG,
                            "<LogCollector:Conn> ACL_DISCONNECTED for AirPods (${bluetoothDevice.address}) — peerTookOver=$peerTookOver (expectingPeerTakeover=$expectingPeerTakeover, cooldownActive=${now < peerDropCooldownUntilMs})"
                        )
                        if (peerTookOver) {
                            peerDropCooldownUntilMs = now + PEER_DROP_COOLDOWN_MS
                            expectingPeerTakeover = false
                            takeoverFlagHandler.removeCallbacks(clearExpectingPeerTakeoverRunnable)
                        }
                        // The AirPods are no longer routing audio through us. Reset
                        // MediaController's lastKnownIsMusicActive edge-trigger state
                        // so a future user play press isn't suppressed by stale "true"
                        // left over from this session — applies whether the peer took
                        // over OR the AirPods autonomously switched away (Apple
                        // auto-switch, OS reconnect, range loss).
                        io.automated.ventures.everypods.utils.MediaController.resetMusicActiveState(preserveCurrentPlayback = peerTookOver)
                        a2dpConnectedToOurMac = false
                        context.sendBroadcast(disconnectedIntent(
                            BluetoothConnectionManager.connectionGeneration()
                        ).apply { `package` = context.packageName })
                    }
                } else if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" ||
                    action == "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED") {
                    // Fallback for older/different Android versions where ACL_CONNECTED may not fire
                    // Instead, detect connection via profile-level events (A2DP/Headset)
                    val connectionState = intent.getIntExtra("android.bluetooth.profile.extra.STATE", -1)
                    Log.d(TAG, "Profile connection state change for ${bluetoothDevice.address}: state=$connectionState (1=connecting, 2=connected, 0=disconnected)")

                    val savedMac = context?.getSharedPreferences("settings", MODE_PRIVATE)
                        ?.getString("mac_address", null)

                    if (savedMac != null && bluetoothDevice.address == savedMac) {
                        // Our own short drop of the music link in a call: the AirPods never left, so nothing here
                        // (the control link, the peers, the call status) may take it for a disconnect.
                        if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" &&
                            ServiceManager.getService()?.isOwnMusicLinkChange(connectionState) == true) return
                        LidAutoconnectDiagnostics.logEvent("profile_state", mapOf(
                            "profile" to if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") "a2dp" else "headset",
                            "state" to connectionState,
                            "previous" to intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1),
                        ))
                        if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") {
                            CrossDevice.observePassiveA2dpState(connectionState)
                            CrossDevice.pushSnapshotIfChanged()
                            ServiceManager.getService()?.observeOfflineAudioProfile(bluetoothDevice.address, connectionState)
                        }
                        // Stamp A2DP transitions for MediaController's flux gate.
                        // Headset transitions don't count — only audio routing matters.
                        if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") {
                            lastA2dpStateChangeMs = System.currentTimeMillis()
                            // Feed the playback hold's phase (connecting → routing).
                            if (connectionState == BluetoothProfile.STATE_CONNECTING) {
                                PlaybackHold.onA2dpConnecting(bluetoothDevice.address)
                            } else if (connectionState == BluetoothProfile.STATE_CONNECTED) {
                                PlaybackHold.onA2dpConnected(bluetoothDevice.address)
                            } else if (connectionState == BluetoothProfile.STATE_DISCONNECTED) {
                                PlaybackHold.onA2dpDisconnected(bluetoothDevice.address)
                            }
                        } else {
                            if (connectionState == BluetoothProfile.STATE_CONNECTED) {
                                ServiceManager.getService()?.onHeadsetProfileConnected()
                            }
                            // Headset (HFP) transitions drive the call-status phases.
                            PlaybackHold.onHeadsetState(bluetoothDevice.address, connectionState)
                        }
                        if (connectionState == BluetoothProfile.STATE_CONNECTED) {
                            if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED" &&
                                lastLidAutoconnectAttemptElapsedMs > 0L &&
                                SystemClock.elapsedRealtime() - lastLidAutoconnectAttemptElapsedMs < 6_000L
                            ) {
                                ServiceManager.getService()?.recordLidA2dpConnected(SystemClock.elapsedRealtime())
                            }
                            Log.d(TAG, "Profile connected for AirPods (${bluetoothDevice.address}), firing AIRPODS_CONNECTION_DETECTED")
                            val detectedIntent = Intent(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED)
                            detectedIntent.putExtra("name", bluetoothDevice.name)
                            detectedIntent.putExtra("device", bluetoothDevice)
                            detectedIntent.setPackage(context?.packageName)
                            context?.sendBroadcast(detectedIntent)
                            // Announce ownership to the cross-device peer on A2DP-connected,
                            // not just on AACP_ACK (line ~4031). Limited-mode destinations
                            // (no AACP) never reach that AACP path — without this, the peer
                            // would never receive an AIRPODS_CONNECTED packet from a limited
                            // taker, losing the proactive confirmation path that powers
                            // confirmPeerOwnership() on the source. Gated on
                            // `CrossDevice.isAvailable` so we don't double-fire when the
                            // AACP path already flipped it false and notified.
                            if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") {
                                if (AirPodsService.isAutonomousPeerConnect()) {
                                    // X1: the OS auto-connected our A2DP to the AirPods (notification
                                    // chime / ringtone / Apple auto-switch) while a peer holds them and
                                    // we have no local takeover intent or media. Claiming ownership here
                                    // would tell the holder it lost the AirPods and bounce audio. Suppress
                                    // the announcement; onAudioSourceReceived will relinquish naturally.
                                    Log.d(TAG, "X1: autonomous A2DP connect (peer holds pods, no local takeover/media) — suppressing ownership announcement")
                                } else {
                                    if (CrossDevice.isAvailable) {
                                        CrossDevice.isAvailable = false
                                        CrossDevice.notifyConnected()
                                        Log.d(TAG, "Notified CrossDevice peer (A2DP connected): AIRPODS_CONNECTED")
                                    }
                                    // Option 1: intentional A2DP hold → claim last-audio lease.
                                    context?.getSharedPreferences("settings", MODE_PRIVATE)?.let { p ->
                                        AudioLeasePrefs.observeA2dpState(p, connectionState)
                                    }
                                    LidAutoconnectDiagnostics.logEvent("a2dp_connected")
                                    ServiceManager.getService()?.updateNotificationContent(true)
                                    ServiceManager.getService()?.applyPeerBattery("audio connected")
                                    ServiceManager.getService()?.onAudioConnectedForPopup()
                                    CrossDevice.confirmPassiveAcquisitionIfHeld()
                                    val sinceLid = SystemClock.elapsedRealtime() - lastLidAutoconnectAttemptElapsedMs
                                    if (lastLidAutoconnectAttemptElapsedMs > 0L && sinceLid < 6_000L) {
                                        LidAutoconnectDiagnostics.logEvent(
                                            "a2dp_outcome",
                                            mapOf("state" to "connected"),
                                        )
                                    }
                                }
                            }
                        } else if (connectionState == BluetoothProfile.STATE_DISCONNECTED) {
                            Log.d(TAG, "Profile disconnected for AirPods (${bluetoothDevice.address})")
                            if (action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") {
                                ServiceManager.getService()?.abortContestedLidAutoconnect(SystemClock.elapsedRealtime())
                                ServiceManager.getService()?.audioDisconnectedAtMs = SystemClock.elapsedRealtime()
                            }
                            a2dpConnectedToOurMac = false
                            ServiceManager.getService()?.updateNotificationContent(false)
                            context?.let { appContext ->
                                appContext.sendBroadcast(disconnectedIntent(
                                    BluetoothConnectionManager.connectionGeneration()
                                ).apply { `package` = appContext.packageName })
                            }
                        }
                    }
                } else if (action == "android.bluetooth.a2dp.profile.action.PLAYING_STATE_CHANGED") {
                    val playingState = intent.getIntExtra("android.bluetooth.profile.extra.STATE", -1)
                    val savedMac = context?.getSharedPreferences("settings", MODE_PRIVATE)
                        ?.getString("mac_address", null)
                    if (savedMac != null && bluetoothDevice.address == savedMac) {
                        Log.d(TAG, "A2DP playing state changed for AirPods (${bluetoothDevice.address}): state=$playingState (10=playing, 11=not playing)")
                        if (playingState == 10) { // BluetoothA2dp.STATE_PLAYING
                            MediaController.restartRouteLandPoller(savedMac)
                        }
                    }
                }
            }
        }
    }

    val externalBroadcastFilter = IntentFilter().apply {
        addAction("io.automated.ventures.everypods.SET_ANC_MODE")
        addAction("io.automated.ventures.everypods.CONVO_DETECT")
    }
    var externalBroadcastReceiver: BroadcastReceiver? = null

    @SuppressLint("InlinedApi", "MissingPermission", "UnspecifiedRegisterReceiverFlag")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (stoppedWithoutBluetoothPermission) {
            stopSelf()
            return START_NOT_STICKY
        }
        io.automated.ventures.everypods.automation.GymAutomationDiagnostics.record(this,
            "service start_command hasIntent=${intent != null} flags=$flags startId=$startId ${io.automated.ventures.everypods.automation.GymAutomationDiagnostics.environment(this)}")
        Log.d(TAG, "Service started with intent action: ${intent?.action}")
        Log.i(StartupGate.TAG, "service onStartCommand action=${intent?.action} flags=$flags startId=$startId")

        // Re-assert FGS on sticky restart / activity retry after a denied first start.
        try {
            startForegroundNotification()
        } catch (e: Exception) {
            Log.w(TAG, "onStartCommand startForeground: ${e.message}")
        }

        if (intent?.action == ACTION_TAKE_FROM_COMPUTER) {
            Log.d(TAG, "Take AirPods from the computer's call (user action)")
            takeFromComputer()
        }
        intent?.getStringExtra(EXTRA_HR_PEER)?.let { peer ->
            when (intent.action) {
                ACTION_HR_RELEASE -> releaseHeartRateTo(peer)
                ACTION_HR_IGNORE -> ignoreHeartRateRequest(peer)
            }
        }
        if (intent?.action == ACTION_HR_TAKE_BACK) takeBackForHeartRate()
        if (intent?.action == "io.automated.ventures.everypods.RECONNECT_AFTER_REVERSE") {
            Log.d(TAG, "reconnect after reversed received, taking over")
            disconnectedBecauseReversed = false
            takeOver("music", manualTakeOverAfterReversed = true)
        }

        if (intent?.action == "io.automated.ventures.everypods.STOP_HR_SHARING") stopHeartRate(source = HeartRateSource.NOTIFICATION)

        if (intent?.action == ACTION_TOGGLE_GYM_MODE) {
            GymModePrefs.setEnabled(this, !GymModePrefs.isEnabled(this))
        }

        if (intent?.action == ACTION_CONNECT_LAST_DEVICE) {
            Log.d(TAG, "reconnect last device tapped")
            reconnectFromSavedMac()
        }

        // Re-enter paths (sticky restart, activity bind churn, Play Billing activity)
        // must not leave Option 1 without a live BLE lid listener.
        if (::bleManager.isInitialized) {
            ensureBleScanning("onStartCommand")
            ensureA2dpProxyBound("onStartCommand")
        }

        return START_STICKY
    }

    /**
     * Whether we, as the holder, release the AirPods to a peer that asked for them. Out of ear does not
     * matter; only pods known to be in the case (nothing to play there) are refused. With no ear data at all,
     * refuse only when neither the L2CAP socket nor A2DP is up: there is nothing to release, and the peer
     * claiming pods in the case would otherwise raise a false handover popup on AACP-less devices (Xiaomi).
     */
    fun shouldReleaseForPeer(): Boolean {
        val state = resolvedEarState()
        if (state.bothInCase == true) return false
        if (state.worn == null && bleManager.getMostRecentStatus() == null) {
            return (::socket.isInitialized && socket.isConnected) || isA2dpConnected()
        }
        return true
    }

    /**
     * Fresh evidence that at least one bud is out of the case and worn (control link, holder or fresh
     * advert/peer report). Unknown counts as not worn, so the playback hold and progress overlay never
     * start for AirPods sitting in a (closed) case.
     */
    private fun airPodsLikelyWorn(): Boolean = resolvedEarState().worn == true

    /**
     * True ONLY when we have *live* evidence from our own control link that both pods are charging, i.e.
     * both are sitting in the case right now. For the cross-source answer use [resolvedEarState].
     *
     * The BLE charging flag is deliberately NOT used here: a pod that has just been taken out of the case
     * keeps advertising `charging=true` for a second or two. When the socket is down we cannot tell and
     * return false.
     */
    private fun areBothPodsInCase(): Boolean {
        val socketUp = ::socket.isInitialized && socket.isConnected
        if (!socketUp) return false
        val batt = batteryNotification.getBattery()
        val left = batt.find { it.component == BatteryComponent.LEFT }
        val right = batt.find { it.component == BatteryComponent.RIGHT }
        if (left == null || right == null) return false
        return (left.status == BatteryStatus.CHARGING || left.status == BatteryStatus.OPTIMIZED_CHARGING) &&
            (right.status == BatteryStatus.CHARGING || right.status == BatteryStatus.OPTIMIZED_CHARGING)
    }

    private val takeoverAttemptFence = io.automated.ventures.everypods.utils.TakeoverAttemptFence()

    @SuppressLint("MissingPermission")
    private fun isComputerPeer(address: String): Boolean = runCatching {
        getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(address)
            .bluetoothClass?.majorDeviceClass == android.bluetooth.BluetoothClass.Device.Major.COMPUTER
    }.getOrDefault(false)

    /** Poll until the computer holders released (or the ack timeout), then connect. */
    private fun awaitComputerRelease(peers: Set<String>, token: Long, startedAt: Long, connect: () -> Unit,
        guardCall: Boolean = false, takingOverFor: String = "") {
        val gate = io.automated.ventures.everypods.utils.ComputerReleaseGate
        val handler = Handler(Looper.getMainLooper())
        if (!takeoverAttemptFence.isCurrent(token)) {
            Log.d(TAG, "takeOver: superseded while waiting for computer release")
            return
        }
        val stillHeld = peers.filter { peer -> CrossDevice.holders.any { it.equals(peer, ignoreCase = true) } }
        val waited = SystemClock.elapsedRealtime() - startedAt
        // The computer refuses while it is in a call; its snapshot may only say so after
        // the request (a call that started moments ago), so check on every poll.
        if (guardCall && stillHeld.isNotEmpty()) {
            val inCall = gate.computersInCall(stillHeld, CrossDevice.freshPeerAudioUse())
            if (inCall.isNotEmpty()) {
                skipTakeoverForComputerCall(inCall, takingOverFor, "while waiting ${waited}ms")
                return
            }
        }
        if (stillHeld.isNotEmpty() && waited < gate.ACK_TIMEOUT_MS) {
            handler.postDelayed({ awaitComputerRelease(peers, token, startedAt, connect, guardCall, takingOverFor) }, gate.POLL_MS)
            return
        }
        val released = stillHeld.isEmpty()
        LidAutoconnectDiagnostics.logEvent("takeover_computer_release", mapOf(
            "released" to released, "waitedMs" to waited))
        Log.d(TAG, "takeOver: computer ${if (released) "released after ${waited}ms" else "did not confirm release in ${waited}ms"}; connecting now")
        connect()
    }

    /**
     * An automatic takeover found a computer holding the AirPods for a call: leave them there and offer a
     * manual "Take AirPods". For media the island says so; the notification stays behind it without a sound,
     * and is all there is for a call ringing here (the island could cover its buttons).
     */
    @SuppressLint("MissingPermission")
    private fun skipTakeoverForComputerCall(peers: Set<String>, takingOverFor: String, stage: String) {
        if (takingOverFor == "call") {
            handleIncomingCallOnceConnected = false
            retryCallTakeoverWhenPeersHangUp(peers)
        }
        LidAutoconnectDiagnostics.logEvent("takeover_skipped_computer_call", mapOf(
            "reason" to takingOverFor, "peers" to peers.joinToString(","), "stage" to stage))
        Log.i(TAG, "takeOver: $peers in a call; leaving the AirPods there ($takingOverFor, $stage)")
        tellAirPodsStay(peers, takingOverFor, heartRate = false)
    }

    /**
     * A peer shares the heart rate and keeps the AirPods: it is asked, and its user decides. Nothing connects here
     * until that peer says they are free, because the AirPods follow whichever device connects last.
     */
    private fun askHeartRateHolders(peers: Set<String>, takingOverFor: String) {
        val request = if (takingOverFor == "call") CrossDevicePackets.REQUEST_HANDOVER else CrossDevicePackets.REQUEST_DISCONNECT
        if (takingOverFor == "call") handleIncomingCallOnceConnected = false
        heartRateBlockedTakeover = HeartRateBlockedTakeover(takingOverFor, callTakeoverIsVoip, SystemClock.elapsedRealtime())
        Log.i(TAG, "takeOver: $peers share the heart rate; asking and leaving the AirPods there ($takingOverFor)")
        peers.forEach { CrossDevice.sendTo(it, request.packet) }
        tellAirPodsStay(peers, takingOverFor, heartRate = true)
    }

    /** A peer's heart rate no longer keeps the AirPods: take them if what started here still goes on. */
    fun onPeerHeartRateReleased() {
        val blocked = heartRateBlockedTakeover ?: return
        heartRateBlockedTakeover = null
        if (SystemClock.elapsedRealtime() - blocked.atMs > HR_BLOCKED_RETRY_MS) return
        val signals = localCallSignals()
        val rules = io.automated.ventures.everypods.utils.peer.CallTakeoverRules
        val wanted = when {
            blocked.reason != "call" -> (getSystemService(AUDIO_SERVICE) as AudioManager).isMusicActive
            blocked.voip -> rules.inVoipCall(signals)
            else -> rules.phoneRinging(signals) || isInCall
        }
        Log.i(TAG, "takeOver: the peer's heart rate no longer keeps the AirPods; still wanted here=$wanted (${blocked.reason})")
        if (!wanted) return
        getSystemService(NotificationManager::class.java).cancel(COMPUTER_CALL_NOTIFICATION_ID)
        Handler(Looper.getMainLooper()).post { infoIsland?.takeIf { it.isVisible }?.close() }
        CoroutineScope(Dispatchers.IO).launch {
            if (blocked.reason == "call") takeOverForCall(blocked.voip, "heart rate released") else takeOver(blocked.reason)
        }
    }

    /**
     * [peer] has the AirPods and its handover is switched off. Told only when the user asked for them by hand: a
     * switch that was turned off on purpose is no news each time something plays here. The attempt goes on, because
     * the AirPods sometimes come over without the other device's help.
     */
    fun onPeerHandoverOff(peer: String) {
        val askedAt = takeByHandAtMs.get()
        if (askedAt == 0L || SystemClock.elapsedRealtime() - askedAt > HANDOVER_OFF_ANSWER_MS) return
        if (!takeByHandAtMs.compareAndSet(askedAt, 0L)) return
        val name = peerDisplayName(peer)
        tellTakeFailed(IslandType.PEER_HANDOVER_OFF, name, getString(R.string.peer_handover_off_title, name),
            getString(R.string.peer_handover_off_text))
    }

    /** A reconnect by hand that started at [askedAt] gave up, and nothing has said why yet. */
    private fun tellReconnectFailed(askedAt: Long) {
        if (!takeByHandAtMs.compareAndSet(askedAt, 0L)) return
        tellNotConnected(::reconnectFromSavedMac)
    }

    /**
     * The AirPods connected for playback and left again within seconds: the other device's Android took them back.
     * The connection may still be retried below us, and can succeed after 7 s (2 January 2027), so the pop-up waits
     * for that, and playback goes on when they arrive, also while the pop-up shows.
     */
    fun onAirPodsLeftAfterHold() {
        if (expectingPeerTakeover) return  // another device asked for them
        CoroutineScope(Dispatchers.IO).launch {
            val start = SystemClock.elapsedRealtime()
            var hereSince: Long? = null
            var told = false
            while (true) {
                delay(250L)
                if (PlaybackHold.isActive || expectingPeerTakeover || areBothPodsInCase()) return@launch
                val now = SystemClock.elapsedRealtime()
                val since = if (isA2dpConnected()) hereSince ?: now else null
                hereSince = since
                when (LeftAfterHold.next(now - start, since?.let { now - it }, connectOutstanding(), told)) {
                    LeftAfterHold.Step.WAIT -> Unit
                    LeftAfterHold.Step.RESUME -> {
                        if (told) dismissTakeFailed()
                        resumeMediaHere()
                        return@launch
                    }
                    LeftAfterHold.Step.TELL -> {
                        told = true
                        tellNotConnected {
                            if (isA2dpConnected()) resumeMediaHere()
                            else takeOver("music", manualTakeOverAfterReversed = true)
                        }
                    }
                    LeftAfterHold.Step.STOP -> return@launch
                }
            }
        }
    }

    private fun connectOutstanding() = offlineAudioCoordinator.snapshot.let {
        it.unresolved || it.phase == io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Phase.RETRY_WAIT
    }

    private fun resumeMediaHere() {
        Handler(Looper.getMainLooper()).post {
            if (!(getSystemService(AUDIO_SERVICE) as AudioManager).isMusicActive)
                MediaController.sendPlay(force = true, routeToRelay = false)
        }
    }

    private fun dismissTakeFailed() {
        Handler(Looper.getMainLooper()).post {
            getSystemService(NotificationManager::class.java).cancel(TAKE_FAILED_NOTIFICATION_ID)
            takeFailedIsland?.takeIf { it.isVisible }?.close()
            takeFailedIsland = null
        }
    }

    private fun tellNotConnected(again: () -> Unit) {
        val holder = CrossDevice.holders.firstOrNull(CrossDevice::isConnectedTo)?.let(::peerDisplayName)
        tellTakeFailed(IslandType.RECONNECT_FAILED, holder,
            getString(R.string.hold_failed, sharedPreferences.getString("name", "AirPods Pro")),
            if (holder != null) getString(R.string.reconnect_failed_held, holder) else getString(R.string.reconnect_failed_text), again)
    }

    private fun tellTakeFailed(type: IslandType, peerName: String?, title: String, text: String,
                               again: (() -> Unit)? = null) {
        Log.i(TAG, "manual take failed: $type")
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(COMPUTER_CALL_CHANNEL_ID,
            getString(R.string.computer_in_call_channel_name), NotificationManager.IMPORTANCE_DEFAULT))
        val builder = NotificationCompat.Builder(this, COMPUTER_CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setTimeoutAfter(COMPUTER_CALL_NOTIFICATION_TIMEOUT_MS)
        Handler(Looper.getMainLooper()).post {
            val shown = runCatching { showTakeFailedIsland(type, peerName, text, again) }
                .onFailure { Log.w(TAG, "take-failed island failed: ${it.message}") }.getOrDefault(false)
            runCatching { nm.notify(TAKE_FAILED_NOTIFICATION_ID, builder.setSilent(shown).build()) }
                .onFailure { Log.w(TAG, "take-failed notification failed: ${it.message}") }
        }
    }

    private fun showTakeFailedIsland(type: IslandType, peerName: String?, text: String, again: (() -> Unit)?): Boolean {
        val surface = PopupPolicy.computerCallSurface(
            islandOn = sharedPreferences.getBoolean("show_island_popup", true),
            sheetOn = sharedPreferences.getBoolean("show_bottom_sheet_popup", false),
            inCall = isInAnyCall(),
            locked = getSystemService(android.app.KeyguardManager::class.java).isKeyguardLocked,
            sinceShownMs = null,
        )
        if (surface != PopupSurface.ISLAND || islandOpen || !Settings.canDrawOverlays(this)) return false
        infoSheet?.close()
        val island = IslandWindow(applicationContext)
        island.detailText = text
        island.onTake = again
        takeFailedIsland = island
        islandWindow = island
        infoIsland = island
        island.show(sharedPreferences.getString("name", "AirPods Pro").toString(), 0, this, type, otherDeviceName = peerName)
        popupShownAtMs = SystemClock.elapsedRealtime()
        return true
    }

    /** Says that the AirPods stay with [peers] and offers to take them. */
    @SuppressLint("MissingPermission")
    private fun tellAirPodsStay(peers: Set<String>, takingOverFor: String, heartRate: Boolean) {
        val name = runCatching {
            getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(peers.first()).let { it.alias ?: it.name }
        }.getOrNull() ?: getString(R.string.computer_in_call_generic_name)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(COMPUTER_CALL_CHANNEL_ID,
            getString(R.string.computer_in_call_channel_name), NotificationManager.IMPORTANCE_DEFAULT))
        val take = PendingIntent.getService(this, 0, Intent(this, AirPodsService::class.java)
            .setPackage(packageName).setAction(ACTION_TAKE_FROM_COMPUTER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val builder = NotificationCompat.Builder(this, COMPUTER_CALL_CHANNEL_ID)
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle(getString(if (heartRate) R.string.peer_heart_rate_title else R.string.computer_in_call_title, name))
            .setContentText(getString(
                if (heartRate) R.string.peer_heart_rate_text else if (takingOverFor == "call") R.string.computer_in_call_text_phone_call else R.string.computer_in_call_text_media))
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setTimeoutAfter(COMPUTER_CALL_NOTIFICATION_TIMEOUT_MS)
            .addAction(R.drawable.ic_bluetooth, getString(R.string.computer_in_call_take), take)
        Handler(Looper.getMainLooper()).post {
            val shown = takingOverFor == "music" && runCatching { showComputerCallIsland(name, heartRate) }
                .onFailure { Log.w(TAG, "computer-call island failed: ${it.message}") }.getOrDefault(false)
            Log.d(TAG, "computer-call island shown=$shown")
            runCatching { nm.notify(COMPUTER_CALL_NOTIFICATION_ID, builder.setSilent(shown).build()) }
                .onFailure { Log.w(TAG, "computer-call notification failed: ${it.message}") }
        }
    }

    private fun submitExplicitAudioIntent(target: BluetoothDevice?,
        trigger: io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger,
        takeoverToken: Long? = null) {
        if (target == null) return
        val intentId = explicitAudioIntentIds.decrementAndGet()
        if (takeoverToken != null) explicitAudioTakeoverTokens[intentId] = takeoverToken
        offlineAudioDriver.submit(io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Intent(
            intentId, target.address, trigger, SystemClock.elapsedRealtime() + 45_000L,
        ))
    }

    /**
     * The AirPods opened a link to this phone. They often bring up A2DP on their
     * own shortly after; if they have not after [HEADSET_LINK_MEDIA_CHECK_DELAY_MS]
     * and media is playing here, ask MediaController to take the route. Without
     * this, a takeover that gave up while the AirPods were unreachable leaves
     * them sitting on a bare link until they drop it.
     */
    fun onHeadsetAclConnected(address: String) {
        val saved = sharedPreferences.getString("mac_address", null)
        if (saved == null || !saved.equals(address, ignoreCase = true)) return
        headsetLinkedHere = true
        headsetUseEvidence.clear()
        lidAutoconnectHandler.removeCallbacks(headsetLinkMediaCheck)
        lidAutoconnectHandler.postDelayed(headsetLinkMediaCheck, HEADSET_LINK_MEDIA_CHECK_DELAY_MS)
    }

    /** The link is gone, so a pending check would only page AirPods that just left. */
    fun onHeadsetAclDisconnected() {
        callLinkRepair.onAirPodsLost()
        headsetLinkedHere = false
        lidAutoconnectHandler.removeCallbacks(headsetLinkMediaCheck)
    }

    private val headsetLinkMediaCheck = Runnable {
        val mac = sharedPreferences.getString("mac_address", null) ?: return@Runnable
        val a2dpHere = try {
            bluetoothA2dpProxy?.connectedDevices?.any { it.address.equals(mac, ignoreCase = true) } == true
        } catch (_: SecurityException) { false }
        if (a2dpHere) return@Runnable
        val peerUsingAudio = CrossDevice.anyPeerUsingAudio()
        val restore = io.automated.ventures.everypods.bluetooth.audio.HeadsetLinkRestore.shouldRestore(
            autoConnectEnabled = AudioLeasePrefs.isFeatureEnabled(sharedPreferences),
            lastHolderHere = AudioLeasePrefs.isLeaseHolder(sharedPreferences),
            // A peer that just asked us to yield (cooldown) gets the AirPods, even if they
            // bounce back to us while its connect is still in progress.
            peerHolding = CrossDevice.isAvailable || expectingPeerTakeover ||
                SystemClock.elapsedRealtime() < peerDropCooldownUntilMs,
            peerUsingAudio = peerUsingAudio,
        )
        LidAutoconnectDiagnostics.logEvent("headset_link_restore", mapOf("decision" to restore))
        if (restore) {
            // Connect only: don't resume whatever was paused when the link dropped.
            MediaController.clearAutoPlayForPassiveConnect("headset_link")
            val target = runCatching {
                getSystemService(BluetoothManager::class.java).adapter?.getRemoteDevice(mac)
            }.getOrNull()
            submitExplicitAudioIntent(target,
                io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.MEDIA)
            return@Runnable
        }
        MediaController.onHeadsetLinkAvailable(peerUsingAudio = peerUsingAudio)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    @SuppressLint("MissingPermission", "HardwareIds")
    fun takeOver(
        takingOverFor: String,
        manualTakeOverAfterReversed: Boolean = false,
        startHeadTrackingAgain: Boolean = false
    ) {
        // A user/call/media takeover supersedes any queued passive lid reservation.
        CrossDevice.cancelPassiveAcquisition()
        if (manualTakeOverAfterReversed) takeByHandAtMs.set(SystemClock.elapsedRealtime())
        if (!manualTakeOverAfterReversed && takingOverFor in setOf("music", "call")) {
            val connections = io.automated.ventures.everypods.relay.DeviceConnectionStore(this)
            connections.migrate(CrossDevice.configuredPeers)
            // Local Play is an independent connection intent, even with no saved peers
            // or cross-device coordination disabled. Reachable peers are still asked
            // to release below; the media preference and route/ear checks still apply.
            val handoverAvailable = takingOverFor == "music" ||
                (getSharedPreferences("settings", MODE_PRIVATE).getBoolean("cross_device_enabled", true) &&
                    connections.allowsAutomaticHandover(CrossDevice.configuredPeers, CrossDevice.holders.filter(CrossDevice::isConnectedTo)))
            if (io.automated.ventures.everypods.relay.DeviceConnectionStore.emitting || !handoverAvailable) {
                Log.i(TAG, "Automatic handover skipped: emitting=${io.automated.ventures.everypods.relay.DeviceConnectionStore.emitting} handoverAvailable=$handoverAvailable holders=${CrossDevice.holders.size}")
                return
            }
        }
        if (takingOverFor == "reverse") {
            aacpManager.sendControlCommand(
                AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value, 1
            )
            aacpManager.sendMediaInformataion(
                localMac
            )
            aacpManager.sendHijackReversed(
                localMac
            )
            submitExplicitAudioIntent(device,
                io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.MANUAL)

        }
        val ownsConnection = aacpManager.getControlCommandStatus(AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION)?.value?.get(0)?.toInt()
        Log.d(TAG, "owns connection: $ownsConnection")

        // ── In-case gate ──────────────────────────────────────────────────────────
        // If both pods are sitting in the case, never force an A2DP connection —
        // that would yank audio off the phone speaker onto silent in-case pods and
        // interrupt playback. Auto-move on wear is handled separately by
        // processEarDetectionChange() once a pod is actually placed in an ear.
        val earState = resolvedEarState()
        Log.d(TAG, "takeOver: ear_state worn=${earState.worn} bothInCase=${earState.bothInCase} " +
            "source=${earState.source.label} ageMs=${earState.ageMs}")
        val inCaseBlocks = earState.bothInCase == true &&
            !(manualTakeOverAfterReversed &&
                earState.source == io.automated.ventures.everypods.utils.peer.EarStateResolver.Source.STORED_MEMORY)
        if (takingOverFor != "reverse" && inCaseBlocks) {
            Log.d(TAG, "takeOver: both AirPods are in the case (source=${earState.source.label}) — " +
                "staying on current output, no connect")
            return
        }

        // Arm the music-takeover window. The user pressed play here, so they want
        // the AirPods on this device. Stamped before the "already A2DP connected"
        // early-return below: on a cold-connect the AirPods auto-reconnect A2DP
        // themselves, so takeOver() often no-ops here — but onAudioSourceReceived()
        // still needs to know a music takeover is in flight so it re-claims AACP
        // ownership instead of relinquishing to the previously-connected device.
        if (takingOverFor == "music") {
            lastMusicTakeoverMs = System.currentTimeMillis()
        }
        // Reason-agnostic intent stamp (music, call, …) for the X1 autonomous-connect
        // guard. Distinct from lastMusicTakeoverMs so call takeovers are covered too.
        lastTakeoverIntentMs = System.currentTimeMillis()

        // ── Gates (takeover toggles) ──────────────────────────────────────────────
        // Out of ear never blocks a takeover: the user asked for the AirPods here, and our own advert
        // can lag the real ear state (a peer holding them reported both in ear 2.4 s earlier on 3 Dec).
        // Only pods known to be in the case are refused, above.

        val shouldTakeOverPState = when (takingOverFor) {
            "music" -> config.takeoverWhenMediaStart
            "call" -> callTakeoverEnabled()
            else -> false
        }
        if (!shouldTakeOverPState) {
            Log.d(TAG, "Not taking over audio, phone state takeover disabled")
            return
        }

        val takeoverToken = takeoverAttemptFence.next()
        offlineAudioDriver.invalidateRelease()
        LidAutoconnectDiagnostics.logEvent("takeover_intent", mapOf("reason" to takingOverFor, "generation" to takeoverToken))
        if (takingOverFor != "music") {
            handleIncomingCallOnceConnected = true
        }

        // If AirPods are already A2DP-connected to this device, nothing to do.
        val a2dpProxy = bluetoothA2dpProxy
        if (a2dpProxy != null) {
            val a2dpDevice = a2dpProxy.connectedDevices.find { it.address == macAddress }
            if (a2dpDevice != null) {
                Log.d(TAG, "takeOver: already A2DP connected and own the route — no-op, no popup")
                // Do NOT call showTakeoverIsland() here: nothing was taken over.
                // The route was already live before this call.
                // Option 1: successful hold still transfers/claims the lease (any takeOver).
                AudioLeasePrefs.claimLease(sharedPreferences, "takeover_already_holding")
                return
            }
        }

        Log.d(TAG, "takeOver START: macAddress=$macAddress, taking over for $takingOverFor")
        val bluetoothManager = getSystemService(BluetoothManager::class.java)
        val bluetoothAdapter = bluetoothManager.adapter
        device = bluetoothAdapter.bondedDevices.find { it.address == macAddress }

        if (device != null) {
            if (config.bleOnlyMode) {
                Log.d(TAG, "BLE-only mode: showing connecting status without L2CAP connection")
                updateNotificationContent(true, config.deviceName, batteryNotification.getBattery())
            } else {
                // Ask the peer (if any) to release the AirPods before we try to
                // connect. Without this, a device holding the A2DP link (Pixel)
                // never learns it should pause and drop — our connect() silently
                // no-ops on limited-mode devices that can't force a takeover.
                var requestedPeers: Set<String> = emptySet()
                if (CrossDevice.isPeerConnected) {
                    val connections = io.automated.ventures.everypods.relay.DeviceConnectionStore(this)
                    requestedPeers = connections.onlineHandoverPeers(CrossDevice.configuredPeers.filter(CrossDevice::isConnectedTo))
                    // Never pull the AirPods out of a computer's call automatically, nor out of any
                    // peer's call for a call of our own. A manual
                    // takeover (Take AirPods) still goes through.
                    if (!manualTakeOverAfterReversed && takingOverFor in setOf("music", "call")) {
                        val inCall = io.automated.ventures.everypods.utils.ComputerReleaseGate.computersInCall(
                            io.automated.ventures.everypods.utils.ComputerReleaseGate.computerHolders(
                                requestedPeers, CrossDevice.holders) { takingOverFor == "call" || isComputerPeer(it) },
                            CrossDevice.freshPeerAudioUse())
                        if (inCall.isNotEmpty()) {
                            skipTakeoverForComputerCall(inCall, takingOverFor, "before request")
                            return
                        }
                        val sharing = requestedPeers.filter { peer ->
                            CrossDevice.keepsForHeartRate(peer) && CrossDevice.holders.any { it.equals(peer, ignoreCase = true) }
                        }.toSet()
                        if (sharing.isNotEmpty()) {
                            askHeartRateHolders(sharing, takingOverFor)
                            return
                        }
                    }
                    // A call request also passes the holder's 3 s guard against media ping-pong.
                    val request = if (takingOverFor == "call") CrossDevicePackets.REQUEST_HANDOVER
                        else CrossDevicePackets.REQUEST_DISCONNECT
                    Log.d(TAG, "takeOver: sending $request to BT handover peers")
                    requestedPeers.forEach { peer ->
                        // Only a takeover by hand gets here while that peer shares the heart rate.
                        CrossDevice.sendTo(peer, if (manualTakeOverAfterReversed && CrossDevice.keepsForHeartRate(peer))
                            CrossDevicePackets.REQUEST_TAKE.packet else request.packet)
                    }
                }

                // Playback hold: pause the user's media via transient audio focus while the
                // peer releases and the AirPods connect; released once media is verified on
                // the AirPods (docs/dev/playback-hold.md). Started before any computer-release
                // wait so the speaker stays quiet for that phase too. On retry a hold is
                // already active and is kept.
                val worn = airPodsLikelyWorn()
                // Media is held whenever the ear state is known and the pods are not in the case: out of
                // the ear too, so nothing plays on the speaker while they connect (the hold then stays
                // paused until a bud is worn, see PlaybackHold.connected). Unknown → no hold, so a closed
                // case with no link never pauses the user's media for nothing.
                val holdEar = resolvedEarState()
                val holdable = holdEar.worn != null && holdEar.bothInCase != true
                if (takingOverFor == "music" && macAddress.isNotEmpty() &&
                    sharedPreferences.getBoolean("hold_playback_until_connected", false) &&
                    !PlaybackHold.isActive && holdable
                ) {
                    PlaybackHold.start(
                        macAddress,
                        config.deviceName.ifEmpty { sharedPreferences.getString("name", null) ?: "AirPods" },
                        null
                    )
                }
                // Calls are never held: just show handover progress in the bottom popup.
                if (takingOverFor == "music" && !holdable) Log.d(TAG, "takeOver: ear state unknown or pods in case — no playback hold")
                if (takingOverFor == "call" && !worn) Log.d(TAG, "takeOver: no fresh evidence a bud is worn — no call progress")
                if (takingOverFor == "call" && macAddress.isNotEmpty()) {
                    val name = config.deviceName.ifEmpty { sharedPreferences.getString("name", null) ?: "AirPods" }
                    if (worn) PlaybackHold.startCall(macAddress, name)
                    PlaybackHold.expectCallSound(macAddress, name)
                }

                val targetDevice = device
                val connect = {
                    Log.d(TAG, "takeOver: calling connectAudio()")
                    PlaybackHold.onConnectStarted()
                    if (takingOverFor == "music" && macAddress.isNotEmpty()) {
                        MediaController.armPendingMusicTakeover(macAddress)
                    }
                    submitExplicitAudioIntent(targetDevice,
                        if (takingOverFor == "call") io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.CALL
                        else io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.MEDIA,
                        takeoverToken)
                }
                // A computer holder needs a moment to drop its link; connecting
                // during its teardown made the first page fail with a 30 s timeout.
                val gate = io.automated.ventures.everypods.utils.ComputerReleaseGate
                val computerHolders = gate.computersToAwait(
                    gate.computerHolders(requestedPeers, CrossDevice.holders, ::isComputerPeer),
                    CrossDevice.freshPeerAudioUse(), manual = manualTakeOverAfterReversed)
                if (computerHolders.isEmpty()) {
                    connect()
                } else {
                    Log.d(TAG, "takeOver: waiting for computer holder(s) $computerHolders to release before connecting")
                    awaitComputerRelease(computerHolders, takeoverToken, SystemClock.elapsedRealtime(), connect,
                        guardCall = !manualTakeOverAfterReversed, takingOverFor = takingOverFor)
                }

            }
        } else {
            Log.w(TAG, "takeOver: device not found in bondedDevices!")
        }

        Log.d(TAG, "takeOver COMPLETE (popup deferred until A2DP route lands)")
        // Popup is no longer fired here. It used to appear instantly on play
        // press, before the connection was actually established (~3 s ahead of
        // the real route). Now MediaController invokes showTakeoverIsland()
        // from its AudioDeviceCallback when the AirPods become the live audio
        // output — matches what the user actually sees/hears.
    }

    /**
     * Show the "taking over" island. Called by MediaController once the
     * audio route is actually live for the AirPods (AudioDeviceCallback fired
     * with our MAC). Safe to call from any thread — showIsland posts to UI.
     */
    fun showTakeoverIsland() {
        // The playback hold's overlay owns the CONNECTED look while a hold is active.
        if (PlaybackHold.isActive) return
        try {
            val battery = batteryNotification.getBattery()
            val left = battery.find { it.component == BatteryComponent.LEFT }?.level
            val right = battery.find { it.component == BatteryComponent.RIGHT }?.level
            if (left == null || right == null) {
                Log.d(TAG, "showTakeoverIsland: battery not ready yet, skipping island")
                return
            }
            showPopupFor(PopupEvent.HANDOVER_HERE, IslandType.TAKING_OVER)
        } catch (e: Exception) {
            Log.w(TAG, "showTakeoverIsland failed: ${e.message}")
        }
    }

    private fun createBluetoothSocket(
        adapter: BluetoothAdapter, device: BluetoothDevice, uuid: ParcelUuid
    ): BluetoothSocket {
        val type = 3 // L2CAP
        val constructorSpecs = listOf(
            arrayOf(adapter, device, type, true, true, 0x1001, uuid), // A16QPR3
            arrayOf(device, type, true, true, 0x1001, uuid),
            arrayOf(device, type, 1, true, true, 0x1001, uuid),
            arrayOf(type, 1, true, true, device, 0x1001, uuid),
            arrayOf(type, true, true, device, 0x1001, uuid)
        )

        val constructors = BluetoothSocket::class.java.declaredConstructors
        Log.d(TAG, "BluetoothSocket has ${constructors.size} constructors:")

        constructors.forEachIndexed { index, constructor ->
            val params = constructor.parameterTypes.joinToString(", ") { it.simpleName }
            Log.d(TAG, "Constructor $index: ($params)")
        }

        var lastException: Exception? = null
        var attemptedConstructors = 0

        for ((index, params) in constructorSpecs.withIndex()) {
            try {
                Log.d(TAG, "Trying constructor signature #${index + 1}")
                attemptedConstructors++

                val paramTypes =
                    params.map { it::class.javaPrimitiveType ?: it::class.java }.toTypedArray()
                val constructor = BluetoothSocket::class.java.getDeclaredConstructor(*paramTypes)
                constructor.isAccessible = true
                return constructor.newInstance(*params) as BluetoothSocket

            } catch (e: Exception) {
                Log.e(TAG, "Constructor signature #${index + 1} failed: ${e.message}")
                lastException = e
            }
        }

        val errorMessage =
            "Failed to create BluetoothSocket after trying $attemptedConstructors constructor signatures"
        Log.e(TAG, errorMessage)
        showSocketConnectionFailureNotification(errorMessage)
        throw lastException ?: IllegalStateException(errorMessage)
    }

    // Updated each time a non-empty AACP frame is read; watchdog uses it to detect a dead link.
    @Volatile private var lastBytesAtMs: Long = 0L
    @Volatile private var connectAttemptCounter: Int = 0

    // Single in-flight gate. Set true at the very start of [connectToSocket] and cleared in finally.
    // Stops the BLE listener from spawning a second concurrent connect attempt every 5 s.
    // A full attempt is at most 4 × 5 s connects + 7 s of backoff (~27 s); anything held far
    // longer is a wedged thread, and the gate is reclaimed instead of blocking forever.
    private val connectInFlight = io.automated.ventures.everypods.bluetooth.connection.InFlightGate(
        maxHoldMs = 60_000L, now = { SystemClock.elapsedRealtime() },
    )

    /**
     * Long-lived A2DP profile proxy, acquired on service start and held for the
     * lifetime of the service. We poll [BluetoothA2dp.getConnectedDevices] before
     * each connect to verify that *this phone* is the active A2DP sink for the
     * AirPods. If A2DP says we are NOT connected, another device (iPhone/Mac)
     * is the active sink and we must not snatch the L2CAP slot.
     *
     * Closing the proxy in [onDestroy] releases the system binding.
     */
    @Volatile private var bluetoothA2dpProxy: android.bluetooth.BluetoothA2dp? = null

    /**
     * Refreshes [a2dpConnectedToOurMac] from the live profile proxy. Called at
     * each connect-attempt entry point so we always have a fresh signal.
     *
     * Returns true if we have no proxy yet (unknown → don't gate) or A2DP reports
     * our MAC connected. Returns false only when we have positive evidence that
     * another device owns the audio sink.
     */
    @SuppressLint("MissingPermission")
    private fun isA2dpConnectedTo(mac: String): Boolean {
        if (mac.isEmpty()) return false
        val adapter = try {
            getSystemService(BluetoothManager::class.java).adapter
        } catch (_: Exception) {
            null
        }
        // Classic A2DP requires STATE_ON. isEnabled() is false for STATE_OFF and
        // STATE_BLE_ON (Xiaomi half-on) — never report connected in those states.
        if (adapter == null || !adapter.isEnabled) {
            a2dpConnectedToOurMac = false
            return false
        }
        val proxy = bluetoothA2dpProxy ?: return true.also {
            // Cache stays optimistic until the proxy connects.
            a2dpConnectedToOurMac = true
        }
        val connected = try {
            val sinks = proxy.connectedDevices
            val hit = sinks.any { it.address == mac }
            if (!hit) {
                val summary = sinks.joinToString(prefix = "[", postfix = "]") {
                    val n = try { it.name } catch (_: Exception) { "?" }
                    "$n/${it.address}"
                }
                Log.d(
                    TAG,
                    "<LogCollector:Conn> A2DP check miss for $mac; localProxySinks=$summary " +
                        "(empty list ⇒ nothing connected here; non-empty other MAC ⇒ different sink on this phone)"
                )
                maybeRecoverAfterA2dpMiss(mac, summary)
            }
            hit
        } catch (e: Exception) {
            Log.w(TAG, "isA2dpConnectedTo failed: ${e.message}")
            return true
        }
        a2dpConnectedToOurMac = connected
        return connected
    }

    /**
     * Acquire the long-lived A2DP proxy in [onCreate]. Released in [onDestroy].
     */
    @SuppressLint("MissingPermission")
    private fun acquireA2dpProxy() {
        val adapter = try {
            getSystemService(BluetoothManager::class.java).adapter
        } catch (_: Exception) {
            return
        }
        adapter?.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.A2DP) {
                    bluetoothA2dpProxy = proxy as android.bluetooth.BluetoothA2dp
                    // Reconcile a previously issued OS command without replaying it.
                    Handler(Looper.getMainLooper()).post { offlineAudioDriver.reconcilePending() }
                    // Refresh our local-sink gate as soon as the proxy is ready. If
                    // an app update/restart killed the process-owned AACP socket while
                    // Android kept A2DP connected, reconnect immediately instead of
                    // waiting for another BLE status broadcast (which can be minutes
                    // later while the buds remain worn and idle).
                    val mac = try {
                        sharedPreferences.getString("mac_address", "") ?: ""
                    } catch (_: Exception) {
                        ""
                    }
                    if (mac.isNotEmpty() && isA2dpConnectedTo(mac)) {
                        Log.d(
                            TAG,
                            "<LogCollector:Conn> A2DP proxy confirms AirPods already connected; " +
                                "queueing immediate AACP reconnect"
                        )
                        Handler(Looper.getMainLooper()).postDelayed({
                            if (isConnected()) {
                                Log.d(TAG, "<LogCollector:Conn> startup reconnect skipped — AACP is already connected")
                                return@postDelayed
                            }
                            val target = try { adapter.getRemoteDevice(mac) } catch (e: Exception) {
                                Log.w(TAG, "<LogCollector:Conn> startup reconnect has invalid saved AirPods address", e)
                                return@postDelayed
                            }
                            CoroutineScope(Dispatchers.IO).launch {
                                connectToSocket(adapter, target)
                            }
                        }, 1_000L)
                    }
                    Log.d(TAG, "A2DP profile proxy acquired")
                }
            }

            override fun onServiceDisconnected(profile: Int) {
                if (profile == BluetoothProfile.A2DP) {
                    bluetoothA2dpProxy = null
                    Log.d(TAG, "A2DP profile proxy disconnected")
                    // System dropped the profile binder — rebind and keep BLE lid path alive
                    // so Option 1 does not require a process restart.
                    Handler(Looper.getMainLooper()).post {
                        ensureA2dpProxyBound("a2dp_proxy_disconnected")
                        if (::bleManager.isInitialized) {
                            ensureBleScanning("a2dp_proxy_disconnected")
                        }
                    }
                }
            }
        }, BluetoothProfile.A2DP)
    }

    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
    fun connectToSocket(
        adapter: BluetoothAdapter, device: BluetoothDevice, manual: Boolean = false
    ) {
        // Manual user-initiated connects bypass all auto-reconnect gates.
        if (!manual) {
            val now = SystemClock.elapsedRealtime()
            if (now < peerDropCooldownUntilMs) {
                Log.d(
                    TAG,
                    "<LogCollector:Conn> connect blocked by peer-drop cooldown (${peerDropCooldownUntilMs - now} ms left)"
                )
                return
            }
            // A2DP gate: if Android isn't routing audio to the AirPods, another
            // device is the active sink. Don't snatch the L2CAP slot.
            val deviceMac = try { device.address } catch (_: Exception) { "" }
            if (!automaticControlSocketAllowed(device)) {
                // BluetoothA2dp.connectedDevices on THIS phone only lists sinks connected
                // to us — we cannot name the foreign holder (Xiaomi/Mac/etc.). Log local
                // proxy state so QA can tell "no sink here" vs "we hold a different sink".
                val proxySinks = try {
                    bluetoothA2dpProxy?.connectedDevices?.joinToString(prefix = "[", postfix = "]") {
                        val n = try { it.name } catch (_: Exception) { "?" }
                        "$n/${it.address}"
                    } ?: "[proxy=null]"
                } catch (e: Exception) {
                    "[error=${e.message}]"
                }
                val lidPending = pendingLidAutoconnectRunnable != null ||
                    (lastLidAutoconnectAttemptElapsedMs > 0L &&
                        SystemClock.elapsedRealtime() - lastLidAutoconnectAttemptElapsedMs < 6_000L)
                val hint = resolveA2dpOwnerHint()
                Log.d(
                    TAG,
                    "<LogCollector:Conn> connect blocked — A2DP not connected to us for $deviceMac " +
                        "(localProxySinks=$proxySinks; ownerKind=${hint.kind}; " +
                        "ownerMac=${hint.ownerMac ?: "-"}; displayName=${hint.displayName ?: "-"}; " +
                        "lidAutoconnectRecent=$lidPending)"
                )
                logLidOwnerContext("connect_blocked_a2dp", hint)
                if (lidPending) {
                    Log.d(
                        TAG,
                        "<LogCollector:LidLease> connectToSocket gated until A2DP lands after connectAudio " +
                            "(expected brief race; lid path retries connectAudio, not L2CAP)"
                    )
                    // If a CrossDevice peer is the known holder, soft-notify once for this lid.
                    // foreign_or_unknown during the race after our own connectAudio is common —
                    // only toast when we positively know a peer holds.
                    if (hint.kind == "peer_cross_device") {
                        maybeNotifyLidOtherOwner("connect_blocked_peer")
                    }
                }
                return
            }
        } else {
            // User pressed connect — they want to take over. Clear the cooldown
            // AND the expectingPeerTakeover flag (a subsequent peer REQUEST_DISCONNECT
            // can re-arm cleanly; without the clear, the next markPeerTakeoverAttempt
            // would just refresh an already-true flag — harmless but confusing).
            peerDropCooldownUntilMs = 0L
            expectingPeerTakeover = false
            takeoverFlagHandler.removeCallbacks(clearExpectingPeerTakeoverRunnable)
        }
        // Hard dedup: if we already have an open L2CAP socket to the AirPods,
        // don't open another one. AirPods will not tolerate two concurrent
        // AACP sessions and will kick the client (both sockets bytesRead=-1)
        // after ~10-15 s. The `connectInFlight` AtomicBoolean below only
        // covers the window WHILE a connect is being attempted; it releases
        // as soon as the socket is established, so any subsequent trigger
        // (BLE listener kick, AIRPODS_CONNECTION_DETECTED broadcast, ACL_CONNECTED
        // handler — all of which call connectToSocket()) would otherwise sail
        // through and open a duplicate. Check for an existing live socket here
        // as the authoritative gate.
        if (this::socket.isInitialized && socket.isConnected) {
            Log.d(TAG, "<LogCollector:Conn> connect skipped — socket already open to AirPods (manual=$manual)")
            return
        }
        when (val gate = connectInFlight.tryAcquire()) {
            is io.automated.ventures.everypods.bluetooth.connection.InFlightGate.Result.Busy -> {
                Log.d(TAG, "<LogCollector:Conn> connect already in flight for ${gate.heldForMs} ms, skipping (manual=$manual)")
                return
            }
            is io.automated.ventures.everypods.bluetooth.connection.InFlightGate.Result.Reclaimed ->
                Log.w(TAG, "<LogCollector:Conn> previous connect wedged for ${gate.heldForMs} ms; reclaiming (manual=$manual)")
            io.automated.ventures.everypods.bluetooth.connection.InFlightGate.Result.Acquired -> Unit
        }
        val gateToken = connectInFlight.token()
        try {
            connectToSocketLocked(adapter, device, manual)
        } finally {
            connectInFlight.release(gateToken)
        }
    }

    /** A missing proxy or failed query is unknown, never permission to seize the control socket. */
    private fun automaticControlSocketAllowed(device: BluetoothDevice): Boolean =
        io.automated.ventures.everypods.bluetooth.audio.AutomaticControlSocketGate.allows {
            lidA2dpConnectionStateOrNull(device)?.let { it == BluetoothProfile.STATE_CONNECTED }
        }

    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
    private fun connectToSocketLocked(
        adapter: BluetoothAdapter, device: BluetoothDevice, manual: Boolean = false
    ) {
        val attemptId = ++connectAttemptCounter
        LidAutoconnectDiagnostics.logEvent("socket_attempt", mapOf("attemptId" to attemptId, "manual" to manual))
        Log.d(TAG, "<LogCollector:Conn> [Conn-#$attemptId] Connecting to socket (manual=$manual)")
        val uuid: ParcelUuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

        // Retry loop with exponential backoff. Single attempts at 5 s × 4 attempts
        // with 1/2/4 s backoffs covers the cold-SDP case (first attempt times out,
        // second hits the warmed cache).
        val maxAttempts = 4
        val backoffs = longArrayOf(1_000L, 2_000L, 4_000L)
        var lastError: Throwable? = null
        var connected = false

        BluetoothConnectionManager.publishState(
            io.automated.ventures.everypods.bluetooth.connection.ConnectionState
                .Connecting(attemptId, 1)
        )

        for (attempt in 1..maxAttempts) {
            if (!adapter.isEnabled) {
                Log.w(TAG, "<LogCollector:Conn> [Conn-#$attemptId] Bluetooth off, aborting retries")
                lastError = IllegalStateException("Bluetooth off")
                break
            }
            // A retry may run after local audio was lost or the profile proxy died.
            if (!manual && !automaticControlSocketAllowed(device)) {
                Log.d(TAG, "<LogCollector:Conn> [Conn-#$attemptId] automatic socket retry blocked: local A2DP unconfirmed")
                LidAutoconnectDiagnostics.logEvent("socket_cancelled", mapOf("attemptId" to attemptId,
                    "reason" to "local_a2dp_unconfirmed"))
                BluetoothConnectionManager.publishState(
                    io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Idle
                )
                return
            }
            BluetoothConnectionManager.publishState(
                io.automated.ventures.everypods.bluetooth.connection.ConnectionState
                    .Connecting(attemptId, attempt)
            )
            val candidate = try {
                createBluetoothSocket(adapter, device, uuid)
            } catch (e: Exception) {
                // Reflection failure is non-retriable — every attempt will fail.
                Log.e(TAG, "<LogCollector:Conn> [Conn-#$attemptId] Failed to create BluetoothSocket: ${e.message}")
                showSocketConnectionFailureNotification(
                    "Failed to create Bluetooth socket: ${e.localizedMessage}"
                )
                BluetoothConnectionManager.publishState(
                    io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Failed(
                        io.automated.ventures.everypods.bluetooth.connection.FailureReason.IoError(
                            e.message ?: "ctor"
                        )
                    )
                )
                return
            }
            val ok = try {
                // close() from the watchdog is the only thing that unblocks a stuck connect().
                io.automated.ventures.everypods.bluetooth.connection.BlockingConnect.run(
                    timeoutMs = 5_000L,
                    connect = { candidate.connect() },
                    abort = { candidate.close() },
                )
                true
            } catch (e: java.util.concurrent.TimeoutException) {
                Log.w(TAG, "<LogCollector:Conn> [Conn-#$attemptId] attempt $attempt/$maxAttempts: timeout")
                try { candidate.close() } catch (_: Exception) {}
                lastError = e
                false
            } catch (e: Exception) {
                Log.w(TAG, "<LogCollector:Conn> [Conn-#$attemptId] attempt $attempt/$maxAttempts: ${e.message}")
                try { candidate.close() } catch (_: Exception) {}
                lastError = e
                false
            }
            if (ok && candidate.isConnected) {
                socket = candidate
                connected = true
                Log.d(TAG, "<LogCollector:Conn> [Conn-#$attemptId] socket connected on attempt $attempt")
                break
            }
            if (attempt < maxAttempts) {
                val backoff = backoffs.getOrElse(attempt - 1) { 4_000L }
                Log.d(TAG, "<LogCollector:Conn> [Conn-#$attemptId] backing off ${backoff}ms")
                try { Thread.sleep(backoff) } catch (_: InterruptedException) {}
            }
        }

        if (!connected) {
            LidAutoconnectDiagnostics.logEvent("socket_failed", mapOf("attemptId" to attemptId, "attempts" to maxAttempts,
                "error" to lastError?.javaClass?.simpleName))
            Log.d(TAG, "<LogCollector:Complete:Failed> [Conn-#$attemptId] all $maxAttempts attempts failed: ${lastError?.message}")
            BluetoothConnectionManager.publishState(
                io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Failed(
                    io.automated.ventures.everypods.bluetooth.connection.FailureReason.MaxRetriesExhausted
                )
            )
            if (manual) {
                sendToast(getString(R.string.toast_socket_connection_error, lastError?.localizedMessage ?: "Timeout"))
            } else {
                showSocketConnectionFailureNotification(
                    "Couldn't connect to socket: ${lastError?.localizedMessage ?: "Timeout"}"
                )
            }
            return
        }

        try {
            this@AirPodsService.device = device

            val myConnectionGeneration = BluetoothConnectionManager.setCurrentConnection(socket, device)
            // Queued before the read loop exists, so it runs ahead of any packet from this socket.
            aacpInbox.post { aacpManager.resetHeartRateConnection() }
            BluetoothConnectionManager.publishState(
                io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Handshaking(attemptId)
            )
            if (heartRateState.value.running && heartRateSocket !== socket)
                stopHeartRate(HeartRateFailure.CONNECTION_LOST, connectionUsable = false, trigger = "connection_socket_replaced")

            // Create AirPodsInstance from stored config if available
            if (airpodsInstance == null && config.airpodsModelNumber.isNotEmpty()) {
                val model =
                    AirPodsModels.getModelByModelNumber(config.airpodsModelNumber)
                if (model != null) {
                    airpodsInstance = AirPodsInstance(
                        name = config.airpodsName,
                        model = model,
                        actualModelNumber = config.airpodsModelNumber,
                        serialNumber = config.airpodsSerialNumber,
                        leftSerialNumber = config.airpodsLeftSerialNumber,
                        rightSerialNumber = config.airpodsRightSerialNumber,
                        version1 = config.airpodsVersion1,
                        version2 = config.airpodsVersion2,
                        version3 = config.airpodsVersion3,
                    )
                    setMetadatas(device)
                }
            }

            updateNotificationContent(
                true, config.deviceName, batteryNotification.getBattery()
            )
            LidAutoconnectDiagnostics.logEvent("socket_connected", mapOf("attemptId" to attemptId))
            Log.d(TAG, "<LogCollector:Complete:Success> [Conn-#$attemptId] Socket connected")
            sharedPreferences.edit { putBoolean("connection_successful", true) }
            // NOTE: AIRPODS_L2CAP_CONNECTED is intentionally NOT broadcast here.
            // The UI must not flip to "connected" until the peer has actually replied
            // to our AACP handshake — see the gated broadcast below in the IO coroutine.
            armStartupBatteryAlert()

            // Capture this attempt's socket so later attempts can't accidentally close it.
            val mySocket = socket

            // Arm the handshake-ack gate before any AACP traffic. AACPManager.receivePacket
            // signals it on the first valid peer frame — which only reaches us via the
            // read loop, so the read loop has to be running concurrently with the gate.
            aacpManager.handshakeAckSource?.reset()
            aacpManager.sendPacket(aacpManager.createHandshakePacket())
            aacpManager.sendSetFeatureFlagsPacket()
            aacpManager.sendNotificationRequest()
            Log.d(TAG, "Requesting proximity keys")
            aacpManager.sendRequestProximityKeys((AACPManager.Companion.ProximityKeyType.IRK.value + AACPManager.Companion.ProximityKeyType.ENC_KEY.value).toByte())

            CoroutineScope(Dispatchers.IO).launch {
                // Start the read loop FIRST so the handshake ack can land.
                val readJob = launch(Dispatchers.IO) {
                    lastBytesAtMs = System.currentTimeMillis()
                    while (mySocket.isConnected) {
                        try {
                            val buffer = ByteArray(1024)
                            val bytesRead = mySocket.inputStream.read(buffer)
                            if (bytesRead > 0) {
                                if (BluetoothConnectionManager.getCurrentSocket() !== mySocket) break
                                lastBytesAtMs = System.currentTimeMillis()
                                val data = buffer.copyOfRange(0, bytesRead)
                                // Keep health sensor payloads out of general packet logs/broadcasts.
                                val rawTraceAllowed = !heartRateState.value.running && data.size >= 6 &&
                                    data[0] == 4.toByte() && data[1] == 0.toByte() &&
                                    data[2] == 4.toByte() && data[3] == 0.toByte() && data[4] != 0x17.toByte()
                                if (rawTraceAllowed) sendBroadcast(Intent(AirPodsNotifications.AIRPODS_DATA).apply {
                                    putExtra("data", data)
                                    setPackage(packageName)
                                })
                                val formattedHex = AirPodsKeyRedaction.hex(data)
                                if (!BluetoothConnectionManager.isLive(myConnectionGeneration)) break
                                // Processed on the inbox thread; no lock is held while AACP callbacks run.
                                aacpInbox.submitPacket(myConnectionGeneration, data) { aacpManager.receivePacket(it) }
                                if (rawTraceAllowed && !isHeadTrackingData(data)) {
                                    Log.d("AirPodsData", "Data received: $formattedHex")
                                    logPacket(data, "AirPods")
                                }
                            } else if (bytesRead == -1) {
                                Log.d(TAG, "<LogCollector:Conn> [Conn-#$attemptId] socket closed (bytesRead = -1)")
                                break
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "<LogCollector:Conn> [Conn-#$attemptId] read loop error: ${e.message}")
                            break
                        }
                    }
                }

                // Race the first peer reply against a 4 s ceiling. The peer normally
                // replies in <500 ms once L2CAP is up; 4 s gives slack for cold cases.
                val acked = withTimeoutOrNull(4_000) {
                    aacpManager.handshakeAckSource?.awaitFirstResponse()
                    true
                } ?: false

                if (!acked) {
                    Log.w(TAG, "<LogCollector:Handshake:Timeout> [Conn-#$attemptId] No AACP reply within 4s; tearing down")
                    BluetoothConnectionManager.publishState(
                        io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Failed(
                            io.automated.ventures.everypods.bluetooth.connection.FailureReason.HandshakeTimeout
                        )
                    )
                    try { mySocket.close() } catch (_: Exception) {}
                    readJob.join() // socket closed → read loop unblocks and exits
                    val failedCurrent = BluetoothConnectionManager.clearCurrentConnectionIfGeneration(myConnectionGeneration)
                    if (failedCurrent) sendBroadcast(disconnectedIntent(myConnectionGeneration).apply { setPackage(packageName) })
                    applyPeerBattery("control link unanswered")
                    return@launch
                }

                LidAutoconnectDiagnostics.logEvent("socket_ack", mapOf("attemptId" to attemptId))
                Log.d(TAG, "<LogCollector:Handshake:Ack> [Conn-#$attemptId] First AACP frame received")
                BluetoothConnectionManager.publishState(
                    io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Connected(attemptId)
                )
                Handler(Looper.getMainLooper()).post {
                    if (BluetoothConnectionManager.isCurrentConnectionGeneration(myConnectionGeneration) &&
                        mySocket.isConnected && !heartRateActiveNow()) {
                        heartRateSession.connectionRestored()
                        publishHeartRateSharingState(heartRateSharingState.value)
                    }
                }
                sendBroadcast(Intent(AirPodsNotifications.AIRPODS_L2CAP_CONNECTED))

                // Existing protocol-quirk retransmission. Kept verbatim for behavioural parity.
                aacpManager.sendPacket(aacpManager.createHandshakePacket())
                delay(200)
                aacpManager.sendSetFeatureFlagsPacket()
                delay(200)
                aacpManager.sendNotificationRequest()
                delay(200)
                aacpManager.sendSomePacketIDontKnowWhatItIs()
                delay(200)
                aacpManager.sendRequestProximityKeys(
                    (AACPManager.Companion.ProximityKeyType.IRK.value
                        + AACPManager.Companion.ProximityKeyType.ENC_KEY.value).toByte()
                )
                // Here rather than in a screen's ViewModel: it has to happen with the UI closed too.
                io.automated.ventures.everypods.bluetooth.AutomaticConnection.enforceOff(sharedPreferences, aacpManager)
                // If we just took the AirPods over — either a CrossDevice receive
                // (REQUEST_HANDOVER from a peer like Xiaomi) OR a cold music takeover
                // here (user pressed play after pulling the pods from the case) —
                // proactively claim AACP ownership now, BEFORE the AirPods send us
                // back their (stale) audio-source field. Without this,
                // onAudioSourceReceived sees the previous owner's MAC, sends
                // OWNS_CONNECTION=0, and AirPods drop us → user must press play again.
                val nowMs = SystemClock.elapsedRealtime()
                val recentTakeover =
                    (nowMs - AirPodsService.lastCrossDeviceTakeoverMs < AirPodsService.CROSS_DEVICE_TAKEOVER_WINDOW_MS) ||
                    (nowMs - AirPodsService.lastMusicTakeoverMs < AirPodsService.MUSIC_TAKEOVER_WINDOW_MS)
                // A2 fix: if we just yielded AirPods to a peer (cooldown active), do not
                // re-assert AACP ownership — the socket reconnecting briefly after release
                // must not be misread as us still owning the AirPods.
                val yieldingToPeer = SystemClock.elapsedRealtime() < AirPodsService.peerDropCooldownUntilMs
                if (recentTakeover && !yieldingToPeer) {
                    Log.d(TAG, "Asserting AACP ownership after takeover (cold-connect / CrossDevice)")
                    aacpManager.sendControlCommand(
                        AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value, 1
                    )
                    aacpManager.sendMediaInformataion(localMac)
                    aacpManager.sendSmartRoutingShowUI(localMac)
                    aacpManager.sendHijackRequest(localMac)
                }
                gestureHandler.post { reconcileHeadGestures() }
                if (handleIncomingCallOnceConnected) handleIncomingCall()
                Handler(Looper.getMainLooper()).postDelayed({
                    aacpManager.sendPacket(aacpManager.createHandshakePacket())
                    aacpManager.sendSetFeatureFlagsPacket()
                    aacpManager.sendNotificationRequest()
                    aacpManager.sendRequestProximityKeys(AACPManager.Companion.ProximityKeyType.IRK.value)
                    reconcileHeadGestures()
                }, 5000)

                sendBroadcast(
                    Intent(AirPodsNotifications.AIRPODS_CONNECTED).putExtra("device", device).apply {
                        setPackage(packageName)
                    }
                )
                // Push our new ownership to the CrossDevice peer immediately. Without this,
                // the peer only learns we have the AirPods on the next 20-s keep-alive
                // reply, so a play press on the peer in that window fails with
                // "crossDeviceAvailable=false" and the user has to press play twice.
                // (`notifyDisconnected` was already wired in disconnectForCD; this is the
                // missing symmetric call on the acquiring side.)
                if (AirPodsService.isAutonomousPeerConnect()) {
                    // X1: AACP socket came up from an OS autonomous connect (notification /
                    // ringtone) while a peer holds the AirPods and we have no takeover intent.
                    // Don't announce ownership — the AACP assertion above was already skipped
                    // (recentTakeover=false), so onAudioSourceReceived will relinquish to the
                    // real owner. Announcing here would corrupt cross-device ownership state.
                    Log.d(TAG, "X1: autonomous AACP connect — suppressing ownership announcement to peer")
                } else {
                    CrossDevice.isAvailable = false  // we have them now, peer doesn't
                    CrossDevice.notifyConnected()
                    Log.d(TAG, "Notified CrossDevice peer: AIRPODS_CONNECTED")
                    AudioLeasePrefs.claimLease(sharedPreferences, "aacp_connected")
                    CrossDevice.confirmPassiveAcquisitionIfHeld()
                }
                setupStemActions()

                // No app-level read watchdog: AirPods don't send AACP frames spontaneously
                // when nothing has changed (no settings/ear/battery events), so any silence
                // threshold short enough to be useful would also kill healthy idle links.
                // Real link loss surfaces as ACL_DISCONNECTED from the OS within seconds,
                // which triggers the AIRPODS_DISCONNECTED path and closes the socket here.

                // Wait for the read loop to exit (socket closed by peer or by us elsewhere).
                readJob.join()

                LidAutoconnectDiagnostics.logEvent("socket_closed", mapOf("attemptId" to attemptId))
                Log.d(TAG, "<LogCollector:Conn> [Conn-#$attemptId] read loop exited, cleaning up")
                try { mySocket.close() } catch (_: Exception) {}
                // Cleanup belongs only to this connection. An old read loop
                // must not reset the manager used by a newer socket.
                val endedCurrent = BluetoothConnectionManager.clearCurrentConnectionIfGeneration(myConnectionGeneration)
                if (endedCurrent) {
                    lastBothCharging = null
                    BluetoothConnectionManager.publishState(
                        io.automated.ventures.everypods.bluetooth.connection.ConnectionState.Idle
                    )
                    aacpInbox.post { aacpManager.disconnected() }
                    updateNotificationContent(false)
                    sendBroadcast(disconnectedIntent(myConnectionGeneration).apply { setPackage(packageName) })
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
            Log.d(TAG, "Failed to connect to socket: ${e.message}")
            showSocketConnectionFailureNotification("Failed to establish connection: ${e.localizedMessage}")
//                isConnectedLocally = false
            this@AirPodsService.device = device
            updateNotificationContent(false)
        }
//        } else {
//            Log.d(TAG, "Already connected locally, skipping socket connection (isConnectedLocally = $isConnectedLocally, socket.isConnected = ${this::socket.isInitialized && socket.isConnected})")
//        }
    }

    fun markPeerTakeoverAttempt() {
        // Mark that a peer (cross-device) requested disconnect so ACL_DISCONNECTED
        // and inbound AIRPODS_CONNECTED handlers know to apply the peer-drop cooldown.
        AirPodsService.peerRequestedDisconnectMs = System.currentTimeMillis()
        AirPodsService.expectingPeerTakeover = true
        takeoverFlagHandler.removeCallbacks(clearExpectingPeerTakeoverRunnable)
        takeoverFlagHandler.postDelayed(
            clearExpectingPeerTakeoverRunnable,
            EXPECTING_PEER_TAKEOVER_CEILING_MS
        )
    }

    /**
     * Called from the inbound AIRPODS_CONNECTED packet handlers (CrossDevice and the LE
     * peer session) when the peer announces it has the AirPods. If we are
     * currently expecting a takeover, arm the peer-drop cooldown proactively
     * (don't wait for ACL_DISCONNECTED) and clear the flag.
     */
    fun confirmPeerOwnership() {
        LidAutoconnectDiagnostics.logEvent("peer_ownership_confirmed", mapOf(
            "localHeld" to holdsAirPods(), "holders" to LidAutoconnectDiagnostics.truncatedHolders(),
            "expectedTakeover" to expectingPeerTakeover,
        ))
        // Option 1: peer announced ownership while we no longer hold → release lease.
        if (!holdsAirPods()) {
            AudioLeasePrefs.releaseLease(sharedPreferences, "peer_ownership_confirmed")
            cancelPendingLidAutoconnect("peer_ownership_confirmed")
        }
        if (!expectingPeerTakeover) return
        peerDropCooldownUntilMs = SystemClock.elapsedRealtime() + PEER_DROP_COOLDOWN_MS
        expectingPeerTakeover = false
        takeoverFlagHandler.removeCallbacks(clearExpectingPeerTakeoverRunnable)
        Log.d(TAG, "Peer confirmed ownership via AIRPODS_CONNECTED — cooldown armed proactively")
    }

    /** Holder-side grant decision for a legacy peer request (docs/dev/peer-mesh-spec.md §4.3). */
    fun peerHandoverDecision(intent: HandoverIntent, peer: String): GrantDecision {
        val now = System.currentTimeMillis()
        val takeoverMs = lastTakeoverIntentMs
        val holder = HolderState(
            holds = holdsAirPods(),
            // callKeepsAirPods() also sees VoIP-notification calls that peerAudioUse() misses.
            audioUse = if (callKeepsAirPods()) PeerAudioUse.CALL else peerAudioUse(),
            msSinceOwnTakeover = if (takeoverMs > 0L) now - takeoverMs else null,
            heartRateProtected = heartRateKeepsAirPodsFrom(peer),
        )
        val decision = HandoverGrantPolicy.decide(intent, holder)
        Log.d(TAG, "peerHandoverDecision: intent=$intent holder=$holder -> $decision")
        return decision
    }

    fun disconnectForCD() {
        val wasAudioHolder = isA2dpConnected()
        // Call-hold veto: a connected call or a ringing phone call keeps the AirPods here. A VoIP
        // call that only rings does not: it rings on every device, and the one that asks is the
        // one where it was answered.
        if (callKeepsAirPods()) {
            Log.d(TAG, "Call-hold veto: ignoring REQUEST_DISCONNECT — active call detected")
            CrossDevice.notifyConnected()   // re-assert ownership so requester doesn't hang
            return
        }

        val yieldToken = takeoverAttemptFence.next()
        val audioReleaseToken = offlineAudioDriver.beginRelease()
        MediaController.yieldPlaybackToPeer(
            stillCurrent = { takeoverAttemptFence.isCurrent(yieldToken) && offlineAudioDriver.isReleaseCurrent(audioReleaseToken) },
            onYield = {
                lastMusicTakeoverMs = 0L
                lastTakeoverIntentMs = 0L
                lastCrossDeviceTakeoverMs = 0L
            },
        )
        LidAutoconnectDiagnostics.logEvent("takeover_yield", mapOf("generation" to yieldToken))
        gestureHandler.post { callLinkRepair.onAirPodsLost() }

        // A newer peer intent invalidates our delayed retries/replay immediately.
        // A subsequent genuine local Play creates a new generation and may reclaim.
        //
        // Close the AACP L2CAP socket ONLY if it's been opened on this device.
        // Limited-mode peers (no AACP) still need the rest of this function to run
        // (sendPause, cooldown, notifyDisconnected, A2DP policy hint) — previously
        // a `socket.isInitialized` early-return made the whole function a no-op on
        // limited devices, so REQUEST_DISCONNECT arrived but nothing happened.
        if (this::socket.isInitialized) {
            socket.close()
        }
        Log.d(TAG, "Disconnected from AirPods (CrossDevice handover)")
        // Battery may be empty on limited devices that never got a battery packet —
        // skip the island in that case rather than NPE on `!!`.
        val batteryList = batteryNotification.getBattery()
        val leftLevel = batteryList.find { it.component == BatteryComponent.LEFT }?.level
        val rightLevel = batteryList.find { it.component == BatteryComponent.RIGHT }?.level
        if (wasAudioHolder && leftLevel != null && rightLevel != null) {
            showMovedAwayOnceGone(yieldToken)
        }
        // Pause local playback immediately — don't wait for the A2DP proxy callback.
        // On limited-mode peers we'd never get the privileged disconnect path anyway,
        // and the audio system fires AUDIO_BECOMING_NOISY only when the AirPods
        // actually leave us (seconds later, after the destination's connect() wins).
        // Pausing here is the only way to stop the podcast from playing into the
        // void during that window.
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        bluetoothAdapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
            @SuppressLint("MissingPermission")
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.A2DP) {
                    if (!takeoverAttemptFence.isCurrent(yieldToken) || !offlineAudioDriver.isReleaseCurrent(audioReleaseToken)) {
                        bluetoothAdapter.closeProfileProxy(profile, proxy)
                        return
                    }
                    // Explicitly drop the A2DP profile connection so AirPods fully
                    // release from this device before the peer (e.g. Windows) connects.
                    // Without this, closing only the AACP socket leaves A2DP up and
                    // the peer cannot claim audio.
                    // BluetoothA2dp.disconnect() is @SystemApi (hidden); call via reflection.
                    val a2dp = proxy as android.bluetooth.BluetoothA2dp
                    if (checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED")
                            == PackageManager.PERMISSION_GRANTED) {
                        try {
                            // Only release the selected AirPods, never unrelated sinks.
                            a2dp.connectedDevices.filter { it.address.equals(macAddress, ignoreCase = true) }.forEach { dev ->
                                offlineAudioDriver.dispatchIfReleaseCurrent(audioReleaseToken) {
                                    if (takeoverAttemptFence.isCurrent(yieldToken)) {
                                        io.automated.ventures.everypods.bluetooth.audio.AndroidHiddenProfileCommands.disconnect(a2dp, dev)
                                        Log.d(TAG, "disconnectForCD: A2DP disconnected ${dev.address}")
                                    }
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "disconnectForCD: A2DP disconnect via reflection failed: ${e.message}")
                        }
                    } else {
                        Log.w(TAG, "disconnectForCD: no BLUETOOTH_PRIVILEGED, skipping A2DP disconnect")
                    }
                }
                bluetoothAdapter.closeProfileProxy(profile, proxy)
            }

            override fun onServiceDisconnected(profile: Int) {}
        }, BluetoothProfile.A2DP)
        if (takeoverAttemptFence.isCurrent(yieldToken) && offlineAudioDriver.isReleaseCurrent(audioReleaseToken)) {
            CrossDevice.notifyDisconnected()
            AudioLeasePrefs.releaseLease(sharedPreferences, "disconnect_for_cd")
        }
    }

    /**
     * Without BLUETOOTH_PRIVILEGED the audio stays here until the other device connects, which can fail (2 January
     * 2027). So "moved" shows only once the AirPods have left.
     */
    private fun showMovedAwayOnceGone(yieldToken: Long) {
        CoroutineScope(Dispatchers.IO).launch {
            val deadline = SystemClock.elapsedRealtime() + MOVED_AWAY_WAIT_MS
            while (isA2dpConnected()) {
                if (!takeoverAttemptFence.isCurrent(yieldToken) || SystemClock.elapsedRealtime() >= deadline) {
                    Log.d(TAG, "disconnectForCD: the AirPods are still here; no moved pop-up")
                    return@launch
                }
                delay(250L)
            }
            if (takeoverAttemptFence.isCurrent(yieldToken)) showPopupFor(PopupEvent.MOVED_AWAY, IslandType.MOVED_TO_REMOTE)
        }
    }

    fun disconnectAirPods() {
        if (!this::socket.isInitialized) return
        val releaseToken = offlineAudioDriver.beginRelease()
        takeoverAttemptFence.next()
        val closingSocket = socket
        val closingGeneration = BluetoothConnectionManager.connectionGeneration()
        closingSocket.close()
//        isConnectedLocally = false
        val closedCurrent = BluetoothConnectionManager.clearCurrentConnectionIf(closingSocket, closingGeneration)
        if (closedCurrent) {
            aacpInbox.post { aacpManager.disconnected() }
            updateNotificationContent(false)
            sendBroadcast(disconnectedIntent(closingGeneration).apply { setPackage(packageName) })
        }

        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        if (checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") == PackageManager.PERMISSION_GRANTED){
            bluetoothAdapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile == BluetoothProfile.A2DP && offlineAudioDriver.isReleaseCurrent(releaseToken)) {
                        val connectedDevices = proxy.connectedDevices
                        if (connectedDevices.isNotEmpty()) {
                            MediaController.sendPause(routeToRelay = false)
                        }
                    }
                    bluetoothAdapter.closeProfileProxy(profile, proxy)
                }

                override fun onServiceDisconnected(profile: Int) {}
            }, BluetoothProfile.A2DP)
            try {
                offlineAudioDriver.dispatchIfReleaseCurrent(releaseToken) { device?.disconnect() }
            } catch (e: Exception) {
                Log.w(TAG, "device.disconnect() failed, $e")
            }
        }
        if (checkSelfPermission("android.permission.MODIFY_PHONE_STATE") == PackageManager.PERMISSION_GRANTED){
            bluetoothAdapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile == BluetoothProfile.HEADSET && offlineAudioDriver.isReleaseCurrent(releaseToken)) {
                        val connectedDevices = proxy.connectedDevices
                        if (connectedDevices.isNotEmpty()) {
                            MediaController.sendPause(routeToRelay = false)
                        }
                    }
                    bluetoothAdapter.closeProfileProxy(profile, proxy)
                }

                override fun onServiceDisconnected(profile: Int) {}
            }, BluetoothProfile.HEADSET)
        }
        Log.d(TAG, "Disconnected AirPods upon user request")
    }

    val earDetectionNotification = AirPodsNotifications.EarDetection()
    val ancNotification = AirPodsNotifications.ANC()
    val batteryNotification = AirPodsNotifications.BatteryNotification()
    val conversationAwarenessNotification =
        AirPodsNotifications.ConversationalAwarenessNotification()

    @Suppress("unused")
    fun setEarDetection(enabled: Boolean) {
        if (config.earDetectionEnabled != enabled) {
            config.earDetectionEnabled = enabled
            sharedPreferences.edit { putBoolean("automatic_ear_detection", enabled) }
        }
    }

    fun getBattery(): List<Battery> {
        if (!isConnected() && CrossDevice.isAvailable && CrossDevice.batteryBytes.isNotEmpty()) {
            batteryNotification.setBattery(CrossDevice.batteryBytes)
        }
        return batteryNotification.getBattery()
    }

    fun getANC(): Int {
        if (!isConnected() && CrossDevice.isAvailable && CrossDevice.ancBytes.isNotEmpty()) {
            ancNotification.setStatus(CrossDevice.ancBytes)
        }
        return ancNotification.status
    }

    fun disconnectAudio(context: Context, device: BluetoothDevice?) {
        // Stamp the flux timestamp BEFORE we actually drop the profile. This is the
        // strongest local signal that audio is leaving us (peer is taking over or we
        // initiated the drop) — it must precede any subsequent callbacks that consult
        // the flux gate (MediaController.onPlaybackConfigChanged, battery handler).
        val releaseToken = offlineAudioDriver.beginRelease()
        takeoverAttemptFence.next()
        lastA2dpStateChangeMs = System.currentTimeMillis()
        val bluetoothAdapter = context.getSystemService(BluetoothManager::class.java).adapter
        if (checkSelfPermission("android.permission.BLUETOOTH_PRIVILEGED") == PackageManager.PERMISSION_GRANTED) {
            bluetoothAdapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile == BluetoothProfile.A2DP) {
                        try {
                            offlineAudioDriver.dispatchIfReleaseCurrent(releaseToken) {
                                if (proxy.getConnectionState(device) != BluetoothProfile.STATE_DISCONNECTED) {
                                    Log.d(TAG, "calling A2DP.setConnectionPolicy for ${device?.address} to 0")
                                    io.automated.ventures.everypods.bluetooth.audio.AndroidHiddenProfileCommands.setPolicy(proxy, device, 0)
                                }
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        } finally {
                            bluetoothAdapter.closeProfileProxy(BluetoothProfile.A2DP, proxy)
                        }
                    }
                }

                override fun onServiceDisconnected(profile: Int) {}
            }, BluetoothProfile.A2DP)
        } else {
            Log.d(TAG, "not disconnecting A2DP, no BLUETOOTH_PRIVILEGED permission")
        }
        if (checkSelfPermission("android.permission.MODIFY_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            bluetoothAdapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile == BluetoothProfile.HEADSET) {
                        try {
                            offlineAudioDriver.dispatchIfReleaseCurrent(releaseToken) {
                                Log.d(TAG, "calling HEADSET.setConnectionPolicy for ${device?.address} to 0")
                                io.automated.ventures.everypods.bluetooth.audio.AndroidHiddenProfileCommands.setPolicy(proxy, device, 0)
                            }
                        } catch (e: Exception) {
                            e.printStackTrace()
                        } finally {
                            bluetoothAdapter.closeProfileProxy(BluetoothProfile.HEADSET, proxy)
                        }
                    }
                }

                override fun onServiceDisconnected(profile: Int) {}
            }, BluetoothProfile.HEADSET)
        } else {
            Log.d(TAG, "not disconnecting HEADSET, no MODIFIY_PHONE_STATE permission")
        }
    }

    /** Gets a phone call onto AirPods that joined it mid-ring. Main thread only. See [CallLinkRepair]. */
    private val callLinkRepair = CallLinkRepair(object : CallLinkRepair.Port {
        private val audio by lazy { getSystemService(AUDIO_SERVICE) as AudioManager }

        override fun nowMs() = SystemClock.elapsedRealtime()

        override fun phoneCallAudioRunning() = audio.mode == AudioManager.MODE_IN_CALL

        override fun callSound(): CallSound {
            val output = runCatching { audio.communicationDevice }.getOrNull()
            return when {
                output == null || output.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> CallSound.EARPIECE
                output.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO && output.address.equals(macAddress, true) -> CallSound.AIRPODS
                else -> CallSound.OTHER
            }
        }

        override fun mayBeWorn() = resolvedEarState().worn != false

        override fun dropMusicLink() = commandMusicLink("drop") { proxy, target ->
            io.automated.ventures.everypods.bluetooth.audio.AndroidHiddenProfileCommands.disconnect(proxy, target)
        }

        override fun restoreMusicLink() {
            commandMusicLink("restore") { proxy, target ->
                io.automated.ventures.everypods.bluetooth.audio.AndroidHiddenProfileCommands.connect(proxy, target)
            }
        }
    })

    /** Both commands need only BLUETOOTH_CONNECT (A2dpServiceBinder, Android 17). */
    private fun commandMusicLink(what: String, command: (BluetoothProfile, BluetoothDevice) -> Any?): Boolean {
        val result = runCatching {
            val proxy = bluetoothA2dpProxy ?: error("no A2DP proxy")
            command(proxy, getSystemService(BluetoothManager::class.java).adapter.getRemoteDevice(macAddress))
        }
        Log.i(TAG, "call link repair: $what music link: " +
            result.fold({ "accepted=$it" }, { "failed ${it.cause ?: it}" }))
        return result.getOrNull() == true
    }

    private val callLinkTick = object : Runnable {
        override fun run() {
            callLinkRepair.tick()
            if (callLinkRepair.watching) gestureHandler.postDelayed(this, CALL_LINK_POLL_MS)
        }
    }

    /** Older Android versions pick a call's output differently and aren't known to miss the AirPods. */
    private fun watchCallLink() {
        gestureHandler.removeCallbacks(callLinkTick)
        if (Build.VERSION.SDK_INT >= 37 && callLinkRepair.watching) gestureHandler.post(callLinkTick)
    }

    private fun onHeadsetProfileConnected() {
        callLinkRepair.onHeadsetConnected()
        watchCallLink()
    }

    private fun isOwnMusicLinkChange(state: Int): Boolean {
        if (!callLinkRepair.ownsMusicLinkChanges) return false
        Log.d(TAG, "call link repair: music link state=$state is our own change")
        if (state == BluetoothProfile.STATE_CONNECTED) callLinkRepair.onMusicLinkConnected()
        return true
    }

    private fun connectAudio(
        context: Context,
        device: BluetoothDevice?,
        lidDiagSource: String? = null,
        passiveRequest: io.automated.ventures.everypods.utils.peer.PassiveAcquisitionCoordinator.Event.ReadyToConnect? = null,
        takeoverToken: Long? = null,
        passiveCommandNumber: Int = 1,
        coordinatorDispatch: ((() -> Boolean, () -> Unit) -> Unit),
        secondaryProfileDispatch: ((() -> Unit) -> Unit),
        coordinatorResult: ((io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult) -> Unit)? = null,
    ) {
        val recoveryDeadline = passiveRecoveryDeadlineMs
        fun passiveAttemptIsCurrent(commit: Boolean, requireCommitted: Boolean = false): Boolean {
            if (takeoverToken != null && !takeoverAttemptFence.isCurrent(takeoverToken)) return false
            if (lidDiagSource?.startsWith("lid") != true) return true
            val now = SystemClock.elapsedRealtime()
            val live = LidAutoconnectPolicy.mayIssueDeferredConnect(
                now, recoveryDeadline, passiveRecoveryDeadlineMs, lidOpenState,
                AudioLeasePrefs.isFeatureEnabled(sharedPreferences), CrossDevice.isAvailable,
                peerDropCooldownUntilMs, lidAutoconnectContentionUntilMs,
            )
            if (!live) return false
            if (passiveRequest == null) return true
            return if (requireCommitted) CrossDevice.passiveCommandIsCurrent(passiveRequest)
            else if (commit) audioPeerGrantBridge.commit(recoveryDeadline, passiveCommandNumber)
            else audioPeerGrantBridge.isValid(recoveryDeadline, passiveCommandNumber)
        }
        val bluetoothAdapter = context.getSystemService(BluetoothManager::class.java).adapter

        fun connectSecondaryProfile() {
            bluetoothAdapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    if (profile == BluetoothProfile.HEADSET) {
                        try {
                            var dispatched = false
                            // HeadsetService.connect enforces MODIFY_PHONE_STATE (verified on
                            // Pixel 10: SecurityException without it). Without the permission
                            // the AirPods connect HFP themselves, typically 7-12 s after A2DP.
                            val mayConnectHfp = checkSelfPermission("android.permission.MODIFY_PHONE_STATE") == PackageManager.PERMISSION_GRANTED
                            secondaryProfileDispatch {
                                if (mayConnectHfp && passiveAttemptIsCurrent(commit = false, requireCommitted = true)) {
                                    io.automated.ventures.everypods.bluetooth.audio.AndroidHiddenProfileCommands.setPolicy(proxy, device, 100)
                                    io.automated.ventures.everypods.bluetooth.audio.AndroidHiddenProfileCommands.connect(proxy, device)
                                    dispatched = true
                                }
                            }
                            if (!mayConnectHfp) secondaryProfileDispatch {
                                if (passiveAttemptIsCurrent(commit = false, requireCommitted = true)) {
                                    // Hidden BluetoothDevice.connect() connects every enabled
                                    // profile, HFP included. Android allows it once the app has a
                                    // companion association with the AirPods (CompanionPairing).
                                    val status = runCatching {
                                        BluetoothDevice::class.java.getMethod("connect").invoke(device)
                                    }
                                    Log.i(TAG, "HFP fallback BluetoothDevice.connect(): " +
                                        status.fold({ "status=$it" }, { "failed ${(it.cause ?: it)}" }))
                                    dispatched = status.isSuccess
                                }
                            }
                            if (!dispatched) LidAutoconnectDiagnostics.logEvent("skip", mapOf(
                                "reason" to if (mayConnectHfp) "headset_callback_cancelled" else "headset_no_modify_phone_state",
                                "source" to lidDiagSource))
                        } catch (e: Exception) {
                            Log.w(TAG, "Secondary headset profile connection failed", e)
                        } finally {
                            bluetoothAdapter.closeProfileProxy(BluetoothProfile.HEADSET, proxy)
                        }
                    }
                }

                override fun onServiceDisconnected(profile: Int) {}
            }, BluetoothProfile.HEADSET)
        }

        if (bluetoothAdapter != null && device != null) {
            val profileAdapter = io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter(
                io.automated.ventures.everypods.bluetooth.audio.AndroidAudioProfileBackend(context, bluetoothAdapter)
            )
            profileAdapter.connect(device.address, dispatch = { command ->
                coordinatorDispatch({
                    if (lidDiagSource != null) {
                        val policy = AudioLeasePrefs.policySnapshot(sharedPreferences,
                            overrideReason = if (lidOpenState) null else "case_episode_inactive")
                        LidAutoconnectDiagnostics.logEvent("audio_policy_dispatch", mapOf(
                            "revision" to policy.revision, "origin" to policy.origin,
                            "requested" to policy.requestedEnabled, "effective" to policy.effectiveEnabled,
                            "override" to policy.overrideReason))
                    }
                    passiveAttemptIsCurrent(commit = true)
                }, command)
            }) { result ->
                val accepted = result == io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.ACCEPTED
                val rejected = result == io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.REJECTED
                if ((rejected || result == io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.NOT_DISPATCHED) && passiveRequest != null) {
                    CrossDevice.rejectPassiveCommand(passiveRequest)
                }
                if (lidDiagSource != null) {
                    LidAutoconnectDiagnostics.logEvent("connect_audio_result", mapOf(
                        "path" to "connect", "ok" to accepted, "err" to result.name.lowercase(), "source" to lidDiagSource,
                    ))
                }
                Log.d(TAG, "A2DP connect dispatch result=$result")
                if (passiveRequest != null) CrossDevice.cancelPassiveAcquisition()
                coordinatorResult?.invoke(result)
                if (result in setOf(
                        io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.ACCEPTED,
                        io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.UNKNOWN,
                        io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.ALREADY_CONNECTED,
                        io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.ALREADY_CONNECTING,
                    )) connectSecondaryProfile()
            }
        } else {
            coordinatorResult?.invoke(io.automated.ventures.everypods.bluetooth.audio.AudioProfileAdapter.DispatchResult.NOT_DISPATCHED)
        }


    }

    fun setName(name: String) {
        aacpManager.sendRename(name)

        if (config.deviceName != name) {
            config.deviceName = name
            device?.alias = name
            sharedPreferences.edit { putString("name", name) }
        }

        updateNotificationContent(true, name, batteryNotification.getBattery())
        Log.d(TAG, "setName: $name")
    }

    @SuppressLint("MissingPermission")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // W5 diagnostic: OEM standby / memory pressure often precedes a process freeze
        // that silently stops the RFCOMM keep-alive. Correlate these with link drops.
        Log.d(TAG, "W5 onTrimMemory level=$level")
    }

    override fun onDestroy() {
        if (stoppedWithoutBluetoothPermission) {
            // onCreate returned before setting anything up; only field initializers need closing.
            audioStateExecutor.shutdown()
            hrSharingScope.cancel()
            aacpInbox.shutdown()
            super.onDestroy()
            return
        }
        if (runningService === this) runningService = null
        io.automated.ventures.everypods.utils.AncProfilesManager.detach(ancProfilesHost)
        io.automated.ventures.everypods.presentation.overlays.HoldOverlayController.stop()
        PlaybackHold.shutdown()
        callLinkRepair.onCallEnded()
        gestureHandler.removeCallbacks(callLinkTick)
        io.automated.ventures.everypods.automation.GymAutomationDiagnostics.record(this,
            "service destroyed ${io.automated.ventures.everypods.automation.GymAutomationDiagnostics.environment(this)}")
        caseEpisodeWakeGuard.close()
        takeoverAttemptFence.next()
        notificationUpdatesStopped = true
        if (statusPublisherDelegate.isInitialized()) statusPublisher.stop()
        notificationUpdateHandler.removeCallbacksAndMessages(null)
        LidAutoconnectDiagnostics.logEvent("service_stop")
        gestureControllerRunning = false
        stopMutedReminder()
        if (gestureAudioDelegate.isInitialized()) gestureAudio.release()
        gestureHandler.removeCallbacksAndMessages(null)
        audioModeListener?.let { listener ->
            val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
            // Queued behind the registration; a binder call, so off the main thread like it.
            runCatching { audioStateExecutor.execute { runCatching { audioManager.removeOnModeChangedListener(listener) } } }
            audioModeListener = null
        }
        audioStateExecutor.shutdown()
        if (isHeadTrackingActive && isConnected()) sendHeadTrackingRequest(false)
        isHeadTrackingActive = false
        gestureEpoch++
        gestureStream.reset()
        gestureWear.reconcile(BluetoothConnectionManager.connectionGeneration(), false)
        gestureDetector?.reset()
        gymAutomationAttached = false
        io.automated.ventures.everypods.automation.GymAutomationCoordinator.detach(gymAutomationHost)
        androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.removeObserver(hrProcessObserver)
        io.automated.ventures.everypods.relay.BtHandoverSync.close()
        stopHeartRate()
        hrSharingScope.cancel()

        Log.i(StartupGate.TAG, "service onDestroy")
        clearPacketLogs()
        Log.w(TAG, "W5 Service onDestroy — process going away; RFCOMM links will drop until restart")

        CallNotifListener.onMuteStateChanged = null
        CallNotifListener.onCallStateChanged = null
        AnnouncementCoordinator.removeSpeechStartListener(announcementSpeechStartListener)
        reconcileHeadGestures()
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(this)
        cancelGymTimerLockScreenNotification()
        synchronized(gymModeStemPressLock) {
            pendingGymModeSinglePress?.let { gymModeStemPressHandler.removeCallbacks(it.runnable) }
            pendingGymModeSinglePress = null
            gymModeLastMultiPressAt.clear()
        }
        gymTimerAnnouncementListener?.let(GymTimer::removeAnnouncementListener)
        gymTimerAnnouncementListener = null

        try {
            unregisterReceiver(bluetoothReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            unregisterReceiver(externalBroadcastReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            unregisterReceiver(connectionReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            unregisterReceiver(earReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            bleManager.stopScanning()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        startupBatteryAlertJob?.cancel()
        startupBatteryAlertJob = null
        startupBatteryAlertArmed = false
        notifListenerWatchdogJob?.cancel()
        notifListenerWatchdogJob = null
        bleScanWatchdogJob?.cancel()
        bleScanWatchdogJob = null
        staleNotificationCleanupJob?.cancel()
        staleNotificationCleanupJob = null
        if (checkSelfPermission("android.permission.READ_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            telephonyManager.unregisterTelephonyCallback(phoneStateListener)
        }
        try {
            bluetoothA2dpProxy?.let { proxy ->
                getSystemService(BluetoothManager::class.java).adapter
                    ?.closeProfileProxy(BluetoothProfile.A2DP, proxy)
            }
            bluetoothA2dpProxy = null
        } catch (e: Exception) {
            e.printStackTrace()
        }
        CrossDevice.close()
        aacpInbox.shutdown()
        super.onDestroy()
    }

    @Volatile var isHeadTrackingActive = false
        private set
    private val gestureHandler = Handler(Looper.getMainLooper())
    // Audio mode, Telecom and playback for the gesture controller and peer snapshots, read off the main thread and
    // off the peer links' threads: those reads block while AudioService does (see CallAudioState).
    private val audioStateExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "EveryPodsAudioState").apply { isDaemon = true }
    }
    private val callAudioState = CallAudioState(audioStateExecutor, object : CallAudioState.Platform {
        override fun audioMode() = (getSystemService(AUDIO_SERVICE) as AudioManager).mode
        override fun phoneStatePermitted() =
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        // CallAudioState asks phoneStatePermitted() first; lint wants the check in this method.
        override fun telecomInCall() =
            checkSelfPermission(Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED &&
                (getSystemService(TELECOM_SERVICE) as TelecomManager).isInCall
        override fun musicActive() = (getSystemService(AUDIO_SERVICE) as AudioManager).isMusicActive
    }) { gestureHandler.post { reconcileHeadGestures() } }
    private var audioModeListener: AudioManager.OnModeChangedListener? = null
    private val gestureAudioDelegate = lazy { GestureFeedback(this) }
    private val gestureAudio by gestureAudioDelegate

    /** Creates the SoundPool (and starts decoding the samples) when a call starts, so the first mute press has its tone ready. */
    private fun warmGestureAudio() { gestureAudio }
    private var diagnosticTrackingRequested = false
    private var gestureTesting = false
    private var gestureTestGym = false
    private val gestureWear = HeadGestureWearState()
    private val gestureStream = HeadGestureStream()
    // Remembers which motion service last delivered data; the key predates automatic selection.
    private var motionServiceChoice: HeadMotionServiceChoice? = null
    private val MOTION_SERVICE_PREF = "use_alternate_head_tracking_packets"
    private var gestureDetectionRequested = false
    private var lastGestureDecision: String? = null
    private var lastMotionDiagnosticAt = 0L
    @Volatile private var gestureEpoch = 0L
    private var gestureSnapshot: GestureSnapshot? = null
    private var gestureSettings: HeadGestureSettings? = null
    private data class GestureSnapshot(
        val settings: HeadGestureSettings, val context: HeadGestureContext,
        val gym: Boolean, val eligible: Boolean, val generation: Long, val announcementAudible: Boolean, val wearRevision: Long,
    )
    private val _headGestureStatus = kotlinx.coroutines.flow.MutableStateFlow(GestureDetector.Status())
    val headGestureStatus = _headGestureStatus.asStateFlow()
    data class HeadGestureLogEntry(val wallTimeMs: Long, val outcome: GestureDetector.Outcome)
    private val _headGestureLog = kotlinx.coroutines.flow.MutableStateFlow(emptyList<HeadGestureLogEntry>())
    /** Newest first: every completed gesture sequence, accepted or rejected. */
    val headGestureLog = _headGestureLog.asStateFlow()
    private val _headGestureTesting = kotlinx.coroutines.flow.MutableStateFlow(false)
    val headGestureTesting = _headGestureTesting.asStateFlow()
    private val GESTURE_TICK_FAST_MS = 250L
    private val GESTURE_TICK_IDLE_MS = 5_000L
    private var gestureControllerRunning = false
    private val gestureTick = object : Runnable {
        override fun run() {
            if (!gestureControllerRunning) return
            reconcileHeadGestures()
            // Fast only while gestures can happen here. Otherwise the events that matter (connection, audio mode,
            // calls, wear) reconcile on their own, and polling at 4 Hz cost several binder calls on the main thread
            // all day (the Xiaomi Pad, 29 Nov: ~5,000 audio-mode reads in two hours without the AirPods).
            val fast = isConnected() || diagnosticTrackingRequested || gestureTesting
            gestureHandler.postDelayed(this, if (fast) GESTURE_TICK_FAST_MS else GESTURE_TICK_IDLE_MS)
        }
    }

    fun setHeadGestureTest(enabled: Boolean, gym: Boolean = false) {
        if (Looper.myLooper() != Looper.getMainLooper()) { gestureHandler.post { setHeadGestureTest(enabled, gym) }; return }
        if (!gestureControllerRunning) return
        gestureTesting = enabled
        gestureTestGym = gym
        gestureDetector?.awaitNeutral()
        reconcileHeadGestures()
    }

    // Explicit diagnostics are a separate owner from actions and the safe test.
    fun startHeadTracking() {
        if (Looper.myLooper() != Looper.getMainLooper()) { gestureHandler.post { startHeadTracking() }; return }
        if (!gestureControllerRunning) return
        diagnosticTrackingRequested = true; reconcileHeadGestures()
    }
    fun stopHeadTracking() {
        if (Looper.myLooper() != Looper.getMainLooper()) { gestureHandler.post { stopHeadTracking() }; return }
        if (!gestureControllerRunning) return
        diagnosticTrackingRequested = false; reconcileHeadGestures()
    }

    private fun headGestureContext(): HeadGestureContext {
        // Cached: this runs on the main thread up to four times a second, and the platform reads block while
        // AudioService does (a call start on the Pixel 10, 1 Dec, froze it into an ANR). The mode comes from the
        // mode listener; Telecom is re-read in the background and a change reconciles again.
        val audioMode = callAudioState.audioMode
        callAudioState.refreshTelecom()
        val telecomActive = callAudioState.telecomInCall
        return HeadGesturePolicy.context(
            ringing = isCallRinging || CallNotifListener.isVoipNotifRinging || audioMode == AudioManager.MODE_RINGTONE,
            activeCall = isInCall || isVoIPCallActive || CallNotifListener.isVoipNotifActive || audioMode == AudioManager.MODE_IN_COMMUNICATION || telecomActive,
            testing = gestureTesting, gym = GymModePrefs.isEnabled(this),
        )
    }

    private fun reconcileHeadGestures(wearHint: Boolean = false) {
        if (!gestureControllerRunning || !::aacpManager.isInitialized || !::sharedPreferences.isInitialized) return
        if (Looper.myLooper() != Looper.getMainLooper()) { gestureHandler.post { reconcileHeadGestures(wearHint) }; return }
        val connected = isConnected()
        val generation = BluetoothConnectionManager.connectionGeneration()
        gestureWear.reconcile(generation, BluetoothConnectionManager.getCurrentSocket() != null)
        val supported = airpodsInstance?.model?.capabilities?.contains(Capability.HEAD_GESTURES) == true
        // Unlike the general UI accessor, unknown A2DP proxy state is not optimistic here.
        val audioLocal = if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
            try { bluetoothA2dpProxy?.connectedDevices?.any { it.address == macAddress } == true } catch (_: SecurityException) { false }
        } else false
        val ownsConnection = aacpManager.getControlCommandStatus(
            AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION)?.value?.firstOrNull()?.toInt()
        val local = connected && supported && audioLocal && ownsConnection != 0 && !CrossDevice.peerAudioActive &&
            SystemClock.elapsedRealtime() >= peerDropCooldownUntilMs
        val worn = gestureWear.isWorn(generation)
        val context = headGestureContext()
        if (context == HeadGestureContext.RINGING || context == HeadGestureContext.ACTIVE_CALL) gestureTesting = false
        _headGestureTesting.value = gestureTesting
        val settings = gestureSettings ?: HeadGesturePrefs.read(sharedPreferences).also { gestureSettings = it }
        val gym = if (context == HeadGestureContext.TEST) gestureTestGym else GymModePrefs.isEnabled(this)
        val announcementAudible = settings.enabled && settings.shakeStopsAnnouncements &&
            (context == HeadGestureContext.NORMAL || context == HeadGestureContext.GYM) && isAnnouncementAudible()
        val snapshot = GestureSnapshot(settings, context, gym, local && worn,
            BluetoothConnectionManager.connectionGeneration(), announcementAudible, gestureWear.revision)
        if (snapshot != gestureSnapshot) {
            // Context/ear/ownership changes discard partial motion, retain completed cooldowns,
            // and require a neutral period before rearming (including insertion/removal motion).
            if (gestureSnapshot?.wearRevision != snapshot.wearRevision || gestureSnapshot?.generation != snapshot.generation) {
                HeadTracking.reset()
            }
            gestureSnapshot = snapshot
            gestureEpoch++
            gestureDetector?.awaitNeutral()
            _headGestureStatus.value = gestureDetector?.status ?: GestureDetector.Status()
        }
        val owners = HeadGesturePolicy.owners(settings, context, local, worn, diagnosticTrackingRequested,
            announcementAudible, knownOutOfEar = gestureWear.isKnown(generation) && !worn)
        val needsWear = diagnosticTrackingRequested || HeadGesture.entries.any {
            settings.resolve(it, context, announcementAudible) != HeadGestureDispatch.None
        }
        if (gestureWear.shouldRefresh(generation, SystemClock.elapsedRealtime(), needsWear, local, wearHint)) {
            Log.d("HeadGestures", "Refreshing authoritative wear report generation=$generation")
            val sent = aacpManager.sendDataPacketForGeneration(aacpManager.createRequestNotificationPacket(), generation)
            Log.d("HeadGestures", "Wear refresh sent=$sent")
        }
        gestureDetectionRequested = owners.detect
        val wanted = owners.track
        if (BuildConfig.DEBUG) {
            val decision = "connected=$connected supported=$supported audioLocal=$audioLocal owns=$ownsConnection " +
                "peerAudio=${CrossDevice.peerAudioActive} cooldown=${SystemClock.elapsedRealtime() < peerDropCooldownUntilMs} " +
                "wearGeneration=${gestureWear.reportGeneration} generation=$generation worn=$worn " +
                "context=$context enabled=${settings.enabled} nod=${settings.resolve(HeadGesture.NOD, context, announcementAudible)} " +
                "shake=${settings.resolve(HeadGesture.SHAKE, context, announcementAudible)} " +
                "tilt=${settings.resolve(HeadGesture.TILT, context, announcementAudible)} " +
                "detect=${owners.detect} track=$wanted diagnostics=$diagnosticTrackingRequested mask=${gestureWear.wornMask} " +
                "stream=${gestureStream.state(SystemClock.elapsedRealtime())}"
            if (decision != lastGestureDecision) {
                Log.d("HeadGestures", decision)
                lastGestureDecision = decision
            }
        }
        val motionService = motionServiceChoice ?: HeadMotionServiceChoice(
            sharedPreferences.getBoolean(MOTION_SERVICE_PREF, true)).also { motionServiceChoice = it }
        motionService.onNewConnection(generation)
        if (wanted && local && gestureStream.receivedNothing(SystemClock.elapsedRealtime()) && motionService.onNoData(generation)) {
            Log.d("HeadGestures", "No motion data; trying the other motion service alternate=${motionService.alternate}")
        }
        val command = gestureStream.reconcile(wanted, generation, motionService.alternate, SystemClock.elapsedRealtime(), commandAllowed = local)
        when (command) {
            HeadGestureStream.Command.START -> {
                gestureEpoch++
                Log.d("HeadGestures", "Starting motion stream generation=$generation retry=${gestureStream.retries}")
                val sent = sendHeadTrackingRequest(true)
                gestureStream.onCommandResult(command, sent)
                HeadTracking.reset()
                gestureDetector?.awaitNeutral()
            }
            HeadGestureStream.Command.STOP -> {
                gestureEpoch++
                val sent = sendHeadTrackingRequest(false)
                gestureStream.onCommandResult(command, sent)
                HeadTracking.reset()
                gestureDetector?.awaitNeutral()
            }
            HeadGestureStream.Command.NONE -> Unit
        }
        isHeadTrackingActive = gestureStream.acceptingSamples
    }

    private fun verifiedMotion(sample: io.automated.ventures.everypods.bluetooth.HeadMotionProtocol.Sample) =
        sample.service == io.automated.ventures.everypods.bluetooth.HeadMotionProtocol.VERIFIED_SERVICE

    private fun sendHeadTrackingRequest(start: Boolean): Boolean {
        // Recheck at the write boundary, including generation and current ownership.
        val currentGeneration = BluetoothConnectionManager.connectionGeneration()
        if (!gestureStream.matchesGeneration(currentGeneration) || !isConnected() || CrossDevice.peerAudioActive ||
            SystemClock.elapsedRealtime() < peerDropCooldownUntilMs ||
            aacpManager.getControlCommandStatus(AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION)?.value?.firstOrNull() == 0.toByte()) return false
        val localAudio = if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED) {
            try { bluetoothA2dpProxy?.connectedDevices?.any { it.address == macAddress } == true } catch (_: SecurityException) { false }
        } else false
        if (!localAudio) return false
        val alternate = gestureStream.commandAlternate
        val payload = if (alternate) {
            if (start) aacpManager.createAlternateStartHeadTrackingPacket() else aacpManager.createAlternateStopHeadTrackingPacket()
        } else {
            if (start) aacpManager.createStartHeadTrackingPacket() else aacpManager.createStopHeadTrackingPacket()
        }
        val sent = aacpManager.sendDataPacketForGeneration(payload, currentGeneration)
        Log.d("HeadGestures", "Tracking command start=$start alternate=$alternate generation=$currentGeneration sent=$sent")
        return sent
    }

    @SuppressLint("MissingPermission")
    fun reconnectFromSavedMac() {
        heartRateBlockedTakeover = null
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        device = bluetoothAdapter.bondedDevices.find {
            it.address == macAddress
        }
        if (device != null) {
            // Manual override: stamp intent so X1 does not treat the ensuing A2DP
            // connect as autonomous, and so lease claim on CONNECTED is allowed.
            lastTakeoverIntentMs = System.currentTimeMillis()
            val askedAt = SystemClock.elapsedRealtime()
            takeByHandAtMs.set(askedAt)
            val manualToken = takeoverAttemptFence.next()
            offlineAudioDriver.invalidateRelease()
            LidAutoconnectDiagnostics.logEvent("takeover_intent", mapOf("reason" to "manual_reconnect", "generation" to manualToken))
            val target = device!!
            CoroutineScope(Dispatchers.IO).launch {
                if (!takeoverAttemptFence.isCurrent(manualToken)) return@launch
                // Hand over like a media takeover: ask the holding peer to yield (pause,
                // close its control link, arm its cooldown) before paging the AirPods.
                // Connecting while the peer still drives them left A2DP stuck in
                // CONNECTING until Android's 30 s timeout, after which they went back.
                if (CrossDevice.isPeerConnected && CrossDevice.isAvailable) {
                    Log.d(TAG, "manual reconnect: asking holding peer to release first")
                    val connections = io.automated.ventures.everypods.relay.DeviceConnectionStore(this@AirPodsService)
                    connections.onlineHandoverPeers(CrossDevice.configuredPeers.filter(CrossDevice::isConnectedTo)).forEach { peer ->
                        CrossDevice.sendTo(peer, if (CrossDevice.keepsForHeartRate(peer)) CrossDevicePackets.REQUEST_TAKE.packet
                            else CrossDevicePackets.REQUEST_DISCONNECT.packet)
                    }
                    delay(MANUAL_HANDOVER_PEER_RELEASE_MS)
                    if (!takeoverAttemptFence.isCurrent(manualToken)) return@launch
                }
                Log.d(TAG, "connecting to $macAddress")
                submitExplicitAudioIntent(target,
                    io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.MANUAL,
                    manualToken)
                // Open the control link only once audio is ours, as the automatic path does.
                // A control connect racing the audio setup coincided with the AirPods
                // ignoring that setup; without audio the control link is useless anyway.
                val audioDeadline = SystemClock.elapsedRealtime() + MANUAL_CONTROL_LINK_WAIT_MS
                while (!isA2dpConnectedTo(target.address)) {
                    val current = takeoverAttemptFence.isCurrent(manualToken)
                    if (!current || SystemClock.elapsedRealtime() >= audioDeadline) {
                        Log.d(TAG, "manual reconnect: audio not connected; control link not opened")
                        if (current) tellReconnectFailed(askedAt)
                        return@launch
                    }
                    delay(250L)
                }
                if (!takeoverAttemptFence.isCurrent(manualToken)) return@launch
                connectToSocket(bluetoothAdapter, target, manual = true)
                // If A2DP is already ours after manual reconnect, claim immediately.
                if (holdsAirPods()) {
                    AudioLeasePrefs.claimLease(sharedPreferences, "reconnect_from_saved_mac")
                }
            }
        }
    }

    fun isConnected(): Boolean {
        // Single source of truth — the BluetoothConnectionManager StateFlow is the
        // post-handshake-ack signal. The legacy `socket.isConnected` was a stale
        // local snapshot and could disagree with the actual L2CAP link.
        return io.automated.ventures.everypods.bluetooth.BluetoothConnectionManager.isConnected()
    }

    /**
     * True when the saved AirPods are connected to THIS device over standard
     * Bluetooth A2DP — independent of the AACP L2CAP socket. On devices where
     * AACP never connects (e.g. non-rooted Xiaomi) the audio link still works,
     * and the UI uses this to show "connected via standard Bluetooth".
     *
     * Read-only accessor over the existing A2DP query; does not touch the
     * connectivity or handover flow.
     */
    fun isA2dpConnected(): Boolean = isA2dpConnectedTo(macAddress)

    /** Peer v2 reports unknown until a fresh local profile query settles ownership. */
    fun peerAudioOwnership(): io.automated.ventures.everypods.utils.peer.PeerOwnership {
        val adapter = runCatching { getSystemService(BluetoothManager::class.java).adapter }.getOrNull()
        val target = if (adapter?.isEnabled == true && macAddress.isNotBlank()) {
            runCatching { adapter.getRemoteDevice(macAddress) }.getOrNull()
        } else null
        val profile = target?.let { lidA2dpConnectionStateOrNull(it) }
        val connected = when (profile) {
            BluetoothProfile.STATE_CONNECTED -> true
            BluetoothProfile.STATE_DISCONNECTED -> false
            else -> null
        }
        return io.automated.ventures.everypods.utils.peer.headsetAudioOwnership(connected, isConnected())
    }

    /** Conservative headset-route use snapshot; unknown playback remains UNKNOWN. */
    fun peerAudioUse(): PeerAudioUse {
        // The call events first: an answered call is one also while the AirPods are still connecting, and the
        // platform reads below can time out while it starts.
        if (io.automated.ventures.everypods.utils.peer.CallTakeoverRules.keepsAirPods(localCallSignals())) return PeerAudioUse.CALL
        if (offlineAudioDriver.hasUnresolvedCommand()) return PeerAudioUse.UNKNOWN
        // Read on the audio-state thread with a bounded wait: peer links ask from their own threads, and these
        // reads block while AudioService does. Not knowing in time is unknown use.
        val platform = callAudioState.readForPeers(PEER_AUDIO_READ_TIMEOUT_MS) ?: return PeerAudioUse.UNKNOWN
        if (!platform.phoneStatePermitted) return PeerAudioUse.UNKNOWN
        if (io.automated.ventures.everypods.utils.peer.CallTakeoverRules.keepsAirPods(
                localCallSignals(telecomInCall = platform.telecomInCall))) return PeerAudioUse.CALL
        val state = runCatching {
            val adapter = getSystemService(BluetoothManager::class.java).adapter
            if (adapter?.isEnabled != true || macAddress.isBlank() ||
                checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) null
            else bluetoothA2dpProxy?.getConnectionState(adapter.getRemoteDevice(macAddress))
        }.getOrNull()
        // Disconnected is idle for this headset; unavailable or transitioning is unknown.
        if (state != BluetoothProfile.STATE_CONNECTED) {
            return io.automated.ventures.everypods.utils.peer.disconnectedHeadsetAudioUse(
                state == BluetoothProfile.STATE_DISCONNECTED, isConnected())
        }
        val playing = platform.musicActive ?: return PeerAudioUse.UNKNOWN
        return if (playing) PeerAudioUse.MEDIA else PeerAudioUse.IDLE
    }

    /**
     * True when THIS device currently holds the AirPods by ANY means — the AACP
     * L2CAP socket (full/AACP devices) OR the standard A2DP audio link (limited-mode
     * devices that never open AACP). Used by the cross-device ownership-reporting
     * path (status replies + connect announcements) so a limited-mode holder
     * correctly tells peers it has the pods. `isConnected()` alone is AACP-only and
     * reports false on limited devices even while they hold the audio link — which
     * made peers wrongly drop a limited holder from their `holders` set.
     */
    fun holdsAirPods(): Boolean = isConnected() || isA2dpConnected()

    /** Never use the optimistic proxy-unavailable ownership cache as completion proof. */
    fun hasConfirmedPassiveAudioConnection(): Boolean {
        // AACP can be connected while A2DP is absent or still negotiating.
        val target = device ?: runCatching {
            getSystemService(BluetoothManager::class.java).adapter?.getRemoteDevice(macAddress)
        }.getOrNull() ?: return false
        return lidA2dpConnectionStateOrNull(target) == BluetoothProfile.STATE_CONNECTED
    }

    /**
     * Handover policy gate for PASSIVE, event-driven connect attempts (BLE
     * availability tick, battery case-open, ear-in). Returns true only when a
     * proactive grab is permitted:
     *   - we're not in a shared arrangement (cross-device off OR no peer set), OR
     *   - we already hold the A2DP link, so connecting is local audio management
     *     (resume), not stealing the pods from the peer.
     *
     * A disconnection event must NEVER lead to a grab — in a shared arrangement
     * the only ways to acquire the pods are an intentful takeOver() (call /
     * media-start) or the manual "Reconnect to last device" button, both of
     * which bypass this gate.
     */

    @SuppressLint("MissingPermission")
    private fun peerDisplayName(mac: String): String {
        return try {
            val adapter = getSystemService(BluetoothManager::class.java).adapter
            val remote = runCatching { adapter?.getRemoteDevice(mac)?.name }.getOrNull()
            remote?.takeIf { it.isNotBlank() }
                ?: adapter?.bondedDevices?.find { it.address.equals(mac, ignoreCase = true) }?.name
                ?: mac
        } catch (_: Exception) {
            mac
        }
    }

    /**
     * Best-effort owner hint for logs/UX. CrossDevice peers can be named; a foreign
     * phone (old EveryPods / iPhone / Mac) is not visible via public A2DP APIs.
     */
    @SuppressLint("MissingPermission")
    private fun resolveA2dpOwnerHint(): A2dpOwnerHint {
        val peerMac = CrossDevice.holders.firstOrNull()
        if (peerMac != null) {
            return A2dpOwnerHint(
                kind = "peer_cross_device",
                ownerMac = peerMac,
                displayName = peerDisplayName(peerMac),
            )
        }
        return A2dpOwnerHint(
            kind = "foreign_or_unknown",
            ownerMac = null,
            displayName = null,
        )
    }

    private fun logLidOwnerContext(reason: String, hint: A2dpOwnerHint = resolveA2dpOwnerHint()) {
        Log.d(
            TAG,
            "<LogCollector:LidLease> owner_context reason=$reason kind=${hint.kind} " +
                "ownerMac=${hint.ownerMac ?: "-"} displayName=${hint.displayName ?: "-"} " +
                "holders=${CrossDevice.holders.concurrentCopy()}"
        )
    }

    /** Soft UX once per lid-open: no auto-steal; playback/manual reconnect remains the path. */
    private fun maybeNotifyLidOtherOwner(reason: String) {
        // Observing a peer holder is not an ownership departure from this device.
        // Keep diagnostics, but do not toast or show a misleading "Moved" island.
        logLidOwnerContext(reason, resolveA2dpOwnerHint())
    }

    private fun cancelPendingLidAutoconnect(reason: String, expire: Boolean = false) {
        if (passiveRecoveryDeadlineMs != 0L) caseEpisodeWakeGuard.release(passiveRecoveryDeadlineMs)
        if (passiveRecoveryDeadlineMs != 0L) {
            if (expire) offlineAudioDriver.expire(passiveRecoveryDeadlineMs)
            else offlineAudioDriver.cancel(passiveRecoveryDeadlineMs)
        }
        audioPeerGrantBridge.cancel(passiveRecoveryDeadlineMs)
        passiveRecoveryDeadlineMs = 0L
        pendingLidAutoconnectRunnable?.let {
            lidAutoconnectHandler.removeCallbacks(it)
            pendingLidAutoconnectRunnable = null
            LidAutoconnectDiagnostics.logEvent(
                "skip",
                mapOf("reason" to "cancelled_$reason"),
            )
        }
        cancelPendingFluxRecheck()
    }

    /** Release early after a skip or terminal result; the episode deadline remains for deduplication. */
    private fun releaseCaseWakeIfIdle(deadline: Long) {
        val current = offlineAudioCoordinator.snapshot
        val active = current.intent?.id == deadline && current.result == null
        val pending = pendingLidAutoconnectRunnable != null || pendingFluxRecheckRunnable != null
        caseEpisodeWakeGuard.releaseIfIdle(deadline, pending, active)
    }

    private fun cancelPendingFluxRecheck() {
        pendingFluxRecheckRunnable?.let {
            lidAutoconnectHandler.removeCallbacks(it)
            pendingFluxRecheckRunnable = null
        }
    }

    /**
     * An A2DP route that appears and disappears immediately after a passive lid
     * attempt means a remote owner rejected or reclaimed it. Do not turn that into
     * the normal 1/2.5/4.5-second retry burst.
     */
    fun recordLidA2dpConnected(connectedAtMs: Long) {
        lidAutoconnectA2dpConnectedAtMs = connectedAtMs
    }

    fun abortContestedLidAutoconnect(disconnectedAtMs: Long) {
        if (!LidAutoconnectPolicy.isContestedConnection(
                lidAttemptAtMs = lastLidAutoconnectAttemptElapsedMs,
                a2dpConnectedAtMs = lidAutoconnectA2dpConnectedAtMs,
                a2dpDisconnectedAtMs = disconnectedAtMs,
            )
        ) return

        lidAutoconnectContentionUntilMs =
            disconnectedAtMs + LidAutoconnectPolicy.CONTENTION_COOLDOWN_MS
        cancelPendingLidAutoconnect("a2dp_contention")
        // A brief route failure is not proof of a different last holder.
        // Preserve the lease until confirmed peer ownership or explicit yield.
        LidAutoconnectDiagnostics.logEvent(
            "skip",
            mapOf(
                "reason" to "a2dp_contention",
                "cooldownMs" to LidAutoconnectPolicy.CONTENTION_COOLDOWN_MS,
            ),
        )
    }

    private fun invalidateRemoteCaseEvidence() {
        remoteCaseRevision.incrementAndGet()
        remoteCaseEvidence = null
    }

    private fun publishRemoteCaseObservation(status: BLEManager.AirPodsStatus) {
        val now = SystemClock.elapsedRealtime()
        // The last holder already has local evidence; avoid opening an extra peer
        // socket while it can handle the episode itself or currently holds audio.
        if (AudioLeasePrefs.isLeaseHolder(sharedPreferences) || hasConfirmedPassiveAudioConnection() ||
            !(status.lidOpen || status.isLeftInEar || status.isRightInEar) ||
            !LidAutoconnectPolicy.isFreshBleObservation(status.observedAtElapsedMs, now) ||
            !bleManager.isIdentityVerified(status.address)) return
        val headset = runCatching { java.util.UUID.fromString(
            io.automated.ventures.everypods.utils.peer.PeerIdentityStore.headsetIdFromAddress(macAddress)) }.getOrNull() ?: return
        val observation = LocalCaseObservation(java.util.UUID.randomUUID(), headset, status.observedAtElapsedMs)
        synchronized(localCaseObservationLock) {
            localCaseObservations.entries.removeAll { (_, old) -> now >= old.observedAtMs && now - old.observedAtMs > 5_000L }
            // Fail closed if unusually many different observations arrive in one window.
            if (localCaseObservations.size >= 16) return
            localCaseObservations[observation.id] = observation
            localCaseObservation = observation
        }
        currentRemoteCaseObservation(observation.id)?.let(CrossDevice::publishRemoteCaseObservation)
    }

    /** Invalidate every still-fresh hint when authoritative storage is observed. */
    private fun withdrawLocalCaseObservations() {
        val now = SystemClock.elapsedRealtime()
        val session = runCatching { java.util.UUID.fromString(CrossDevice.processSessionId) }.getOrNull()
        val observations = synchronized(localCaseObservationLock) {
            val live = localCaseObservations.values.filter { now >= it.observedAtMs && now - it.observedAtMs <= 5_000L }
            localCaseObservations.clear()
            localCaseObservation = null
            live
        }
        if (session != null) observations.forEach { observation ->
            CrossDevice.publishRemoteCaseWithdrawal(
                io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceMessage.Message.Withdrawal(
                    session, observation.headset, observation.id))
        }
    }

    fun retryRecentRemoteCaseObservation() {
        localCaseObservation?.let { currentRemoteCaseObservation(it.id) }?.let(CrossDevice::publishRemoteCaseObservation)
    }

    /** Re-read identity and availability at challenge time, not just when a hint was sent. */
    fun currentRemoteCaseObservation(id: java.util.UUID): io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceExchange.Observation? {
        if (AudioLeasePrefs.isLeaseHolder(sharedPreferences) || hasConfirmedPassiveAudioConnection()) return null
        val observation = localCaseObservation?.takeIf { it.id == id } ?: return null
        val session = runCatching { java.util.UUID.fromString(CrossDevice.processSessionId) }.getOrNull() ?: return null
        val currentHeadset = runCatching { java.util.UUID.fromString(
            io.automated.ventures.everypods.utils.peer.PeerIdentityStore.headsetIdFromAddress(macAddress)) }.getOrNull()
        if (currentHeadset != observation.headset) return null
        val status = if (::bleManager.isInitialized) bleManager.getMostRecentStatus() else null
        val now = SystemClock.elapsedRealtime()
        val age = now - observation.observedAtMs
        if (status == null || age !in 0..5_000L ||
            !LidAutoconnectPolicy.isFreshBleObservation(status.observedAtElapsedMs, now) ||
            !(status.lidOpen || status.isLeftInEar || status.isRightInEar) ||
            !bleManager.isIdentityVerified(status.address)) return null
        return io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceExchange.Observation(
            session, observation.headset, observation.id, age.toInt(), identityVerified = true, available = true)
    }

    /** Unknown local audio, contradictory stored evidence, or unsynchronized peers fail closed. */
    fun remoteCaseReceiverState(peerSession: java.util.UUID?): io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceExchange.ReceiverState? {
        if (!::sharedPreferences.isInitialized) return null
        val session = runCatching { java.util.UUID.fromString(CrossDevice.processSessionId) }.getOrNull() ?: return null
        val headset = runCatching { java.util.UUID.fromString(
            io.automated.ventures.everypods.utils.peer.PeerIdentityStore.headsetIdFromAddress(macAddress)) }.getOrNull()
        val now = SystemClock.elapsedRealtime()
        val status = if (::bleManager.isInitialized) bleManager.getMostRecentStatus() else null
        val stored = confirmedAacpCaseStorage() || status?.let { bleConfirmsStored(it, now) } == true
        return io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceExchange.ReceiverState(
            session, peerSession, headset, remoteCaseRevision.get(),
            AudioLeasePrefs.isFeatureEnabled(sharedPreferences) && !stored && peerAudioUse() == PeerAudioUse.IDLE,
            AudioLeasePrefs.leaseEverSet(sharedPreferences) && AudioLeasePrefs.isLeaseHolder(sharedPreferences),
            peerSession != null && CrossDevice.hasFreshPeerOwnershipSnapshot())
    }

    private fun remoteCaseEvidenceUsable(evidence: io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceExchange.Accepted, now: Long): Boolean {
        if (evidence.remainingFreshMs <= 0 || now < evidence.acceptedAtMs ||
            now - evidence.acceptedAtMs >= evidence.remainingFreshMs ||
            !CrossDevice.isRemoteCaseEvidenceCurrent(evidence.peerId, evidence.peerSession, evidence.observation, now)) return false
        val state = remoteCaseReceiverState(evidence.peerSession) ?: return false
        return state.localSession == evidence.localSession && state.headset == evidence.headset &&
            state.localRevision == evidence.localRevision && state.enabled && state.lastHolder && state.synchronized
    }

    fun acceptRemoteCaseEvidence(evidence: io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceExchange.Accepted) {
        lidAutoconnectHandler.post {
            val now = SystemClock.elapsedRealtime()
            if (!remoteCaseEvidenceUsable(evidence, now)) return@post
            remoteCaseEvidence = evidence
            LidAutoconnectDiagnostics.logEvent("remote_case_evidence", mapOf("remainingMs" to
                (evidence.remainingFreshMs - (now - evidence.acceptedAtMs))))
            if (!lidOpenState || now >= passiveRecoveryDeadlineMs) {
                lidOpenState = true
                maybeScheduleLidAutoconnect()
            } else {
                // A fresh peer observation can arrive after an earlier check saw
                // a transient A2DP connection. Wake the active episode to check again.
                scheduleLidAutoconnectRetry("fresh_remote_evidence", 0L)
            }
        }
    }

    fun withdrawRemoteCaseEvidence(address: String, message: io.automated.ventures.everypods.utils.peer.RemoteCaseEvidenceMessage.Message.Withdrawal) {
        lidAutoconnectHandler.post {
            val active = remoteCaseEvidence ?: return@post
            if (!active.peerId.equals(address, ignoreCase = true) || active.peerSession != message.session ||
                active.headset != message.headset || active.observation != message.observation) return@post
            invalidateRemoteCaseEvidence()
            lidOpenState = false
            cancelPendingLidAutoconnect("remote_stored")
            CrossDevice.cancelPassiveAcquisition()
        }
    }

    /** A live AACP transition can initiate the same bounded passive episode as BLE. */
    private fun submitPassiveAacpEvidence(source: String) {
        val now = SystemClock.elapsedRealtime()
        lastAacpPassiveEvidenceMs = now
        LidAutoconnectDiagnostics.logEvent("passive_evidence", mapOf("source" to source))
        if (!AudioLeasePrefs.isFeatureEnabled(sharedPreferences) || isA2dpConnected()) return
        // Coalesce repeated evidence into the current attempt instead of resetting its budget.
        if (lidOpenState && now < passiveRecoveryDeadlineMs) return
        lidOpenState = true
        maybeScheduleLidAutoconnect()
    }

    /**
     * A fresh, identity-verified AirPods advertisement can start recovery even on
     * phones that do not expose the AirPods AACP case event. The remembered holder
     * is eligible to try; peer arbitration and the normal command-boundary checks
     * still decide whether a connection may be issued.
     */
    private fun submitPassiveBleAvailability(status: BLEManager.AirPodsStatus, now: Long) {
        if (!LidAutoconnectPolicy.mayStartFromBleAvailability(
                status.observedAtElapsedMs, now, bleManager.isIdentityVerified(status.address),
                status.lidOpen, status.isLeftInEar, status.isRightInEar,
                bleConfirmsStored(status, now), AudioLeasePrefs.isFeatureEnabled(sharedPreferences),
                AudioLeasePrefs.isLeaseHolder(sharedPreferences), holdsAirPods())) return

        lastBlePassiveEvidenceMs = status.observedAtElapsedMs
        if (!lidOpenState || now >= passiveRecoveryDeadlineMs) {
            lidOpenState = true
            LidAutoconnectDiagnostics.logEvent("passive_evidence", mapOf(
                "source" to "verified_ble_available",
                "lidOpen" to status.lidOpen,
                "leftInEar" to status.isLeftInEar,
                "rightInEar" to status.isRightInEar,
            ))
            maybeScheduleLidAutoconnect()
        }
    }

    /** A broadcast triggers a fresh query; the untagged broadcast is never command proof. */
    private fun observeOfflineAudioProfile(headset: String, state: Int) {
        val profile = when (state) {
            BluetoothProfile.STATE_CONNECTED -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.CONNECTED
            BluetoothProfile.STATE_CONNECTING -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.CONNECTING
            BluetoothProfile.STATE_DISCONNECTED -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.DISCONNECTED
            BluetoothProfile.STATE_DISCONNECTING -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.DISCONNECTING
            else -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.UNKNOWN
        }
        offlineAudioDriver.onProfileBroadcast(headset, profile)
    }

    private fun confirmedAacpCaseStorage(): Boolean =
        ::socket.isInitialized && socket.isConnected &&
            hrCaseStorage.confirmed(BluetoothConnectionManager.connectionGeneration())

    private fun hasFreshAacpRemovalEvidence(now: Long): Boolean =
        lastAacpPassiveEvidenceMs > 0L && now >= lastAacpPassiveEvidenceMs &&
            now - lastAacpPassiveEvidenceMs <= 10_000L && ::socket.isInitialized && socket.isConnected &&
            !confirmedAacpCaseStorage()

    private fun bleConfirmsStored(status: BLEManager.AirPodsStatus, now: Long): Boolean =
        LidAutoconnectPolicy.bleConfirmsStored(status.observedAtElapsedMs, now, status.lidOpen,
            status.isLeftCharging, status.isRightCharging, status.isLeftInEar, status.isRightInEar,
            status.leftBattery?.let { it in 0..100 } == true &&
                status.rightBattery?.let { it in 0..100 } == true)

    private fun offlineAudioEvidence(headset: String, intent: io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Intent?): io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Evidence {
        val adapter = runCatching { getSystemService(BluetoothManager::class.java).adapter }.getOrNull()
        val target = runCatching { adapter?.getRemoteDevice(headset) }.getOrNull()
        val state = target?.let { lidA2dpConnectionStateOrNull(it) }
        val profile = when (state) {
            BluetoothProfile.STATE_CONNECTED -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.CONNECTED
            BluetoothProfile.STATE_CONNECTING -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.CONNECTING
            BluetoothProfile.STATE_DISCONNECTED -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.DISCONNECTED
            BluetoothProfile.STATE_DISCONNECTING -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.DISCONNECTING
            else -> io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Profile.UNKNOWN
        }
        val status = if (::bleManager.isInitialized) bleManager.getMostRecentStatus() else null
        val now = SystemClock.elapsedRealtime()
        val bleStored = status?.let { bleConfirmsStored(it, now) } == true
        val aacpStored = confirmedAacpCaseStorage()
        val aacpFresh = hasFreshAacpRemovalEvidence(now)
        val freshLidOpen = status?.let {
            it.lidOpen && LidAutoconnectPolicy.isFreshBleObservation(it.observedAtElapsedMs, now)
        } == true
        val stored = LidAutoconnectPolicy.storedBudsCancel(aacpStored, bleStored, freshLidOpen, aacpFresh)
        val bleFresh = status?.let {
            LidAutoconnectPolicy.isFreshBleObservation(it.observedAtElapsedMs, now) &&
                (it.lidOpen || it.isLeftInEar || it.isRightInEar ||
                    LidAutoconnectPolicy.bleCanKeepRemovalIntent(lastBlePassiveEvidenceMs,
                        it.observedAtElapsedMs, now, stored))
        } == true
        val remoteFresh = remoteCaseEvidence?.let { remoteCaseEvidenceUsable(it, now) } == true
        val fresh = bleFresh || aacpFresh || remoteFresh
        val shared = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
        val passive = intent?.trigger == io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.PASSIVE
        val needsGrant = passive && shared && !mayRecoverOfflineLastHolder()
        val coordinator = offlineAudioCoordinator.snapshot
        val commandNumber = if (coordinator.unresolved) coordinator.commands else coordinator.commands + 1
        val grantIntent = coordinator.intent?.id
        val grantValid = needsGrant && grantIntent != null && audioPeerGrantBridge.isValid(grantIntent, commandNumber)
        val policy = AudioLeasePrefs.policySnapshot(sharedPreferences,
            overrideReason = if (lidOpenState) null else "case_episode_inactive")
        return io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Evidence(
            nowMs = SystemClock.elapsedRealtime(), enabled = policy.effectiveEnabled,
            fresh = fresh, budsStored = stored,
            adapterAvailable = adapter?.isEnabled == true && target != null,
            peerBusy = passive && (CrossDevice.isAvailable || SystemClock.elapsedRealtime() < peerDropCooldownUntilMs ||
                SystemClock.elapsedRealtime() < lidAutoconnectContentionUntilMs),
            requiresGrant = needsGrant, grantValid = grantValid, profile = profile,
            grantIntentId = if (grantValid) grantIntent else null,
            grantCommandNumber = if (grantValid) commandNumber else null,
        )
    }

    /**
     * True when the AirPods themselves say no device is connected to them. They advertise Idle, Music or Call while
     * any device is, also one that EveryPods can't reach. Only a fresh advert from the user's own AirPods counts.
     */
    fun airPodsAdvertiseDisconnected(): Boolean {
        val status = (if (::bleManager.isInitialized) bleManager.getMostRecentStatus() else null) ?: return false
        return LidAutoconnectPolicy.advertisesNoConnection(status.connectionState, status.observedAtElapsedMs,
            SystemClock.elapsedRealtime()) && bleManager.isIdentityVerified(status.address)
    }

    private val headsetUseEvidence = io.automated.ventures.everypods.utils.HeadsetUseEvidence()

    /** The AirPods have a Bluetooth link to this phone, with or without audio. */
    @Volatile private var headsetLinkedHere = false

    private fun recordHeadsetUse(status: BLEManager.AirPodsStatus) {
        if (!bleManager.isIdentityVerified(status.address)) return
        headsetUseEvidence.observe(status.connectionState, status.isLeftInEar || status.isRightInEar,
            status.observedAtElapsedMs, linkedHere = headsetLinkedHere || holdsAirPods())
    }

    /**
     * True when the AirPods' own adverts say that a device other than this phone may be using them: playing, in a
     * call, or worn while connected to something. An automatic connect must not take them from it.
     */
    fun airPodsMayBeInUseElsewhere(): Boolean {
        if (!::bleManager.isInitialized) return false
        bleManager.getMostRecentStatus()?.let(::recordHeadsetUse)
        return headsetUseEvidence.mayBeInUse(SystemClock.elapsedRealtime())
    }

    /** Re-check ownership before every delayed passive retry. */
    private fun mayRecoverOfflineLastHolder(): Boolean =
        CrossDeviceReconnectPolicy.mayRecoverOfflineLastHolder(
            AudioLeasePrefs.isLeaseHolder(sharedPreferences),
            AudioLeasePrefs.leaseEverSet(sharedPreferences),
            CrossDevice.configuredPeers.any { CrossDevice.isConnectedTo(it) },
            CrossDevice.isAvailable,
            airPodsMayBeInUseElsewhere(),
        )

    private fun mayContinueLidAutoconnect(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (!lidOpenState || !AudioLeasePrefs.isFeatureEnabled(sharedPreferences) ||
            now >= passiveRecoveryDeadlineMs) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "intent_expired_or_cancelled"))
            return false
        }
        if (now < lidAutoconnectContentionUntilMs) {
            LidAutoconnectDiagnostics.logEvent(
                "skip",
                mapOf("reason" to "a2dp_contention_cooldown"),
            )
            return false
        }
        val shared = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
        if (shared && mayRecoverOfflineLastHolder()) return true
        val synchronizedPeers = CrossDevice.hasFreshPeerOwnershipSnapshot()
        if (!CrossDeviceReconnectPolicy.mayPassivelyAcquire(
                shared, synchronizedPeers, CrossDevice.isAvailable,
            )
        ) {
            LidAutoconnectDiagnostics.logEvent(
                "skip",
                mapOf("reason" to if (CrossDevice.isAvailable) "peer_holding_retry" else "peer_ownership_unknown"),
            )
            return false
        }
        return true
    }

    /**
     * Restart / keep BLE proximity scanning alive. Without this, a single failed
     * startScan (or BT off→on without re-arm) leaves Option 1 with zero lid_open
     * events until the process is force-stopped.
     */
    fun ensureBleScanning(reason: String, force: Boolean = false) {
        if (!::bleManager.isInitialized) return
        val ageBefore = bleManager.msSinceLastAdvertisement()
        val wasActive = bleManager.isScanCallbackActive()
        LidAutoconnectDiagnostics.logEvent(
            "ble_scan_ensure",
            mapOf(
                "reason" to reason,
                "force" to force,
                "wasActive" to wasActive,
                "ageMs" to ageBefore,
            ),
        )
        bleManager.ensureScanning(reason, force = force)
    }

    /** Re-acquire A2DP profile proxy if the system dropped the binder. */
    fun ensureA2dpProxyBound(reason: String) {
        if (bluetoothA2dpProxy != null) return
        LidAutoconnectDiagnostics.logEvent("a2dp_proxy_rebind", mapOf("reason" to reason))
        acquireA2dpProxy()
    }

    /**
     * When A2DP reports no local sink AND BLE has gone silent, restart the scan
     * (throttled). Matches the post-install stall: recurring A2DP miss with quiet
     * AirPodsBLE and no lid_open until process restart.
     */
    private fun maybeRecoverAfterA2dpMiss(mac: String, sinksSummary: String) {
        if (!::bleManager.isInitialized) return
        val now = System.currentTimeMillis()
        if (now - lastBleRecoverAtMs < bleRecoverThrottleMs) return
        if (!bleManager.isScanStale()) return
        val age = bleManager.msSinceLastAdvertisement()
        lastBleRecoverAtMs = now
        LidAutoconnectDiagnostics.logEvent(
            "ble_recover_a2dp_miss",
            mapOf(
                "mac" to mac,
                "sinks" to sinksSummary,
                "ageMs" to age,
                "scanActive" to bleManager.isScanCallbackActive(),
            ),
        )
        ensureBleScanning("a2dp_miss_ble_silent", force = true)
        ensureA2dpProxyBound("a2dp_miss_ble_silent")
    }

    private fun startBleScanWatchdog() {
        bleScanWatchdogJob?.cancel()
        bleScanWatchdogJob = CoroutineScope(Dispatchers.Default).launch {
            while (isActive) {
                delay(bleScanWatchdogIntervalMs)
                if (!::bleManager.isInitialized) continue
                val adapter = try {
                    getSystemService(BluetoothManager::class.java).adapter
                } catch (_: Exception) {
                    null
                }
                if (adapter == null || !adapter.isEnabled) continue
                // Only care when we have a bonded / saved AirPods identity — otherwise
                // there is nothing for Option 1 to listen for.
                val hasIdentity = macAddress.isNotEmpty() ||
                    (try {
                        sharedPreferences.getString("mac_address", "")?.isNotEmpty() == true
                    } catch (_: Exception) {
                        false
                    })
                if (!hasIdentity) continue
                if (bleManager.isScanStale()) {
                    val age = bleManager.msSinceLastAdvertisement()
                    LidAutoconnectDiagnostics.logEvent(
                        "ble_scan_watchdog",
                        mapOf(
                            "active" to bleManager.isScanCallbackActive(),
                            "ageMs" to age,
                            "action" to if (bleManager.isScanCallbackActive()) "probe" else "restart",
                        ),
                    )
                    ensureBleScanning("watchdog", force = true)
                }
            }
        }
    }

    /**
     * Option 1 lid-open auto-grab. Schedules connectAudio after a short delay so a
     * false lid blip that closes within BLEManager lid-close timeout can cancel.
     * Never sets manual=true on connectToSocket.
     */
    @SuppressLint("MissingPermission")
    private fun maybeScheduleLidAutoconnect() {
        val feature = AudioLeasePrefs.isFeatureEnabled(sharedPreferences)
        if (!feature) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "feature_off", "feature" to false))
            return
        }
        val shared = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
        val holder = AudioLeasePrefs.isLeaseHolder(sharedPreferences)
        val everSet = AudioLeasePrefs.leaseEverSet(sharedPreferences)
        val macPresent = macAddress.isNotEmpty()
        LidAutoconnectDiagnostics.enrichSnapshot(
            featureEnabled = feature,
            holder = holder,
            leaseEverSet = everSet,
            shared = shared,
            peerHolding = CrossDevice.isAvailable,
            holders = LidAutoconnectDiagnostics.truncatedHolders(),
            macPresent = macPresent,
        )
        LidAutoconnectDiagnostics.logEvent(
            "lease_check",
            mapOf(
                "holder" to holder,
                "shared" to shared,
                "peerHolding" to CrossDevice.isAvailable,
                "leaseEverSet" to everSet,
                "macPresent" to macPresent,
            ),
        )

        if (LidAutoconnectPolicy.isDuplicateActiveEpisode(SystemClock.elapsedRealtime(), passiveRecoveryDeadlineMs)) {
            LidAutoconnectDiagnostics.logEvent("lid_episode_coalesced")
            return
        }

        cancelPendingLidAutoconnect("reschedule")

        passiveRecoveryDeadlineMs = SystemClock.elapsedRealtime() + 45_000L
        val deadline = passiveRecoveryDeadlineMs
        val runnable = Runnable {
            if (passiveRecoveryDeadlineMs == deadline) {
                pendingLidAutoconnectRunnable = null
                try { runLidAutoconnectAttempt() }
                finally { releaseCaseWakeIfIdle(deadline) }
            }
        }
        val wakeAcquired = caseEpisodeWakeGuard.acquire(deadline, 45_000L)
        LidAutoconnectDiagnostics.logEvent("case_execution_lease", mapOf("acquired" to wakeAcquired, "timeoutMs" to 45_000L))
        lidAutoconnectHandler.postDelayed({
            if (passiveRecoveryDeadlineMs == deadline) {
                lidOpenState = false
                cancelPendingLidAutoconnect("intent_expired", expire = true)
                CrossDevice.cancelPassiveAcquisition()
            }
        }, 45_000L)
        pendingLidAutoconnectRunnable = runnable
        // Delay slightly under LID_CLOSE_TIMEOUT so a quick close cancels first.
        lidAutoconnectHandler.postDelayed(runnable, 400L)
        LidAutoconnectDiagnostics.logEvent(
            "schedule",
            mapOf("delayMs" to 400, "feature" to true),
        )
    }

    /** Recheck within the existing case-open budget without extending its deadline. */
    private fun scheduleLidAutoconnectRetry(reason: String, delayMs: Long) {
        val deadline = passiveRecoveryDeadlineMs
        if (!lidOpenState || deadline == 0L || SystemClock.elapsedRealtime() >= deadline ||
            pendingLidAutoconnectRunnable != null) return
        if (macAddress.isBlank() || !AudioLeasePrefs.isLeaseHolder(sharedPreferences)) return
        val evidence = offlineAudioEvidence(macAddress, null)
        if (!evidence.fresh || evidence.budsStored) return
        val runnable = Runnable {
            if (passiveRecoveryDeadlineMs == deadline) {
                pendingLidAutoconnectRunnable = null
                try { runLidAutoconnectAttempt() }
                finally { releaseCaseWakeIfIdle(deadline) }
            }
        }
        pendingLidAutoconnectRunnable = runnable
        lidAutoconnectHandler.postDelayed(runnable, delayMs)
        LidAutoconnectDiagnostics.logEvent("retry_schedule", mapOf("reason" to reason, "delayMs" to delayMs))
    }

    @SuppressLint("MissingPermission")
    private fun runLidAutoconnectAttempt() {
        if (!lidOpenState || SystemClock.elapsedRealtime() >= passiveRecoveryDeadlineMs) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "intent_expired_or_cancelled"))
            return
        }
        val feature = AudioLeasePrefs.isFeatureEnabled(sharedPreferences)
        if (!feature) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "feature_off", "feature" to false))
            return
        }

        val shared = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
        val holder = AudioLeasePrefs.isLeaseHolder(sharedPreferences)
        val everSet = AudioLeasePrefs.leaseEverSet(sharedPreferences)
        val macPresent = macAddress.isNotEmpty()
        val now = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val cooldownLeft = (peerDropCooldownUntilMs - nowElapsed).coerceAtLeast(0L)
        val fluxAgeMs = if (lastA2dpStateChangeMs > 0) now - lastA2dpStateChangeMs else -1L
        LidAutoconnectDiagnostics.enrichSnapshot(
            featureEnabled = feature,
            holder = holder,
            leaseEverSet = everSet,
            shared = shared,
            peerHolding = CrossDevice.isAvailable,
            holders = LidAutoconnectDiagnostics.truncatedHolders(),
            fluxAgeMs = if (fluxAgeMs >= 0) fluxAgeMs else null,
            cooldownLeftMs = if (nowElapsed < peerDropCooldownUntilMs) cooldownLeft else 0L,
            macPresent = macPresent,
        )
        LidAutoconnectDiagnostics.logEvent(
            "lease_check",
            mapOf(
                "holder" to holder,
                "shared" to shared,
                "peerHolding" to CrossDevice.isAvailable,
                "leaseEverSet" to everSet,
                "macPresent" to macPresent,
            ),
        )

        if (macAddress.isEmpty()) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "no_bonded_mac", "macPresent" to false))
            return
        }
        if (!shared && !mayContinueLidAutoconnect()) return
        if (shared && nowElapsed < lidAutoconnectContentionUntilMs) return
        if (isA2dpConnected()) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "already_holds"))
            // A2DP may be in the process of disconnecting from a competing
            // device. Keep checking during this episode so that transient
            // connectivity does not consume the only reconnect attempt.
            scheduleLidAutoconnectRetry("a2dp_still_connected", 1_200L)
            return
        }
        if (shared && CrossDevice.isAvailable) {
            val hint = resolveA2dpOwnerHint()
            LidAutoconnectDiagnostics.logEvent(
                "skip",
                mapOf(
                    "reason" to "peer_holding",
                    "ownerKind" to hint.kind,
                    "ownerMac" to (hint.ownerMac ?: "-"),
                    "displayName" to (hint.displayName ?: "-"),
                    "holdersCount" to CrossDevice.holders.size,
                    "holders" to LidAutoconnectDiagnostics.truncatedHolders(),
                ),
            )
            maybeNotifyLidOtherOwner("peer_holding")
            return
        }
        val mayGrab = if (shared) holder && everSet else AudioLeasePrefs.mayLidAutoGrab(
                false, holder, everSet,
                peersSynchronized = CrossDevice.hasFreshPeerOwnershipSnapshot(),
                peerHolding = CrossDevice.isAvailable,
            )
        if (!mayGrab) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "not_lease_holder", "holder" to holder))
            return
        }
        if (nowElapsed < peerDropCooldownUntilMs) {
            LidAutoconnectDiagnostics.logEvent(
                "skip",
                mapOf("reason" to "peer_drop_cooldown", "cooldownLeftMs" to cooldownLeft),
            )
            return
        }
        if (lastA2dpStateChangeMs > 0 && fluxAgeMs < A2DP_STATE_FLUX_WINDOW_MS) {
            // Other gates passed except flux: log skip and schedule exactly one recheck.
            LidAutoconnectDiagnostics.logEvent(
                "skip",
                mapOf("reason" to "a2dp_flux", "fluxAgeMs" to fluxAgeMs),
            )
            scheduleFluxRecheck(fluxAgeMs)
            return
        }
        if (lastLidAutoconnectAttemptElapsedMs > 0 && (nowElapsed - lastLidAutoconnectAttemptElapsedMs) < LID_AUTOCONNECT_DEBOUNCE_MS) {
            val debounceLeft = LID_AUTOCONNECT_DEBOUNCE_MS - (nowElapsed - lastLidAutoconnectAttemptElapsedMs)
            LidAutoconnectDiagnostics.logEvent(
                "skip",
                mapOf("reason" to "debounce", "debounceLeftMs" to debounceLeft),
            )
            return
        }

        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        val savedDevice = bluetoothAdapter?.bondedDevices?.find { it.address == macAddress }
        if (savedDevice == null) {
            LidAutoconnectDiagnostics.logEvent("skip", mapOf("reason" to "device_not_bonded", "macPresent" to true))
            return
        }

        if (shared && mayRecoverOfflineLastHolder()) {
            CrossDevice.cancelPassiveAcquisition()
            LidAutoconnectDiagnostics.logEvent("offline_last_holder_recovery")
        }
        startLidConnectWithRetries(savedDevice)
    }

    /**
     * Shared connect+retry path for a normal lid attempt and for flux_recheck retry.
     * Debounce: [lastLidAutoconnectAttemptElapsedMs] is stamped here so a flux_recheck that
     * fires soon after a skipped attempt is still allowed to connect (the skip never
     * stamped debounce); subsequent accidental double-fires within
     * [LID_AUTOCONNECT_DEBOUNCE_MS] are still gated by the caller before invoking this.
     */
    @SuppressLint("MissingPermission")
    private fun startLidConnectWithRetries(savedDevice: android.bluetooth.BluetoothDevice) {
        if (!lidOpenState || !AudioLeasePrefs.isFeatureEnabled(sharedPreferences) ||
            SystemClock.elapsedRealtime() >= passiveRecoveryDeadlineMs || CrossDevice.isAvailable) return
        val now = System.currentTimeMillis()
        lastLidAutoconnectAttemptElapsedMs = SystemClock.elapsedRealtime()
        lidAutoconnectA2dpConnectedAtMs = 0L
        // Connect only — do not resume whatever was paused during an earlier handover.
        MediaController.clearAutoPlayForPassiveConnect("lid_autoconnect")
        val policy = AudioLeasePrefs.policySnapshot(sharedPreferences,
            overrideReason = if (lidOpenState) null else "case_episode_inactive")
        LidAutoconnectDiagnostics.logEvent("connect_audio_attempt", mapOf("attempt" to "1", "source" to "offline_coordinator",
            "policyRevision" to policy.revision, "policyOrigin" to policy.origin,
            "requested" to policy.requestedEnabled, "effective" to policy.effectiveEnabled,
            "override" to policy.overrideReason))
        offlineAudioDriver.submit(io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Intent(
            passiveRecoveryDeadlineMs, savedDevice.address,
            io.automated.ventures.everypods.bluetooth.audio.AudioConnectionCoordinator.Trigger.PASSIVE,
            passiveRecoveryDeadlineMs, episodeId = passiveRecoveryDeadlineMs,
        ))
    }

    /** Permission-guarded A2DP connection state for lid diagnostics (lint-safe). */
    private fun lidA2dpConnectionStateOrNull(device: android.bluetooth.BluetoothDevice): Int? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                return null
            }
        }
        return try {
            bluetoothA2dpProxy?.getConnectionState(device)
        } catch (_: SecurityException) {
            null
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Part 3: when we would skip for a2dp_flux (other gates already passed), schedule
     * exactly one recheck after the remaining flux window (+50ms slack).
     */
    private fun scheduleFluxRecheck(fluxAgeMs: Long) {
        cancelPendingFluxRecheck()
        val delay = (A2DP_STATE_FLUX_WINDOW_MS - fluxAgeMs + 50L)
            .coerceIn(100L, A2DP_STATE_FLUX_WINDOW_MS)
        val deadline = passiveRecoveryDeadlineMs
        val runnable = Runnable {
            if (passiveRecoveryDeadlineMs == deadline) {
                pendingFluxRecheckRunnable = null
                try { runFluxRecheck() }
                finally { releaseCaseWakeIfIdle(deadline) }
            }
        }
        pendingFluxRecheckRunnable = runnable
        lidAutoconnectHandler.postDelayed(runnable, delay)
    }

    @SuppressLint("MissingPermission")
    private fun runFluxRecheck() {
        if (holdsAirPods()) {
            LidAutoconnectDiagnostics.logEvent("flux_recheck", mapOf("result" to "success_holds"))
            // Claim lease via the normal A2DP-connected path when it fires; avoid
            // double-claiming noisily here if a2dp_connected already claimed.
            return
        }
        val feature = AudioLeasePrefs.isFeatureEnabled(sharedPreferences)
        if (!feature) {
            LidAutoconnectDiagnostics.logEvent(
                "flux_recheck",
                mapOf("result" to "skip_feature_off"),
            )
            return
        }
        val shared = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
        if (shared && CrossDevice.isAvailable) {
            LidAutoconnectDiagnostics.logEvent(
                "flux_recheck",
                mapOf("result" to "skip_peer_holding"),
            )
            return
        }
        if (shared) {
            runLidAutoconnectAttempt()
            return
        }
        val holder = AudioLeasePrefs.isLeaseHolder(sharedPreferences)
        val everSet = AudioLeasePrefs.leaseEverSet(sharedPreferences)
        if (!AudioLeasePrefs.mayLidAutoGrab(
                shared, holder, everSet,
                peersSynchronized = CrossDevice.hasFreshPeerOwnershipSnapshot(),
                peerHolding = CrossDevice.isAvailable,
            )
        ) {
            LidAutoconnectDiagnostics.logEvent(
                "flux_recheck",
                mapOf("result" to "skip_not_lease_holder"),
            )
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now < peerDropCooldownUntilMs) {
            LidAutoconnectDiagnostics.logEvent(
                "flux_recheck",
                mapOf("result" to "skip_peer_drop_cooldown"),
            )
            return
        }
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        val savedDevice = bluetoothAdapter?.bondedDevices?.find { it.address == macAddress }
        if (savedDevice == null) {
            LidAutoconnectDiagnostics.logEvent(
                "flux_recheck",
                mapOf("result" to "skip_device_not_bonded"),
            )
            return
        }
        // Debounce choice: flux_recheck intentionally bypasses the debounce gate —
        // the original attempt was skipped (no connect stamped) so we must be allowed
        // to connect once the flux window clears. startLidConnectWithRetries stamps
        // lastLidAutoconnectAttemptElapsedMs for subsequent lid opens.
        LidAutoconnectDiagnostics.logEvent("flux_recheck", mapOf("result" to "retry_connect"))
        startLidConnectWithRetries(savedDevice)
    }

    private fun mayProactivelyConnect(): Boolean {
        val shared = CrossDevice.isEnabled && CrossDevice.configuredPeers.isNotEmpty()
        val a2dpOurs = isA2dpConnectedTo(macAddress)
        val flagOn = AudioLeasePrefs.isFeatureEnabled(sharedPreferences)
        val result = AudioLeasePrefs.mayProactivelyConnect(
            flagOn = flagOn,
            shared = shared,
            leaseHolder = AudioLeasePrefs.isLeaseHolder(sharedPreferences),
            leaseEverSet = AudioLeasePrefs.leaseEverSet(sharedPreferences),
            a2dpOurs = a2dpOurs,
            peersSynchronized = CrossDevice.hasFreshPeerOwnershipSnapshot(),
            peerHolding = CrossDevice.isAvailable,
        )
        Log.d(TAG, "<LogCollector:Conn> mayProactivelyConnect: isEnabled=${CrossDevice.isEnabled} configuredPeers=${CrossDevice.configuredPeers} shared=$shared a2dpOurs=$a2dpOurs flagOn=$flagOn lease=${AudioLeasePrefs.isLeaseHolder(sharedPreferences)} result=$result")
        return result
    }

    private fun requestSharedPassiveAcquisition(source: String, commandNumber: Int): Boolean {
        val enabled = AudioLeasePrefs.isFeatureEnabled(sharedPreferences)
        val now = SystemClock.elapsedRealtime()
        if (!lidOpenState || !enabled || now < peerDropCooldownUntilMs ||
            now < lidAutoconnectContentionUntilMs) return false
        val started = audioPeerGrantBridge.begin(passiveRecoveryDeadlineMs, commandNumber)
        LidAutoconnectDiagnostics.logEvent("passive_reservation", mapOf(
            "source" to source,
            "result" to if (started) "requested" else "not_ready",
        ))
        return started
    }

    /**
     * Always returns false — the courtesy veto mechanism has been removed.
     * Requester always wins: every takeover trigger is an explicit user action
     * (media-start or call), so the requester's intent is unambiguous and the
     * holder should always yield. Kept as a stub so any legacy call-sites (Windows
     * app, older peer builds) don't break at compile time.
     */
    fun courtesyDeniesTakeover(): Boolean = false
}

private fun Int.dpToPx(): Int {
    val density = Resources.getSystem().displayMetrics.density
    return (this * density).toInt()
}

fun getNextMode(currentMode: Int, configByte: Int, offmodeEnabled: Boolean): Int {
    val enabledModes = buildList {
        if ((configByte and 0x01) != 0 && offmodeEnabled) add(1)
        if ((configByte and 0x04) != 0) add(3)
        if ((configByte and 0x08) != 0) add(4)
        if ((configByte and 0x02) != 0) add(2)
    }
    Log.d(TAG, "currentMode: $currentMode, config: ${configByte.toString(2)}")

    if (enabledModes.isEmpty()) return currentMode

    val currentIndex = enabledModes.indexOf(currentMode)
    val nextIndex = if (currentIndex == -1) 0 else (currentIndex + 1) % enabledModes.size

    return enabledModes[nextIndex]
}

/** Configured EveryPods peers, and any phone or computer, can't be AirPods: no SDP lookup for them. */
@android.annotation.SuppressLint("MissingPermission")
private fun isNeverAirPods(device: BluetoothDevice): Boolean {
    if (CrossDevice.configuredPeers.any { it.equals(device.address, ignoreCase = true) }) return true
    val major = runCatching { device.bluetoothClass?.majorDeviceClass }.getOrNull() ?: return false
    return major == android.bluetooth.BluetoothClass.Device.Major.COMPUTER ||
        major == android.bluetooth.BluetoothClass.Device.Major.PHONE
}
