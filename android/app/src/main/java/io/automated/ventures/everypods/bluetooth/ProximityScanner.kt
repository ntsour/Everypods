/*
    EveryPods - AirPods liberated from Apple's ecosystem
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

package io.automated.ventures.everypods.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import io.automated.ventures.everypods.R
import android.content.Context
import android.content.SharedPreferences
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.edit
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

class ProximityScanner(private val context: Context) {

    enum class DeviceKind(val label: String) {
        AIRPODS("AirPods"),
        APPLE_FIND_MY("Find My"),
        APPLE_NEARBY("Apple BLE"),
        NAMED_AIRPODS("Named AirPods")
    }

    data class ProximityDevice(
        val id: String,
        val address: String,
        val name: String?,
        val kind: DeviceKind,
        val confidence: Int,
        val rssi: Int,
        val smoothedRssi: Float,
        val score: Int,
        val firstSeen: Long,
        val lastSeen: Long,
        val seenCount: Int,
        val model: String?,
        val hints: List<String>,
        val appleManufacturerHex: String?,
        val appleManufacturerPrefix: String?,
        val serviceUuids: List<String>,
        val txPower: Int?,
        val band: RoomBand,
        val trend: SignalTrend,
        val pathLossDb: Float?,
        val ownerScore: Int,
        val ownerLabel: String,
        /** Recognized by the AirPods' own key, so certainly ours. */
        val isVerifiedOwn: Boolean,
        /** Not heard for a few seconds: the reading says nothing about now. */
        val isLost: Boolean
    ) {
        val displayName: String
            get() = name ?: model ?: kind.label

        val proximityLabel: String
            get() = when (band) {
                RoomBand.RIGHT_HERE -> "Right here"
                RoomBand.SAME_ROOM -> "Same room"
                RoomBand.NEXT_ROOM -> "Nearby / next room"
                RoomBand.FARTHER -> "Farther"
                RoomBand.SEARCHING -> "Searching…"
            }

        val trendLabel: String
            get() = when (trend) {
                SignalTrend.CLOSER -> "Getting closer"
                SignalTrend.FARTHER -> "Getting farther"
                SignalTrend.STABLE -> "Hold still"
            }
    }

    enum class FeedbackMode { SOUND, VIBRATION }

    data class UiState(
        val isScanning: Boolean = false,
        val devices: List<ProximityDevice> = emptyList(),
        val focusedDevice: ProximityDevice? = null,
        val focusedId: String? = null,
        val hasOwnerFingerprint: Boolean = false,
        /** The AirPods' key is saved, so they are recognized without calibrating. */
        val hasOwnerKey: Boolean = false,
        val showOthers: Boolean = false,
        val isCalibrating: Boolean = false,
        val calibrationProgress: Float = 0f,
        val calibrationMessage: String? = null,
        val error: String? = null,
        val lastUpdated: Long = 0L,
        val feedbackMode: FeedbackMode = FeedbackMode.VIBRATION,
        val adjustment: Adjustment = Adjustment.NONE,
        val turn: TurnState = TurnState()
    )

    /** Fitting the zones to this phone and these AirPods. */
    enum class Adjustment { NONE, MEASURING, DONE, TOO_WEAK, TOO_FEW }

    data class TurnState(
        val phase: Phase = Phase.IDLE,
        val progress: Float = 0f,
        /** Degrees clockwise from where the phone points now to the strongest direction. */
        val relativeBearing: Float? = null
    ) {
        enum class Phase { IDLE, TURNING, FOUND, UNCLEAR }
    }

    private data class Classification(
        val kind: DeviceKind,
        val confidence: Int,
        val model: String?,
        val hints: List<String>
    )

    private data class MutableDevice(
        val id: String,
        val address: String,
        var name: String?,
        var kind: DeviceKind,
        var confidence: Int,
        var rssi: Int,
        var smoothedRssi: Float,
        val firstSeen: Long,
        var lastSeen: Long,
        var seenCount: Int,
        var model: String?,
        var hints: List<String>,
        var appleManufacturerHex: String?,
        var appleManufacturerPrefix: String?,
        var serviceUuids: List<String>,
        var txPower: Int?,
        val isVerifiedOwn: Boolean,
        /** When the newest report was received over the air (elapsed realtime). */
        var observedAtMs: Long,
        /** The same, counting readings shared by our other signal in the same place. */
        var lastReadingAtMs: Long,
        val signalTracker: DeviceSignalTracker,
        var band: RoomBand = RoomBand.SEARCHING,
        var trend: SignalTrend = SignalTrend.STABLE,
        var pathLossDb: Float? = null,
        var score: Int = 0
    ) {
        fun applySignal(rawRssi: Int, txPowerAt: Int?, nowMs: Long) {
            lastReadingAtMs = maxOf(lastReadingAtMs, nowMs)
            val snap = signalTracker.push(rawRssi, txPowerAt, nowMs)
            smoothedRssi = snap.smoothedRssi
            band = snap.band
            trend = snap.trend
            pathLossDb = snap.pathLossDb
            score = snap.score
        }

        fun snapshot(ownerFingerprint: OwnerFingerprint?, minLostAfterMs: Long): ProximityDevice {
            val lostAfterMs = maxOf(signalTracker.lostAfterMs(), minLostAfterMs)
            val isLost = SystemClock.elapsedRealtime() - lastReadingAtMs > lostAfterMs
            val ownerScore = if (isVerifiedOwn) 100 else ownerFingerprint?.matchScore(
                kind = kind,
                name = name,
                model = model,
                appleManufacturerPrefix = appleManufacturerPrefix,
                serviceUuids = serviceUuids
            ) ?: 0
            return ProximityDevice(
                id = id,
                address = address,
                name = name,
                kind = kind,
                confidence = confidence,
                rssi = rssi,
                smoothedRssi = smoothedRssi,
                score = if (isLost) 0 else score,
                firstSeen = firstSeen,
                lastSeen = lastSeen,
                seenCount = seenCount,
                model = model,
                hints = hints,
                appleManufacturerHex = appleManufacturerHex,
                appleManufacturerPrefix = appleManufacturerPrefix,
                serviceUuids = serviceUuids,
                txPower = txPower,
                band = if (isLost) RoomBand.SEARCHING else band,
                trend = if (isLost) SignalTrend.STABLE else trend,
                pathLossDb = pathLossDb,
                ownerScore = ownerScore,
                ownerLabel = ownerLabel(ownerScore),
                isVerifiedOwn = isVerifiedOwn,
                isLost = isLost
            )
        }
    }

    private data class OwnerFingerprint(
        val kind: DeviceKind,
        val name: String?,
        val model: String?,
        val appleManufacturerPrefixes: Set<String>,
        val serviceUuids: Set<String>
    ) {
        fun matchScore(
            kind: DeviceKind,
            name: String?,
            model: String?,
            appleManufacturerPrefix: String?,
            serviceUuids: List<String>
        ): Int {
            var score = 0
            if (this.kind == kind) score += 28
            if (this.model != null && this.model == model) score += 24
            if (this.name != null && this.name == name) score += 12
            if (appleManufacturerPrefix != null && appleManufacturerPrefix in appleManufacturerPrefixes) {
                score += 34
            }
            if (serviceUuids.any { it in this.serviceUuids }) score += 14
            return score.coerceIn(0, 100)
        }
    }

    private data class CalibrationSample(
        val id: String,
        var kind: DeviceKind,
        var name: String?,
        var model: String?,
        var maxScore: Int,
        var maxConfidence: Int,
        var seenCount: Int,
        val appleManufacturerPrefixes: MutableSet<String>,
        val serviceUuids: MutableSet<String>
    ) {
        fun rankingScore(): Int {
            val airPodsBonus = if (kind == DeviceKind.AIRPODS || kind == DeviceKind.NAMED_AIRPODS) 45 else 0
            return maxScore + maxConfidence + airPodsBonus + (seenCount * 2).coerceAtMost(80)
        }
    }

    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val devices = linkedMapOf<String, MutableDevice>()
    private val sharedPreferences = context.getSharedPreferences("proximity_finder", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private var scanner: BluetoothLeScanner? = null
    private var callback: ScanCallback? = null
    private var batchCallback: ScanCallback? = null
    private var scanStartedAtMs = 0L
    private var lastLiveAirPodsAtMs = 0L
    private var lastBatchAttemptAtMs = 0L
    private var lastBatchFlushAtMs = 0L
    /** The signal the user chose; null to follow our AirPods automatically. */
    private var focusedId: String? = null
    /** The signal of our AirPods followed automatically. */
    private var followedOwnId: String? = null
    private var showOthers = false
    private val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var identity: AirPodsIdentity? = loadIdentity()
    /** The key arrives when the AirPods connect, which can happen with the finder open. */
    private val keyListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == KEY_PREF) handler.post(::reloadIdentity)
    }
    private var ownerFingerprint: OwnerFingerprint? = loadOwnerFingerprint()
    private var offsetDb: Float = sharedPreferences.getFloat(PREF_OFFSET, 0f)
    private var adjustment =
        if (sharedPreferences.contains(PREF_OFFSET)) Adjustment.DONE else Adjustment.NONE
    private var adjustmentStartedAtMs = 0L
    private val adjustmentReadings = mutableListOf<Int>()
    private val turnScan = TurnScan()
    private var turnPhase = TurnState.Phase.IDLE
    private var turnEndsAtMs = 0L
    private val heading = HeadingSensor(context) { if (turnPhase == TurnState.Phase.FOUND) publish() }
    private var calibrationEndsAt: Long = 0L
    private val calibrationSamples = linkedMapOf<String, CalibrationSample>()

    // Feedback mode persisted in prefs
    private var feedbackMode: FeedbackMode = loadFeedbackMode()

    // Pre-built 80ms 1kHz beep buffer for AudioTrack
    private val beepBuffer: ShortArray by lazy { buildBeepBuffer(durationMs = 80) }

    // Vibrator for haptic feedback
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    private var lastPulseAt: Long = 0L

    private val cleanupRunnable = object : Runnable {
        override fun run() {
            cleanup()
            finishCalibrationIfNeeded()
            pollBatchScan()
            finishAdjustmentIfNeeded()
            finishTurnIfNeeded()
            publish()
            handler.postDelayed(this, CLEANUP_INTERVAL_MS)
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (_state.value.isScanning) return

        try {
            val bluetoothManager = context.getSystemService(BluetoothManager::class.java)
            val adapter = bluetoothManager?.adapter

            if (adapter == null) {
                publish(error = context.getString(R.string.bluetooth_unavailable))
                return
            }

            if (!adapter.isEnabled) {
                publish(error = context.getString(R.string.bluetooth_disabled))
                return
            }

            scanner = adapter.bluetoothLeScanner
            if (scanner == null) {
                publish(error = context.getString(R.string.bluetooth_scan_unavailable))
                return
            }

            val scanSettings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
                .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
                .setReportDelay(0L)
                .build()

            callback = object : ScanCallback() {
                override fun onScanResult(callbackType: Int, result: ScanResult) {
                    if (isAirPodsAdvert(result)) lastLiveAirPodsAtMs = SystemClock.elapsedRealtime()
                    if (process(result)) publish(error = null)
                }

                override fun onScanFailed(errorCode: Int) {
                    publish(error = context.getString(R.string.bluetooth_scan_failed, errorCode), isScanning = false)
                }
            }

            reloadIdentity()
            settings.registerOnSharedPreferenceChangeListener(keyListener)
            scanStartedAtMs = SystemClock.elapsedRealtime()
            lastLiveAirPodsAtMs = 0L
            scanner?.startScan(null, scanSettings, callback)
            handler.removeCallbacks(cleanupRunnable)
            handler.postDelayed(cleanupRunnable, CLEANUP_INTERVAL_MS)
            publish(isScanning = true, error = null)
        } catch (securityException: SecurityException) {
            Log.e(TAG, "Missing Bluetooth scan permission", securityException)
            publish(error = context.getString(R.string.bluetooth_scan_permission), isScanning = false)
        } catch (throwable: Throwable) {
            Log.e(TAG, "Unable to start proximity scanner", throwable)
            publish(error = context.getString(R.string.bluetooth_scan_start_failed), isScanning = false)
        }
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        try {
            callback?.let { scanner?.stopScan(it) }
        } catch (throwable: Throwable) {
            Log.e(TAG, "Unable to stop proximity scanner", throwable)
        } finally {
            stopBatchScan()
            stopTurn()
            if (adjustment == Adjustment.MEASURING) cancelAdjustment()
            settings.unregisterOnSharedPreferenceChangeListener(keyListener)
            callback = null
            scanner = null
            handler.removeCallbacks(cleanupRunnable)
            publish(isScanning = false)
        }
    }

    /**
     * HyperOS never delivers AirPods adverts to a live scan, only to a batched one (see
     * BLEManager.startBatchScan). When the live scan hears no AirPods, run a batched scan
     * too and pull its results often enough to follow someone walking.
     */
    @SuppressLint("MissingPermission")
    private fun pollBatchScan() {
        val bleScanner = scanner ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - maxOf(scanStartedAtMs, lastLiveAirPodsAtMs) < LIVE_SILENCE_MS) return
        batchCallback?.let {
            if (now - lastBatchFlushAtMs >= BATCH_FLUSH_INTERVAL_MS) {
                lastBatchFlushAtMs = now
                runCatching { bleScanner.flushPendingScanResults(it) }
            }
            return
        }
        // Android refuses more than 5 scan starts in 30 s, so don't retry a refused one sooner.
        if (lastBatchAttemptAtMs > 0L && now - lastBatchAttemptAtMs < BATCH_RETRY_MS) return
        lastBatchAttemptAtMs = now
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return
        val batch = object : ScanCallback() {
            override fun onBatchScanResults(results: List<ScanResult>) {
                if (batchCallback !== this) return
                // The live scan works after all: these are copies of what it delivered.
                if (lastLiveAirPodsAtMs > 0L &&
                    SystemClock.elapsedRealtime() - lastLiveAirPodsAtMs < LIVE_SILENCE_MS) return
                val changed = results.sortedBy { it.timestampNanos }.count(::process) > 0
                if (changed) publish(error = null)
            }

            override fun onScanFailed(errorCode: Int) {
                Log.w(TAG, "Batched scan failed: $errorCode")
                if (batchCallback === this) batchCallback = null
            }
        }
        runCatching {
            if (!adapter.isOffloadedScanBatchingSupported) return
            val filter = ScanFilter.Builder()
                .setManufacturerData(APPLE_COMPANY_ID, byteArrayOf(0x07, 0x19), byteArrayOf(-1, -1))
                .build()
            val batchSettings = ScanSettings.Builder()
                .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
                .setReportDelay(BATCH_REPORT_DELAY_MS)
                .build()
            batchCallback = batch
            bleScanner.startScan(listOf(filter), batchSettings, batch)
        }.onFailure {
            Log.w(TAG, "Batched scan could not start", it)
            batchCallback = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBatchScan() {
        val batch = batchCallback ?: return
        batchCallback = null
        runCatching { scanner?.stopScan(batch) }
    }

    private fun isAirPodsAdvert(result: ScanResult): Boolean =
        result.scanRecord?.getManufacturerSpecificData(APPLE_COMPANY_ID)
            ?.let { it.size > 1 && it[0].toInt() == 0x07 && it[1].toInt() == 0x19 } == true

    private fun loadIdentity(): AirPodsIdentity? =
        AirPodsIdentity.fromStoredKey(settings.getString(KEY_PREF, null))

    private fun reloadIdentity() {
        identity = loadIdentity()
        if (identity != null) cancelCalibration()
        // Drop signals whose ownership changed; their next advert lists them again correctly.
        devices.values.removeAll { it.isVerifiedOwn != (identity?.matches(it.address) == true) }
        publish()
    }

    private fun minLostAfterMs(): Long {
        val batchIsSource = batchCallback != null &&
            SystemClock.elapsedRealtime() - lastLiveAirPodsAtMs > LIVE_SILENCE_MS
        return if (batchIsSource) LOST_AFTER_BATCH_MS else 0L
    }

    /** See [ProximityTargeting.areTogether]. */
    private fun shareReading(fromId: String, rssi: Int, observedAtMs: Long) {
        devices.values.forEach { other ->
            if (other.isVerifiedOwn && other.id != fromId && observedAtMs >= other.lastReadingAtMs &&
                ProximityTargeting.areTogether(rssi.toFloat(), other.smoothedRssi)) {
                other.applySignal(rssi, other.txPower, observedAtMs)
            }
        }
    }

    /** A reading of the signal being followed, for a measurement in progress. */
    private fun recordFollowedReading(rssi: Int, observedAtMs: Long) {
        if (adjustment == Adjustment.MEASURING && observedAtMs >= adjustmentStartedAtMs) {
            adjustmentReadings += rssi
        }
        if (turnPhase == TurnState.Phase.TURNING) {
            heading.at(observedAtMs)?.let { turnScan.add(it, rssi) }
        }
    }

    /** Learn how strongly this phone hears the AirPods when they are right beside it. */
    fun startAdjustment() {
        if (!_state.value.isScanning) start()
        adjustmentReadings.clear()
        adjustmentStartedAtMs = SystemClock.elapsedRealtime()
        adjustment = Adjustment.MEASURING
        publish()
    }

    fun resetAdjustment() {
        sharedPreferences.edit { remove(PREF_OFFSET) }
        applyOffset(0f)
        adjustment = Adjustment.NONE
        publish()
    }

    private fun cancelAdjustment() {
        adjustment = if (sharedPreferences.contains(PREF_OFFSET)) Adjustment.DONE else Adjustment.NONE
    }

    private fun finishAdjustmentIfNeeded() {
        if (adjustment != Adjustment.MEASURING) return
        val elapsed = SystemClock.elapsedRealtime() - adjustmentStartedAtMs
        val enough = adjustmentReadings.size >= ADJUST_MIN_READINGS
        // As long as it takes: some phones hear the AirPods only every 2 to 3 seconds.
        if (elapsed < ADJUST_MIN_MS || (!enough && elapsed < ADJUST_TIMEOUT_MS)) return
        val beside = DeviceSignalTracker.medianOf(adjustmentReadings)
        if (beside == null || !enough) {
            adjustment = Adjustment.TOO_FEW
            return
        }
        if (beside < ADJUST_MIN_RSSI) {
            adjustment = Adjustment.TOO_WEAK
            return
        }
        val offset = ProximityBands.offsetFrom(beside)
        sharedPreferences.edit { putFloat(PREF_OFFSET, offset) }
        applyOffset(offset)
        adjustment = Adjustment.DONE
    }

    private fun applyOffset(offset: Float) {
        offsetDb = offset
        devices.values.forEach { it.signalTracker.offsetDb = offset }
    }

    val canTurn: Boolean get() = heading.isAvailable

    /** The user turns on the spot; their body weakens the signal when it is behind them. */
    fun startTurn() {
        if (!_state.value.isScanning) start()
        turnScan.clear()
        heading.start()
        turnPhase = TurnState.Phase.TURNING
        turnEndsAtMs = SystemClock.elapsedRealtime() + TURN_TIMEOUT_MS
        publish()
    }

    fun cancelTurn() {
        stopTurn()
        publish()
    }

    private fun stopTurn() {
        heading.stop()
        turnScan.clear()
        turnPhase = TurnState.Phase.IDLE
    }

    private fun finishTurnIfNeeded() {
        if (turnPhase != TurnState.Phase.TURNING) return
        if (turnScan.progress < 1f && SystemClock.elapsedRealtime() < turnEndsAtMs) return
        if (turnScan.progress >= 1f && turnScan.result() != null) {
            turnPhase = TurnState.Phase.FOUND // the heading stays on, to keep the arrow right
        } else {
            turnPhase = TurnState.Phase.UNCLEAR
            heading.stop()
        }
    }

    /** Also list the AirPods that aren't ours, to choose one by hand. */
    fun setShowOthers(show: Boolean) {
        showOthers = show
        if (!show) focusedId = null
        publish()
    }

    /** Without the AirPods' key: follow this signal and remember what it looks like. */
    fun chooseAsMine(deviceId: String) {
        val device = devices[deviceId] ?: return
        ownerFingerprint = OwnerFingerprint(
            kind = device.kind,
            name = device.name,
            model = device.model,
            appleManufacturerPrefixes = setOfNotNull(device.appleManufacturerPrefix),
            serviceUuids = device.serviceUuids.toSet()
        ).also(::saveOwnerFingerprint)
        focusedId = deviceId
        showOthers = false
        publish()
    }

    fun setFeedbackMode(mode: FeedbackMode) {
        feedbackMode = mode
        sharedPreferences.edit { putString(PREF_FEEDBACK_MODE, mode.name) }
        publish()
    }

    fun clear() {
        devices.clear()
        focusedId = null
        followedOwnId = null
        publish()
    }

    fun focus(deviceId: String?) {
        focusedId = deviceId
        publish()
    }

    fun focusStrongest() {
        // Following our own AirPods is automatic, and keeps up when their address changes.
        focusedId = if (devices.values.any { it.isVerifiedOwn }) null else _state.value.devices
            .maxWithOrNull(compareBy<ProximityDevice> { it.ownerScore }.thenBy { it.score }.thenBy { it.confidence })
            ?.id
        publish()
    }

    fun startCalibration() {
        if (!_state.value.isScanning) start()
        calibrationSamples.clear()
        calibrationEndsAt = System.currentTimeMillis() + CALIBRATION_DURATION_MS
        publish(error = null)
    }

    fun cancelCalibration() {
        calibrationEndsAt = 0L
        calibrationSamples.clear()
        publish()
    }

    fun clearOwnerFingerprint() {
        ownerFingerprint = null
        sharedPreferences.edit {
            remove(PREF_KIND)
            remove(PREF_NAME)
            remove(PREF_MODEL)
            remove(PREF_PREFIXES)
            remove(PREF_SERVICE_UUIDS)
        }
        publish()
    }

    /** Returns whether the result was used; the caller publishes. */
    @SuppressLint("MissingPermission")
    private fun process(result: ScanResult): Boolean {
        val scanRecord = result.scanRecord ?: return false
        val appleData = scanRecord.getManufacturerSpecificData(APPLE_COMPANY_ID)
        val serviceUuids = serviceUuids(scanRecord.serviceUuids, scanRecord.serviceData?.keys)
        val name = scanRecord.deviceName ?: runCatching { result.device.name }.getOrNull()
        val classification = classify(name, appleData, serviceUuids) ?: return false

        // Batched results arrive seconds late, so use the time each one was heard.
        val observedAt = result.timestampNanos / 1_000_000L
        val ageMs = (SystemClock.elapsedRealtime() - observedAt).coerceAtLeast(0L)
        if (ageMs > STALE_AFTER_MS) return false
        val now = System.currentTimeMillis() - ageMs
        val address = result.device.address ?: "unknown"
        val manufacturerHex = appleData?.toHexString()
        val manufacturerPrefix = appleData?.manufacturerPrefix()
        // The key covers the address, not the content, so one check per address is enough.
        val isOwn = devices.values.firstOrNull { it.address == address }?.isVerifiedOwn
            ?: (identity?.matches(address) == true)
        // iPhones, Macs and watches: never AirPods, unless the key says so.
        if (classification.kind == DeviceKind.APPLE_NEARBY && !isOwn) return false
        val id = stableId(address, classification.kind, isOwn)
        val txPower = ProximityBands.validTxPower(result.txPower)

        val existing = devices[id]
        if (existing != null && observedAt <= existing.observedAtMs) return false
        if (existing == null) {
            devices[id] = MutableDevice(
                id = id,
                address = address,
                name = name,
                kind = classification.kind,
                confidence = classification.confidence,
                rssi = result.rssi,
                smoothedRssi = result.rssi.toFloat(),
                firstSeen = now,
                lastSeen = now,
                seenCount = 1,
                model = classification.model,
                hints = classification.hints,
                appleManufacturerHex = manufacturerHex,
                appleManufacturerPrefix = manufacturerPrefix,
                serviceUuids = serviceUuids,
                txPower = txPower,
                isVerifiedOwn = isOwn,
                observedAtMs = observedAt,
                lastReadingAtMs = observedAt,
                signalTracker = DeviceSignalTracker(offsetDb)
            )
            devices[id]!!.applySignal(result.rssi, txPower, observedAt)
        } else {
            existing.name = name ?: existing.name
            existing.kind = classification.kind
            existing.confidence = classification.confidence
            existing.rssi = result.rssi
            existing.applySignal(result.rssi, existing.txPower, observedAt)
            existing.lastSeen = now
            existing.observedAtMs = observedAt
            existing.seenCount += 1
            existing.model = classification.model ?: existing.model
            existing.hints = classification.hints
            existing.appleManufacturerHex = manufacturerHex ?: existing.appleManufacturerHex
            existing.appleManufacturerPrefix = manufacturerPrefix ?: existing.appleManufacturerPrefix
            existing.serviceUuids = serviceUuids.ifEmpty { existing.serviceUuids }
            existing.txPower = txPower ?: existing.txPower
        }

        if (isOwn) LastHeard.heard(context)
        val followed = _state.value.focusedDevice
        if (id == followed?.id || (isOwn && followed?.isVerifiedOwn == true &&
                ProximityTargeting.areTogether(result.rssi.toFloat(), followed.smoothedRssi))) {
            recordFollowedReading(result.rssi, observedAt)
        }
        if (isOwn) shareReading(id, result.rssi, observedAt)
        devices[id]?.snapshot(ownerFingerprint, minLostAfterMs())?.let(::recordCalibrationSample)
        return true
    }

    private fun cleanup() {
        val cutoff = System.currentTimeMillis() - STALE_AFTER_MS
        val removedFocused = devices[focusedId]?.lastSeen?.let { it < cutoff } == true
        devices.entries.removeAll { it.value.lastSeen < cutoff }
        if (removedFocused) focusedId = null
    }

    private fun publish(
        error: String? = _state.value.error,
        isScanning: Boolean = _state.value.isScanning
    ) {
        finishCalibrationIfNeeded()
        val now = System.currentTimeMillis()
        val isCalibrating = calibrationEndsAt > now
        val calibrationProgress = if (isCalibrating) {
            1f - ((calibrationEndsAt - now).toFloat() / CALIBRATION_DURATION_MS.toFloat())
        } else {
            0f
        }

        val allSnapshots = devices.values
            .map { it.snapshot(ownerFingerprint, minLostAfterMs()) }
            .sortedWith(
                compareByDescending<ProximityDevice> { it.id == focusedId }
                    .thenByDescending { it.ownerScore }
                    .thenByDescending { it.score }
                    .thenByDescending { it.confidence }
                    .thenByDescending { it.lastSeen }
            )

        val bestOwnerMatch = allSnapshots
            .filter { it.ownerScore >= 45 }
            .maxWithOrNull(compareBy<ProximityDevice> { it.ownerScore }.thenBy { it.score }.thenBy { it.confidence })

        followedOwnId = ProximityTargeting.chooseOwn(
            own = allSnapshots.filter { it.isVerifiedOwn }
                .map { ProximityTargeting.Candidate(it.id, it.score, it.lastSeen) },
            current = followedOwnId,
            now = now
        )

        // Once we know which AirPods are ours, never follow someone else's in their place:
        // no signal is the honest answer.
        val focused = focusedId?.let { id -> allSnapshots.firstOrNull { it.id == id } }
            ?: when {
                identity != null -> allSnapshots.firstOrNull { it.id == followedOwnId }
                ownerFingerprint != null -> bestOwnerMatch
                else -> allSnapshots.maxWithOrNull(compareBy<ProximityDevice> { it.score }.thenBy { it.confidence })
            }

        // During calibration: show all. After calibration with saved fingerprint: show only matches.
        // Without a key or fingerprint: show all AirPods so the user can choose theirs.
        val visibleDevices = when {
            isCalibrating || showOthers -> allSnapshots
            identity != null -> allSnapshots.filter { it.isVerifiedOwn }
            ownerFingerprint != null -> allSnapshots.filter { it.ownerScore >= 45 }
            else -> allSnapshots
        }.let { visible ->
            // One entry for our pair, unless its signals come from different places.
            val own = allSnapshots.firstOrNull { it.id == followedOwnId } ?: return@let visible
            visible.filter {
                it.id == own.id || !it.isVerifiedOwn ||
                    !(it.isLost || ProximityTargeting.areTogether(it.smoothedRssi, own.smoothedRssi))
            }
        }

        // Pulse whenever the signal is heard, slowest when far: that is when it helps most.
        val focusedBand = focused?.band ?: RoomBand.SEARCHING
        val focusedScore = focused?.score ?: 0
        if (isScanning && focused != null && focusedBand != RoomBand.SEARCHING) {
            val interval = pulseInterval(focusedBand)
            if (now - lastPulseAt >= interval) {
                lastPulseAt = now
                when (feedbackMode) {
                    FeedbackMode.SOUND -> playSpeakerBeep()
                    FeedbackMode.VIBRATION -> playVibration(focusedScore)
                }
            }
        }

        _state.value = UiState(
            isScanning = isScanning,
            devices = visibleDevices,
            focusedDevice = focused,
            focusedId = focusedId,
            hasOwnerFingerprint = ownerFingerprint != null,
            hasOwnerKey = identity != null,
            showOthers = showOthers,
            isCalibrating = isCalibrating,
            calibrationProgress = calibrationProgress,
            calibrationMessage = calibrationMessage(isCalibrating),
            error = error,
            lastUpdated = now,
            feedbackMode = feedbackMode,
            adjustment = adjustment,
            turn = TurnState(
                phase = turnPhase,
                progress = turnScan.progress,
                relativeBearing = turnScan.result()?.takeIf { turnPhase == TurnState.Phase.FOUND }
                    ?.let { best -> heading.current?.let { TurnScan.relative(best, it) } }
            )
        )
    }

    private fun pulseInterval(band: RoomBand): Long = ProximityBands.pulseIntervalMs(band)

    /** Play a short beep exclusively through the built-in earpiece/speaker. */
    private fun playSpeakerBeep() {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            // Find the built-in speaker device explicitly
            val speakerDevice = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
                it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }
            val sampleRate = 44_100
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(maxOf(minBuf, beepBuffer.size * 2))
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            // Pin to built-in speaker — bypasses Bluetooth routing entirely
            if (speakerDevice != null) track.setPreferredDevice(speakerDevice)
            track.write(beepBuffer, 0, beepBuffer.size)
            track.play()
            // Release after playback completes (~80ms)
            handler.postDelayed({
                runCatching { track.stop(); track.release() }
            }, 200)
        }
    }

    /** Vibrate with a pattern that encodes proximity (shorter gap = closer). */
    private fun playVibration(score: Int) {
        runCatching {
            val durationMs = when {
                score >= 85 -> 80L
                score >= 65 -> 60L
                else -> 40L
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator?.vibrate(
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator?.vibrate(durationMs)
            }
        }
    }

    private fun loadFeedbackMode(): FeedbackMode {
        val name = sharedPreferences.getString(PREF_FEEDBACK_MODE, null) ?: return FeedbackMode.VIBRATION
        return runCatching { FeedbackMode.valueOf(name) }.getOrDefault(FeedbackMode.VIBRATION)
    }

    /** 80ms 1kHz sine wave at 90% amplitude. */
    private fun buildBeepBuffer(durationMs: Int): ShortArray {
        val sampleRate = 44_100
        val samples = (sampleRate * durationMs / 1000)
        val buf = ShortArray(samples)
        val freq = 1000.0
        for (i in buf.indices) {
            buf[i] = (sin(2.0 * PI * freq * i / sampleRate) * Short.MAX_VALUE * 0.9).toInt().toShort()
        }
        return buf
    }

    private fun recordCalibrationSample(device: ProximityDevice) {
        if (calibrationEndsAt <= System.currentTimeMillis()) return

        val sample = calibrationSamples.getOrPut(device.id) {
            CalibrationSample(
                id = device.id,
                kind = device.kind,
                name = device.name,
                model = device.model,
                maxScore = device.score,
                maxConfidence = device.confidence,
                seenCount = 0,
                appleManufacturerPrefixes = mutableSetOf(),
                serviceUuids = mutableSetOf()
            )
        }

        sample.kind = device.kind
        sample.name = device.name ?: sample.name
        sample.model = device.model ?: sample.model
        sample.maxScore = maxOf(sample.maxScore, device.score)
        sample.maxConfidence = maxOf(sample.maxConfidence, device.confidence)
        sample.seenCount += 1
        device.appleManufacturerPrefix?.let { sample.appleManufacturerPrefixes.add(it) }
        device.serviceUuids.forEach { sample.serviceUuids.add(it) }
    }

    private fun finishCalibrationIfNeeded() {
        if (calibrationEndsAt == 0L || calibrationEndsAt > System.currentTimeMillis()) return

        val bestSample = calibrationSamples.values.maxByOrNull { it.rankingScore() }
        if (bestSample != null) {
            ownerFingerprint = OwnerFingerprint(
                kind = bestSample.kind,
                name = bestSample.name,
                model = bestSample.model,
                appleManufacturerPrefixes = bestSample.appleManufacturerPrefixes,
                serviceUuids = bestSample.serviceUuids
            )
            saveOwnerFingerprint(ownerFingerprint!!)
            focusedId = bestSample.id
        }

        calibrationEndsAt = 0L
        calibrationSamples.clear()
    }

    private fun calibrationMessage(isCalibrating: Boolean): String? {
        if (isCalibrating) {
            val secondsLeft = ((calibrationEndsAt - System.currentTimeMillis()) / 1000L).coerceAtLeast(1L)
            return context.getString(R.string.calibration_wait, secondsLeft)
        }

        return if (ownerFingerprint != null) {
            context.getString(R.string.calibration_saved)
        } else {
            null
        }
    }

    private fun classify(
        name: String?,
        appleData: ByteArray?,
        serviceUuids: List<String>
    ): Classification? {
        val lowerName = name?.lowercase()
        val nameLooksLikeAirPods = lowerName?.contains("airpods") == true
        val hasFindMyService = serviceUuids.any { uuid ->
            uuid.contains("fd44", ignoreCase = true) || uuid.contains("feaa", ignoreCase = true)
        }

        if (appleData != null) {
            val first = appleData.getOrNull(0)?.toInt()?.and(0xFF)
            val second = appleData.getOrNull(1)?.toInt()?.and(0xFF)

            if (first == 0x07 && second == 0x19) {
                val model = parseAirPodsModel(appleData)
                val hints = buildList {
                    add("AirPods proximity")
                    if (model != null) add(model)
                    if (nameLooksLikeAirPods) add("Bluetooth name")
                }
                return Classification(
                    kind = DeviceKind.AIRPODS,
                    confidence = 100,
                    model = model,
                    hints = hints
                )
            }

            if (first == 0x12) {
                return Classification(
                    kind = DeviceKind.APPLE_FIND_MY,
                    confidence = if (second == 0x19) 92 else 78,
                    model = if (nameLooksLikeAirPods) "AirPods" else null,
                    hints = listOf("Apple Find My beacon")
                )
            }

            if (nameLooksLikeAirPods) {
                return Classification(
                    kind = DeviceKind.NAMED_AIRPODS,
                    confidence = 88,
                    model = "AirPods",
                    hints = listOf("Bluetooth name", "Apple advertisement")
                )
            }

            return Classification(
                kind = DeviceKind.APPLE_NEARBY,
                confidence = 42,
                model = null,
                hints = listOf("Apple advertisement")
            )
        }

        if (hasFindMyService) {
            return Classification(
                kind = DeviceKind.APPLE_FIND_MY,
                confidence = 72,
                model = if (nameLooksLikeAirPods) "AirPods" else null,
                hints = listOf("Find My service UUID")
            )
        }

        if (nameLooksLikeAirPods) {
            return Classification(
                kind = DeviceKind.NAMED_AIRPODS,
                confidence = 65,
                model = "AirPods",
                hints = listOf("Bluetooth name")
            )
        }

        return null
    }

    private fun parseAirPodsModel(data: ByteArray): String? {
        if (data.size < 5) return null
        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        return modelNames[modelId] ?: "AirPods model 0x${modelId.toString(16).uppercase()}"
    }

    /** Not the advert's content: it changes with the battery and the lid. */
    private fun stableId(address: String, kind: DeviceKind, isOwn: Boolean): String =
        if (isOwn) "$address-own" else "$address-${kind.name}"

    private fun serviceUuids(
        advertisedUuids: List<ParcelUuid>?,
        serviceDataUuids: Set<ParcelUuid>?
    ): List<String> {
        return ((advertisedUuids ?: emptyList()) + (serviceDataUuids ?: emptySet()))
            .map { it.uuid.toString() }
            .distinct()
    }

    private fun ByteArray.toHexString(): String {
        return joinToString(" ") { "%02X".format(it) }
    }

    private fun ByteArray.manufacturerPrefix(): String {
        return take(8).joinToString("") { "%02X".format(it) }
    }

    private fun loadOwnerFingerprint(): OwnerFingerprint? {
        val kind = sharedPreferences.getString(PREF_KIND, null)?.let {
            runCatching { DeviceKind.valueOf(it) }.getOrNull()
        } ?: return null

        return OwnerFingerprint(
            kind = kind,
            name = sharedPreferences.getString(PREF_NAME, null),
            model = sharedPreferences.getString(PREF_MODEL, null),
            appleManufacturerPrefixes = sharedPreferences.getStringSet(PREF_PREFIXES, emptySet()) ?: emptySet(),
            serviceUuids = sharedPreferences.getStringSet(PREF_SERVICE_UUIDS, emptySet()) ?: emptySet()
        )
    }

    private fun saveOwnerFingerprint(fingerprint: OwnerFingerprint) {
        sharedPreferences.edit {
            putString(PREF_KIND, fingerprint.kind.name)
            putString(PREF_NAME, fingerprint.name)
            putString(PREF_MODEL, fingerprint.model)
            putStringSet(PREF_PREFIXES, fingerprint.appleManufacturerPrefixes)
            putStringSet(PREF_SERVICE_UUIDS, fingerprint.serviceUuids)
        }
    }

    companion object {
        private const val TAG = "AirPodsProximity"
        private const val APPLE_COMPANY_ID = 0x004C
        private const val CLEANUP_INTERVAL_MS = 1000L
        private const val STALE_AFTER_MS = 12_000L
        /** Live silence after which AirPods are also looked for with a batched scan. */
        private const val LIVE_SILENCE_MS = 4_000L
        private const val BATCH_REPORT_DELAY_MS = 1_000L
        private const val BATCH_FLUSH_INTERVAL_MS = 2_000L
        private const val BATCH_RETRY_MS = 30_000L
        /** Where the service saves the key the AirPods gave this phone. */
        private val KEY_PREF = AACPManager.Companion.ProximityKeyType.IRK.name
        private const val RSSI_SMOOTHING = 0.72f
        private const val CALIBRATION_DURATION_MS = 20_000L
        private const val PREF_KIND = "owner.kind"
        private const val PREF_NAME = "owner.name"
        private const val PREF_MODEL = "owner.model"
        private const val PREF_PREFIXES = "owner.prefixes"
        private const val PREF_SERVICE_UUIDS = "owner.service_uuids"
        private const val PREF_FEEDBACK_MODE = "feedback.mode"
        private const val PREF_OFFSET = "zones.offset_db"
        /** Batched results can arrive ~5.5 s apart. */
        private const val LOST_AFTER_BATCH_MS = 8_000L
        private const val ADJUST_MIN_MS = 5_000L
        private const val ADJUST_TIMEOUT_MS = 40_000L
        private const val ADJUST_MIN_READINGS = 5
        /** Weaker than this isn't "beside the phone". */
        private const val ADJUST_MIN_RSSI = -65f
        private const val TURN_TIMEOUT_MS = 90_000L

        private val modelNames = mapOf(
            0x0E20 to "AirPods Pro",
            0x1420 to "AirPods Pro 2",
            0x2420 to "AirPods Pro 2 (USB-C)",
            0x3F20 to "AirPods Pro 3",
            0x0220 to "AirPods 1",
            0x0F20 to "AirPods 2",
            0x1320 to "AirPods 3",
            0x1920 to "AirPods 4",
            0x1B20 to "AirPods 4 (ANC)",
            0x0A20 to "AirPods Max",
            0x1F20 to "AirPods Max (USB-C)"
        )

        private fun rssiToScore(rssi: Float): Int {
            val clamped = rssi.coerceIn(-100f, -45f)
            return (((clamped + 100f) / 55f) * 100f).roundToInt().coerceIn(0, 100)
        }

        private fun ownerLabel(score: Int): String {
            return when {
                score >= 75 -> "Likely yours"
                score >= 45 -> "Maybe yours"
                else -> "Other nearby"
            }
        }
    }
}
