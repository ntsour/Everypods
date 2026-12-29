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

package io.automated.ventures.everypods.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import io.automated.ventures.everypods.utils.BluetoothCryptography
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.collections.iterator
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * Manager for Bluetooth Low Energy scanning operations specifically for AirPods.
 *
 * Threading contract:
 *  - All mutable scan/device state is confined to the main thread. Scan callbacks, probe
 *    timeouts, retry runnables and the cleanup runnable already run on the main looper;
 *    the public mutators ([ensureScanning], [startScanning], [stopScanning]) hop to it
 *    when called from elsewhere (asynchronously).
 *  - There is no monitor. Readers callable from any thread ([getMostRecentStatus],
 *    [isIdentityVerified], the `@Volatile` getters) are lock-free.
 *  - [AirPodsStatusListener] callbacks run on the main thread with no lock held, after
 *    the state for that scan result is fully updated, so a listener may re-enter this class.
 */
@OptIn(ExperimentalEncodingApi::class)
class BLEManager(private val context: Context) {

    data class AirPodsStatus(
        val address: String,
        val lastSeen: Long = System.currentTimeMillis(),
        val observedAtElapsedMs: Long = 0L,
        val paired: Boolean = false,
        val model: String = "Unknown",
        val leftBattery: Int? = null,
        val rightBattery: Int? = null,
        val caseBattery: Int? = null,
        val isLeftInEar: Boolean = false,
        val isRightInEar: Boolean = false,
        val isLeftCharging: Boolean = false,
        val isRightCharging: Boolean = false,
        val isCaseCharging: Boolean = false,
        val lidOpen: Boolean = false,
        val color: String = "Unknown",
        val connectionState: String = "Unknown"
    )

    /** Lock-free; recomputed on main whenever [deviceStatusMap] changes. */
    fun getMostRecentStatus(): AirPodsStatus? = latestStatus

    /** Recheck against the current saved key; a previously cached RPA is not enough. */
    fun isIdentityVerified(address: String): Boolean =
        getIrkFromPreferences()?.let { runCatching { BluetoothCryptography.verifyRPA(address, it) }.getOrDefault(false) } == true

    interface AirPodsStatusListener {
        fun onDeviceStatusChanged(device: AirPodsStatus, previousStatus: AirPodsStatus?)
        fun onBroadcastFromNewAddress(device: AirPodsStatus)
        fun onLidStateChanged(lidOpen: Boolean)
        fun onLidStateUnknown() {}
        fun onEarStateChanged(device: AirPodsStatus, leftInEar: Boolean, rightInEar: Boolean)
        fun onBatteryChanged(device: AirPodsStatus)
        fun onDeviceDisappeared()
    }

    private var mBluetoothLeScanner: BluetoothLeScanner? = null
    private var mScanCallback: ScanCallback? = null
    private var probeCallback: ScanCallback? = null
    /**
     * Controller-batched twin of [mScanCallback]. HyperOS never delivers the AirPods'
     * proximity adverts to a live scan, but its batch-scan path does (see [startBatchScan]).
     */
    private var batchCallback: ScanCallback? = null
    /**
     * Stands in for [batchCallback] while the batched twin runs as a PendingIntent scan.
     * It is never registered; [BleBatchScanReceiver] hands its results in under this identity.
     */
    private val pendingBatchMarker = object : ScanCallback() {}
    /**
     * A PendingIntent scan cannot be flushed, so a callback twin with the same settings is
     * registered alongside it. Flushing it reads the controller's shared batch store, which
     * the stack hands to every batch scan; whichever copy arrives second is skipped as seen.
     */
    private var batchFlushCallback: ScanCallback? = null
    /** HyperOS refuses a background callback scan silently; only a delivery proves the twin. */
    private var batchFlushTwinConfirmed = false
    /**
     * Where HyperOS refuses the callback twin (a start from the background), a second
     * PendingIntent batch scan instead. Stopping a batch scan flushes the store to the
     * batch scans that remain, so restarting this one flushes into the main one.
     */
    private var batchFlusherPiActive = false
    private var lastFlusherRestartMs = 0L
    /** Flusher restarts in a row after which no AirPods advert arrived; spaces them out. */
    private var emptyFlusherCycles = 0
    private var lastFlushTickInteractive = true
    /**
     * With the screen on the stack reads the batch itself every ~5 s, so the timer only
     * pulls once at wake. With the screen off it pulls every 5 s via the twin, or restarts
     * the flusher on a backoff while the AirPods stay silent.
     */
    private val batchFlushRunnable = object : Runnable {
        override fun run() {
            val interactive = (context.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isInteractive
            val woke = interactive && !lastFlushTickInteractive
            if (!interactive && lastFlushTickInteractive) emptyFlusherCycles = 0
            lastFlushTickInteractive = interactive
            val batchIsSource = lastLiveAdvertElapsedMs == 0L || lastBatchAdvertElapsedMs >= lastLiveAdvertElapsedMs
            if (batchIsSource && (!interactive || woke)) flushBatch(force = woke)
            scanRetryHandler.postDelayed(this, BATCH_FLUSH_INTERVAL_MS)
        }
    }
    private var lastLiveAdvertElapsedMs = 0L
    private var lastBatchAdvertElapsedMs = 0L
    private var probeTimeout: Runnable? = null
    private var lastProbeAtMs = 0L
    /** Probes in a row that timed out without an advert; reset by any advert. */
    private var consecutiveEmptyProbes = 0
    private var airPodsStatusListener: AirPodsStatusListener? = null
    private val deviceStatusMap = mutableMapOf<String, AirPodsStatus>()
    @Volatile private var latestStatus: AirPodsStatus? = null
    private val verifiedAddresses = mutableSetOf<String>()
    private val sharedPreferences: SharedPreferences = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private var currentGlobalLidState: Boolean? = null
    /** When an advert last reported a bud in an ear (elapsed realtime, 0 = never). */
    @Volatile var lastWornElapsedMs = 0L
        private set
    @Volatile private var lastBroadcastTime: Long = 0
    @Volatile private var lastBroadcastElapsedMs: Long = 0
    private val processedAddresses = mutableSetOf<String>()

    /** True while the service wants BLE proximity scanning (Option 1 / battery / lid). */
    @Volatile private var scanningDesired: Boolean = false
    /** A callback was registered/requested; vendor stacks can silently reject or suspend it. */
    @Volatile private var scanCallbackActive: Boolean = false
    @Volatile private var lastScanStartAtMs: Long = 0L
    @Volatile private var consecutiveScanFailures: Int = 0
    /** Whether the current scanner was started while the app had been in the foreground for a while. */
    private var lastScanStartInForeground = false
    /** When the app last came to the foreground (elapsed ms); 0 while it is in the background. */
    private var foregroundSinceElapsedMs = 0L
    private var lastForegroundRestartAtMs = 0L
    private val foregroundScanCheck = Runnable { checkScanAfterForeground() }
    private val scanRetryHandler = Handler(Looper.getMainLooper())
    private var pendingScanRetry: Runnable? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private fun isMainThread() = Looper.myLooper() == Looper.getMainLooper()

    private fun onMain(block: () -> Unit) {
        if (isMainThread()) block() else mainHandler.post(block)
    }

    /** Debug-only guard for the main-thread confinement rule; never throws in release. */
    private fun assertMain() {
        if (io.automated.ventures.everypods.BuildConfig.DEBUG && !isMainThread()) {
            throw IllegalStateException("BLEManager state touched off the main thread: ${Thread.currentThread().name}")
        }
    }

    private fun refreshLatestStatus() {
        latestStatus = deviceStatusMap.values.maxByOrNull { it.observedAtElapsedMs }
    }

    // Global (not per-address) cache so MAC rotation doesn't lose the last known value
    private val modelNames = mapOf(
        0x0E20 to "AirPods Pro",
        0x1420 to "AirPods Pro 2",
        0x2420 to "AirPods Pro 2 (USB-C)",
        0x0220 to "AirPods 1",
        0x0F20 to "AirPods 2",
        0x1320 to "AirPods 3",
        0x1920 to "AirPods 4",
        0x1B20 to "AirPods 4 (ANC)",
        0x0A20 to "AirPods Max",
        0x1F20 to "AirPods Max (USB-C)"
    )

    val colorNames = mapOf(
        0x00 to "White", 0x01 to "Black", 0x02 to "Red", 0x03 to "Blue",
        0x04 to "Pink", 0x05 to "Gray", 0x06 to "Silver", 0x07 to "Gold",
        0x08 to "Rose Gold", 0x09 to "Space Gray", 0x0A to "Dark Blue",
        0x0B to "Light Blue", 0x0C to "Yellow"
    )

    val connStates = mapOf(
        0x00 to "Disconnected", 0x04 to "Idle", 0x05 to "Music",
        0x06 to "Call", 0x07 to "Ringing", 0x09 to "Hanging Up", 0xFF to "Unknown"
    )

    private val cleanupHandler = Handler(Looper.getMainLooper())
    private val cleanupRunnable = object : Runnable {
        override fun run() {
            cleanupStaleDevices()
            checkLidStateTimeout()
            cleanupHandler.postDelayed(this, CLEANUP_INTERVAL_MS)
        }
    }

    fun setAirPodsStatusListener(listener: AirPodsStatusListener) {
        airPodsStatusListener = listener
    }

    fun isScanCallbackActive(): Boolean = scanCallbackActive

    fun isScanningDesired(): Boolean = scanningDesired

    /** Milliseconds since last processed AirPods advertisement, or -1 if never. */
    fun msSinceLastAdvertisement(): Long {
        if (lastBroadcastTime <= 0L) return -1L
        return (System.currentTimeMillis() - lastBroadcastTime).coerceAtLeast(0L)
    }

    /**
     * No recent advertisements means delivery is unknown, not that scanning is dead.
     * After the grace period the watchdog may start a bounded recovery probe.
     */
    fun isScanStale(): Boolean {
        if (!scanCallbackActive) return true
        return io.automated.ventures.everypods.utils.LidAutoconnectPolicy.isScanSilent(
            SystemClock.elapsedRealtime(), lastScanStartAtMs, lastBroadcastElapsedMs, STALE_SCAN_RESTART_MS
        )
    }

    @SuppressLint("MissingPermission")
    fun ensureScanning(reason: String = "ensure", force: Boolean = false) = onMain {
        ensureScanningOnMain(reason, force)
    }

    @SuppressLint("MissingPermission")
    private fun ensureScanningOnMain(reason: String, force: Boolean) {
        assertMain()
        scanningDesired = true
        val age = msSinceLastAdvertisement()
        val stale = isScanStale()
        val needsRestart = force || stale
        if (!needsRestart) {
            Log.d(TAG, "ensureScanning skip reason=$reason already_healthy ageMs=$age active=$scanCallbackActive")
            return
        }
        Log.d(
            TAG,
            "ensureScanning restart reason=$reason force=$force active=$scanCallbackActive ageMs=$age stale=$stale"
        )
        if (scanCallbackActive && reason != "bt_state_on") {
            probeScanning(reason)
        } else {
            startScanningInternal(reason)
        }
    }

    /** The app's UI came to the foreground; see [checkScanAfterForeground]. */
    fun onAppForeground() = onMain {
        foregroundSinceElapsedMs = SystemClock.elapsedRealtime()
        mainHandler.removeCallbacks(foregroundScanCheck)
        mainHandler.postDelayed(foregroundScanCheck, FOREGROUND_SCAN_CHECK_DELAY_MS)
    }

    fun onAppBackground() = onMain {
        foregroundSinceElapsedMs = 0L
        mainHandler.removeCallbacks(foregroundScanCheck)
    }

    /**
     * HyperOS silently denies scan starts from an app that isn't in the foreground: the
     * Bluetooth process logs "MIUI PERMISSION DENIED", no onScanFailed arrives, and the app
     * believes it is scanning. A start made in the foreground is allowed and keeps running
     * in the background, so restart a scanner that was started in the background and has
     * heard nothing since. The watchdog's probe can't recover this on HyperOS: it is a live
     * scan, which never receives AirPods adverts there, and it backs off up to 5 min.
     */
    private fun checkScanAfterForeground() {
        assertMain()
        if (!isAppSettledInForeground()) return
        val now = SystemClock.elapsedRealtime()
        val restart = io.automated.ventures.everypods.utils.LidAutoconnectPolicy.shouldRestartScanOnForeground(
            now, scanningDesired, mScanCallback != null, lastScanStartInForeground,
            lastScanStartAtMs, lastBroadcastElapsedMs, lastForegroundRestartAtMs
        )
        if (!restart) return
        lastForegroundRestartAtMs = now
        io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_foreground_restart", mapOf(
            "hadScanner" to (mScanCallback != null),
            "sinceStartMs" to if (lastScanStartAtMs > 0) now - lastScanStartAtMs else -1L))
        startScanningInternal("app_foreground")
    }

    /** HyperOS checks the app's importance at scan start; a start right at launch can still lose. */
    private fun isAppSettledInForeground(): Boolean {
        val since = foregroundSinceElapsedMs
        if (since <= 0L || SystemClock.elapsedRealtime() - since < FOREGROUND_SETTLE_MS) return false
        return androidx.lifecycle.ProcessLifecycleOwner.get().lifecycle.currentState
            .isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
    }

    @SuppressLint("MissingPermission")
    fun startScanning() = onMain {
        scanningDesired = true
        startScanningInternal("start")
    }

    @SuppressLint("MissingPermission")
    private fun startScanningInternal(reason: String) {
        assertMain()
        cancelPendingScanRetry()
        try {
            io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_start", mapOf(
                "reason" to reason, "foreground" to isAppSettledInForeground()))
            Log.d(TAG, "Starting BLE scanner reason=$reason")

            val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
            val btAdapter = btManager.adapter

            if (btAdapter == null) {
                Log.d(TAG, "No Bluetooth adapter available")
                scanCallbackActive = false
                return
            }

            // Always clear any prior callback before (re)starting so we never leave
            // a half-dead scanner that reports "started" but delivers nothing.
            stopScanCallbackOnly()

            if (!btAdapter.isEnabled) {
                Log.d(TAG, "Bluetooth is disabled — will retry when adapter is on")
                scanCallbackActive = false
                return
            }

            mBluetoothLeScanner = btAdapter.bluetoothLeScanner
            if (mBluetoothLeScanner == null) {
                Log.w(TAG, "bluetoothLeScanner null (adapter on) — scheduling retry")
                scanCallbackActive = false
                scheduleScanRetry("scanner_null")
                return
            }

            mScanCallback = newScanCallback()
            // HyperOS drops AirPods proximity adverts from live scans; the batched
            // twin started below is what delivers them there.
            mBluetoothLeScanner?.startScan(scanFilters(), scanSettings(), mScanCallback)
            scanCallbackActive = true
            startBatchScan(btAdapter)
            lastScanStartAtMs = SystemClock.elapsedRealtime()
            lastScanStartInForeground = isAppSettledInForeground()
            consecutiveScanFailures = 0
            Log.d(TAG, "BLE scanner start requested reason=$reason (delivery not yet confirmed)")

            cleanupHandler.removeCallbacks(cleanupRunnable)
            cleanupHandler.postDelayed(cleanupRunnable, CLEANUP_INTERVAL_MS)
        } catch (t: Throwable) {
            io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_exception", mapOf("reason" to reason, "error" to t.javaClass.simpleName))
            Log.e(TAG, "Error starting BLE scanner reason=$reason", t)
            scanCallbackActive = false
            if (scanningDesired) {
                scheduleScanRetry("start_exception")
            }
        }
    }

    /**
     * Match only Apple proximity-pairing adverts (company 0x004C, type 0x07, length 0x19),
     * the only payload [processScanResult] parses. Android suspends unfiltered scans while
     * the screen is off (seen on a Pixel: 129 h suspended vs 15 h active, 2% of results
     * screen-off), which left lid opens unnoticed until the screen woke. Filtered scans are
     * offloaded to the controller and keep running with the screen off.
     */
    private fun scanFilters(): List<ScanFilter> = listOf(
        ScanFilter.Builder()
            .setManufacturerData(76, byteArrayOf(0x07, 0x19), byteArrayOf(0xFF.toByte(), 0xFF.toByte()))
            .build()
    )

    private fun scanSettings(): ScanSettings = ScanSettings.Builder()
        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        .setMatchMode(ScanSettings.MATCH_MODE_AGGRESSIVE)
        .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
        .setNumOfMatches(ScanSettings.MATCH_NUM_MAX_ADVERTISEMENT)
        .setReportDelay(0L)
        .build()

    /**
     * AirPods send proximity adverts as legacy scannable adverts (ADV_SCAN_IND) and never
     * answer scan requests. Under an active scan HyperOS's host stack holds each one waiting
     * for that scan response and drops it, unless its own AirPods helper has an Apple scan
     * running. A Xiaomi 24091RPADG's HCI log had 1456 proximity adverts from our AirPods in
     * 4 minutes while live scans, filtered or not, received none. Reports stored by the
     * controller's batch scan bypass that reassembly, so the same filter delivered them in
     * ~5 s batches. Run it alongside the live scan; where the live scan works, batched
     * results are used only after 10 s of live silence. See [startBatchFlushing] for the
     * screen-off delivery.
     */
    @SuppressLint("MissingPermission")
    private fun startBatchScan(adapter: android.bluetooth.BluetoothAdapter) {
        assertMain()
        if (!adapter.isOffloadedScanBatchingSupported) return
        val scanner = mBluetoothLeScanner ?: return
        val settings = batchScanSettings()
        // HyperOS checks the app's importance when a callback scan starts, and drops live
        // results while the app is in the background, but it checks neither for a
        // PendingIntent scan's start nor for batched results. So a PendingIntent batch scan
        // can start from the background (e.g. after a Bluetooth restart).
        val pi = BleBatchScanReceiver.pendingIntent(context)
        try {
            runCatching { scanner.stopScan(pi) } // one left over from an earlier process
            val status = scanner.startScan(scanFilters(), settings, pi)
            if (status == 0) {
                batchCallback = pendingBatchMarker
                startBatchFlushing(scanner, settings)
                return
            }
            Log.w(TAG, "PendingIntent batch scan refused status=$status; using a callback")
            io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_batch_pi_refused", mapOf("status" to status))
        } catch (t: Throwable) {
            Log.w(TAG, "PendingIntent batch scan could not start", t)
        }
        val callback = newScanCallback()
        try {
            scanner.startScan(scanFilters(), settings, callback)
            batchCallback = callback
            startBatchFlushing(null, settings)
        } catch (t: Throwable) {
            Log.w(TAG, "Batched BLE scan could not start", t)
        }
    }

    private fun batchScanSettings(): ScanSettings = ScanSettings.Builder()
        .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
        .setReportDelay(BATCH_REPORT_DELAY_MS)
        .build()

    /**
     * Pull the batch every few seconds while it is the only source. With the screen off the
     * stack reads it only on an alarm it stretches to 20 s and more, and the controller keeps
     * collecting meanwhile: with a Xiaomi asleep for over 3 minutes, 5 s flushes delivered the
     * AirPods' lid-open adverts 0.3–5 s old. HyperOS silently refuses a callback scan
     * started from the background, so the twin is confirmed by its first delivery; until
     * then a flusher PendingIntent scan stands in.
     */
    @SuppressLint("MissingPermission")
    private fun startBatchFlushing(scanner: BluetoothLeScanner?, settings: ScanSettings) {
        assertMain()
        if (scanner != null) {
            val twin = newScanCallback()
            runCatching { scanner.startScan(scanFilters(), settings, twin) }
                .onSuccess { batchFlushCallback = twin; batchFlushTwinConfirmed = false }
                .onFailure { Log.w(TAG, "Batch flush twin could not start", it) }
            val pi = BleBatchScanReceiver.pendingIntent(context, flusher = true)
            runCatching { scanner.stopScan(pi) }
            batchFlusherPiActive = runCatching { scanner.startScan(scanFilters(), settings, pi) }.getOrDefault(-1) == 0
            // Startup spent four scan starts; the first restart waits out the 30 s window.
            lastFlusherRestartMs = SystemClock.elapsedRealtime() + 30_000L -
                io.automated.ventures.everypods.utils.LidAutoconnectPolicy.batchFlusherIntervalMs(0)
            emptyFlusherCycles = 0
        }
        scanRetryHandler.removeCallbacks(batchFlushRunnable)
        scanRetryHandler.postDelayed(batchFlushRunnable, BATCH_FLUSH_INTERVAL_MS)
    }

    @SuppressLint("MissingPermission")
    private fun flushBatch(force: Boolean = false) {
        assertMain()
        val scanner = mBluetoothLeScanner ?: return
        val twin = batchFlushCallback ?: batchCallback?.takeIf { it !== pendingBatchMarker }
        twin?.let { runCatching { scanner.flushPendingScanResults(it) } }
        if (twin != null && (batchFlushTwinConfirmed || batchFlushCallback == null)) return
        if (!batchFlusherPiActive) return
        val now = SystemClock.elapsedRealtime()
        val interval = io.automated.ventures.everypods.utils.LidAutoconnectPolicy.batchFlusherIntervalMs(emptyFlusherCycles)
        // A forced pull at wake still respects Android's limit of 5 scan starts in 30 s.
        if (now - lastFlusherRestartMs < if (force) BATCH_FLUSHER_MIN_RESTART_MS else interval) return
        emptyFlusherCycles = if (lastBatchAdvertElapsedMs > lastFlusherRestartMs) 0 else emptyFlusherCycles + 1
        lastFlusherRestartMs = now
        val pi = BleBatchScanReceiver.pendingIntent(context, flusher = true)
        runCatching { scanner.stopScan(pi) }
        val status = runCatching { scanner.startScan(scanFilters(), batchScanSettings(), pi) }.getOrDefault(-1)
        if (status != 0) {
            batchFlusherPiActive = false
            io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_batch_flusher_lost", mapOf("status" to status))
        }
    }

    /** Results of the PendingIntent batch scan, from [BleBatchScanReceiver]. */
    fun onPendingBatchResults(results: List<ScanResult>) = onMain {
        if (batchCallback === pendingBatchMarker) handleScanResults(pendingBatchMarker, results)
    }

    fun onPendingBatchFailed(errorCode: Int) = onMain {
        if (batchCallback !== pendingBatchMarker) return@onMain
        io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_batch_failed", mapOf("errorCode" to errorCode, "pendingIntent" to true))
        stopBatchScan()
    }

    @SuppressLint("MissingPermission")
    private fun stopBatchFlusherPi() {
        if (!batchFlusherPiActive) return
        batchFlusherPiActive = false
        runCatching { mBluetoothLeScanner?.stopScan(BleBatchScanReceiver.pendingIntent(context, flusher = true)) }
    }

    @SuppressLint("MissingPermission")
    private fun stopBatchScan() {
        scanRetryHandler.removeCallbacks(batchFlushRunnable)
        stopBatchFlusherPi()
        batchFlushCallback?.let { twin -> runCatching { mBluetoothLeScanner?.stopScan(twin) } }
        batchFlushCallback = null
        batchFlushTwinConfirmed = false
        val batch = batchCallback ?: return
        batchCallback = null
        runCatching {
            if (batch === pendingBatchMarker) mBluetoothLeScanner?.stopScan(BleBatchScanReceiver.pendingIntent(context))
            else mBluetoothLeScanner?.stopScan(batch)
        }
    }

    fun isScanningDesiredForPendingBatch(): Boolean = scanningDesired && batchCallback === pendingBatchMarker

    private fun newScanCallback(): ScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = handleScanResults(this, listOf(result))
        override fun onBatchScanResults(results: List<ScanResult>) = handleScanResults(this, results)
        override fun onScanFailed(errorCode: Int) {
            assertMain()
            if (this === batchFlushCallback) {
                batchFlushCallback = null
            } else if (this === batchCallback) {
                io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_batch_failed", mapOf("errorCode" to errorCode))
                batchCallback = null
            } else if (this === probeCallback) {
                io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_probe_failed", mapOf("errorCode" to errorCode))
                stopProbe()
                if (mScanCallback == null && scanningDesired) scheduleScanRetry("probe_failed_$errorCode")
            } else if (this === mScanCallback) {
                io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_failed", mapOf("errorCode" to errorCode))
                Log.e(TAG, "BLE scan failed with error code: $errorCode")
                scanCallbackActive = false
                mScanCallback = null
                consecutiveScanFailures++
                if (scanningDesired && probeCallback == null) scheduleScanRetry("onScanFailed_$errorCode")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleScanResults(callback: ScanCallback, results: List<ScanResult>) {
        assertMain()
        if (results.isEmpty()) return
        if (callback === probeCallback) {
            val now = SystemClock.elapsedRealtime()
            if (results.none { io.automated.ventures.everypods.utils.LidAutoconnectPolicy.isFreshBleObservation(it.timestampNanos / 1_000_000L, now) }) return
            // A real callback proves the replacement delivered something; until then
            // never throw away the original, which the OS may only have suspended.
            val previous = mScanCallback
            probeTimeout?.let { scanRetryHandler.removeCallbacks(it) }
            probeTimeout = null
            probeCallback = null
            mScanCallback = callback
            scanCallbackActive = true
            if (previous != null) runCatching { mBluetoothLeScanner?.stopScan(previous) }
            io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_probe_promoted")
        } else if (callback !== mScanCallback && callback !== batchCallback && callback !== batchFlushCallback) return
        processedAddresses.clear()
        val before = lastBroadcastElapsedMs
        if (callback === batchFlushCallback && !batchFlushTwinConfirmed) {
            batchFlushTwinConfirmed = true
            stopBatchFlusherPi()
        }
        if (callback === batchCallback || callback === batchFlushCallback) {
            // A working live scan is the source; batched copies only fill a silence.
            if (lastLiveAdvertElapsedMs > 0 &&
                SystemClock.elapsedRealtime() - lastLiveAdvertElapsedMs < BATCH_FALLBACK_AFTER_LIVE_MS) return
            // The newest report per address, oldest address first so each is accepted, and
            // nothing already seen (a live callback, or the other copy of this batch).
            val latest = deviceStatusMap.values.maxOfOrNull { it.observedAtElapsedMs } ?: 0L
            results.filter { it.timestampNanos / 1_000_000L > latest }
                .groupBy { it.device.address }.values
                .map { reports -> reports.maxBy { it.timestampNanos } }
                .sortedBy { it.timestampNanos }
                .forEach(::processScanResult)
            if (lastBroadcastElapsedMs != before) {
                if (lastBatchAdvertElapsedMs <= lastLiveAdvertElapsedMs) {
                    io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_batch_delivering", mapOf(
                        "liveSilentMs" to if (lastLiveAdvertElapsedMs > 0) lastBroadcastElapsedMs - lastLiveAdvertElapsedMs else -1L))
                }
                lastBatchAdvertElapsedMs = lastBroadcastElapsedMs
            }
        } else {
            results.forEach(::processScanResult)
            if (lastBroadcastElapsedMs != before) lastLiveAdvertElapsedMs = lastBroadcastElapsedMs
        }
    }

    @SuppressLint("MissingPermission")
    private fun probeScanning(reason: String) {
        assertMain()
        val now = SystemClock.elapsedRealtime()
        val interval = io.automated.ventures.everypods.utils.LidAutoconnectPolicy.scanProbeIntervalMs(consecutiveEmptyProbes)
        if (probeCallback != null || (lastProbeAtMs > 0 && now - lastProbeAtMs < interval)) return
        val scanner = mBluetoothLeScanner ?: return
        val callback = newScanCallback()
        probeCallback = callback
        lastProbeAtMs = now
        io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_probe_start", mapOf("reason" to reason))
        val timeout = Runnable {
            if (probeCallback === callback) {
                consecutiveEmptyProbes++
                io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_probe_timeout", mapOf(
                    "emptyInARow" to consecutiveEmptyProbes,
                    "nextInMs" to io.automated.ventures.everypods.utils.LidAutoconnectPolicy.scanProbeIntervalMs(consecutiveEmptyProbes)))
                stopProbe()
                if (mScanCallback == null && scanningDesired) scheduleScanRetry("probe_timeout")
            }
        }
        probeTimeout = timeout
        try {
            scanner.startScan(scanFilters(), scanSettings(), callback)
            scanRetryHandler.postDelayed(timeout, SCAN_PROBE_TIMEOUT_MS)
        } catch (t: Throwable) {
            Log.w(TAG, "BLE scan probe could not start", t)
            stopProbe()
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopProbe() {
        assertMain()
        probeTimeout?.let { scanRetryHandler.removeCallbacks(it) }
        probeTimeout = null
        probeCallback?.let { runCatching { mBluetoothLeScanner?.stopScan(it) } }
        probeCallback = null
    }

    @SuppressLint("MissingPermission")
    private fun stopScanCallbackOnly() {
        assertMain()
        stopProbe()
        stopBatchScan()
        try {
            if (mBluetoothLeScanner != null && mScanCallback != null) {
                mBluetoothLeScanner?.stopScan(mScanCallback)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Error stopping BLE scan callback", t)
        } finally {
            mScanCallback = null
            scanCallbackActive = false
        }
    }

    private fun scheduleScanRetry(reason: String) {
        if (!scanningDesired) return
        cancelPendingScanRetry()
        val attempt = consecutiveScanFailures.coerceAtLeast(1)
        val delayMs = (SCAN_RETRY_BASE_MS * attempt.toLong()).coerceAtMost(SCAN_RETRY_MAX_MS)
        Log.d(TAG, "Scheduling BLE scan retry in ${delayMs}ms reason=$reason failures=$consecutiveScanFailures")
        val runnable = Runnable {
            pendingScanRetry = null
            if (scanningDesired) {
                startScanningInternal("retry_$reason")
            }
        }
        pendingScanRetry = runnable
        scanRetryHandler.postDelayed(runnable, delayMs)
    }

    private fun cancelPendingScanRetry() {
        pendingScanRetry?.let { scanRetryHandler.removeCallbacks(it) }
        pendingScanRetry = null
    }

    @SuppressLint("MissingPermission")
    fun stopScanning() = onMain {
        io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("scan_stop")
        scanningDesired = false
        cancelPendingScanRetry()
        try {
            if (mBluetoothLeScanner != null && mScanCallback != null) {
                Log.d(TAG, "Stopping BLE scanner")
            }
            stopScanCallbackOnly()
            cleanupHandler.removeCallbacks(cleanupRunnable)
        } catch (t: Throwable) {
            Log.e(TAG, "Error stopping BLE scanner", t)
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun getEncryptionKeyFromPreferences(): ByteArray? {
        val keyBase64 = sharedPreferences.getString(AACPManager.Companion.ProximityKeyType.ENC_KEY.name, null)
        return if (keyBase64 != null) {
            try {
                Base64.decode(keyBase64)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode encryption key", e)
                null
            }
        } else {
            null
        }
    }

    @SuppressLint("GetInstance")
    private fun decryptLastBytes(data: ByteArray, key: ByteArray): ByteArray? {
        return try {
            if (data.size < 16) {
                return null
            }

            val block = data.copyOfRange(data.size - 16, data.size)
            val cipher = Cipher.getInstance("AES/ECB/NoPadding")
            val secretKey = SecretKeySpec(key, "AES")
            cipher.init(Cipher.DECRYPT_MODE, secretKey)
            cipher.doFinal(block)
        } catch (e: Exception) {
            Log.e(TAG, "Error decrypting data", e)
            null
        }
    }

    private fun formatBattery(byteVal: Int): Pair<Boolean, Int> {
        val charging = (byteVal and 0x80) != 0
        val level = byteVal and 0x7F
        return Pair(charging, level)
    }

    // Diagnostics: AirPods-style proximity adverts seen vs. rejected by the identity check.
    // Rejections are otherwise silent, which hides "adverts present but IRK mismatch".
    private var proximityAdverts = 0L
    private var proximityRejected = 0L
    private var lastProximitySummaryMs = 0L

    private fun logProximitySummary(nowMs: Long, address: String, rssi: Int) {
        if (nowMs - lastProximitySummaryMs < 15_000L) return
        lastProximitySummaryMs = nowMs
        Log.d(TAG, "proximity adverts=$proximityAdverts rejectedByIrk=$proximityRejected " +
            "verified=${verifiedAddresses.size} lastRejected=$address rssi=$rssi")
    }

    private fun processScanResult(result: ScanResult) {
        assertMain()
        try {
            val observedAt = result.timestampNanos / 1_000_000L
            val receivedAt = SystemClock.elapsedRealtime()
            if (!io.automated.ventures.everypods.utils.LidAutoconnectPolicy.mayAcceptBleScan(
                    observedAt, receivedAt, deviceStatusMap.values.maxOfOrNull { it.observedAtElapsedMs })) {
                io.automated.ventures.everypods.utils.LidAutoconnectDiagnostics.logEvent("ble_scan_stale", mapOf(
                    "ageMs" to (receivedAt - observedAt).coerceAtLeast(0L)))
                return
            }
            val scanRecord = result.scanRecord ?: return
            val address = result.device.address

            if (processedAddresses.contains(address)) {
                return
            }

            val manufacturerData = scanRecord.getManufacturerSpecificData(76) ?: return
            if (manufacturerData.size <= 20) return
            // This payload layout is specific to the AirPods proximity subtype;
            // other Apple company advertisements are scanned but never parsed here.
            if (manufacturerData[0].toInt() != 7 || manufacturerData[1].toInt() != 25) return
            proximityAdverts++

            if (!verifiedAddresses.contains(address)) {
                val irk = getIrkFromPreferences()
                if (irk != null) {
                    // IRK available — verify the RPA belongs to our AirPods
                    if (!BluetoothCryptography.verifyRPA(address, irk)) {
                        proximityRejected++
                        logProximitySummary(receivedAt, address, result.rssi)
                        return
                    }
                    verifiedAddresses.add(address)
                    Log.d(TAG, "RPA verified and added to trusted list: $address")
                } else {
                    // No IRK (limited-mode device) — skip RPA verification and fall
                    // through to the keyless parseProximityMessage() path so battery
                    // data from the unencrypted proximity advertisement is still surfaced.
                    // Use RSSI as a proximity guard: our AirPods are on the user's body
                    // (≈ −45 to −65 dBm); a neighbour's device across the room or through
                    // a wall is typically −75 dBm or weaker.
                    if (result.rssi < RSSI_THRESHOLD_LIMITED_MODE) {
                        Log.d(TAG, "No IRK — skipping weak advertisement (${ result.rssi } dBm < $RSSI_THRESHOLD_LIMITED_MODE): $address")
                        return
                    }
                    Log.d(TAG, "No IRK available, processing advertisement (RSSI ${ result.rssi } dBm): $address")
                }
            }

            processedAddresses.add(address)
            if (address in verifiedAddresses) LastHeard.heard(context)
            lastBroadcastTime = System.currentTimeMillis()
            lastBroadcastElapsedMs = receivedAt
            consecutiveEmptyProbes = 0

            val encryptionKey = getEncryptionKeyFromPreferences()
            val decryptedData = if (encryptionKey != null) decryptLastBytes(manufacturerData, encryptionKey) else null
            val parsedStatus = (if (decryptedData != null && decryptedData.size == 16) {
                parseProximityMessageWithDecryption(address, manufacturerData, decryptedData)
            } else {
                parseProximityMessage(address, manufacturerData)
            }).copy(observedAtElapsedMs = observedAt)

            val previousStatus = deviceStatusMap[address]
            if (previousStatus != null && observedAt < previousStatus.observedAtElapsedMs) return
            if (parsedStatus.isLeftInEar || parsedStatus.isRightInEar) lastWornElapsedMs = observedAt
            deviceStatusMap[address] = parsedStatus
            refreshLatestStatus()

            // Finish every state update first, then notify: a listener that re-enters
            // this class must see the new status and lid state.
            val listener = airPodsStatusListener ?: return
            val notifications = ArrayList<() -> Unit>()
            if (previousStatus == null) {
                notifications += {
                    listener.onBroadcastFromNewAddress(parsedStatus)
                    Log.d(TAG, "New AirPods device detected: $address")
                }
                if (currentGlobalLidState == null || currentGlobalLidState != parsedStatus.lidOpen) {
                    currentGlobalLidState = parsedStatus.lidOpen
                    notifications += {
                        listener.onLidStateChanged(parsedStatus.lidOpen)
                        Log.d(TAG, "Lid state ${if (parsedStatus.lidOpen) "opened" else "closed"} (detected from new device)")
                    }
                }
            } else {
                if (parsedStatus.copy(lastSeen = 0L, observedAtElapsedMs = 0L) != previousStatus.copy(lastSeen = 0L, observedAtElapsedMs = 0L)) {
                    notifications += { listener.onDeviceStatusChanged(parsedStatus, previousStatus) }
                }

                if (parsedStatus.lidOpen != previousStatus.lidOpen) {
                    val previousGlobalState = currentGlobalLidState
                    currentGlobalLidState = parsedStatus.lidOpen

                    if (previousGlobalState != parsedStatus.lidOpen) {
                        notifications += {
                            listener.onLidStateChanged(parsedStatus.lidOpen)
                            Log.d(TAG, "Lid state changed from $previousGlobalState to ${parsedStatus.lidOpen}")
                        }
                    }
                }

                if (parsedStatus.isLeftInEar != previousStatus.isLeftInEar ||
                    parsedStatus.isRightInEar != previousStatus.isRightInEar) {
                    notifications += {
                        listener.onEarStateChanged(
                            parsedStatus,
                            parsedStatus.isLeftInEar,
                            parsedStatus.isRightInEar
                        )
                        Log.d(TAG, "Ear state changed - Left: ${parsedStatus.isLeftInEar}, Right: ${parsedStatus.isRightInEar}")
                    }
                }

                if (parsedStatus.leftBattery != previousStatus.leftBattery ||
                    parsedStatus.rightBattery != previousStatus.rightBattery ||
                    parsedStatus.caseBattery != previousStatus.caseBattery) {
                    notifications += {
                        listener.onBatteryChanged(parsedStatus)
                        Log.d(TAG, "Battery changed - Left: ${parsedStatus.leftBattery}, Right: ${parsedStatus.rightBattery}, Case: ${parsedStatus.caseBattery}")
                    }
                }
            }
            notifications.forEach { it() }
        } catch (t: Throwable) {
            Log.e(TAG, "Error processing scan result", t)
        }
    }

    private fun parseProximityMessageWithDecryption(address: String, data: ByteArray, decrypted: ByteArray): AirPodsStatus {
        val paired = data[2].toInt() == 1
        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        val model = modelNames[modelId] ?: "Unknown ($modelId)"

        val status = data[5].toInt() and 0xFF
//        val flagsCase = data[7].toInt() and 0xFF
        val lid = data[8].toInt() and 0xFF
        val color = colorNames[data[9].toInt()] ?: "Unknown"
        val conn = connStates[data[10].toInt()] ?: "Unknown (${data[10].toInt()})"

        val primaryLeft = ((status shr 5) and 0x01) == 1
        val thisInCase = ((status shr 6) and 0x01) == 1
        val xorFactor = primaryLeft xor thisInCase

        val isLeftInEar = if (xorFactor) (status and 0x08) != 0 else (status and 0x02) != 0
        val isRightInEar = if (xorFactor) (status and 0x02) != 0 else (status and 0x08) != 0

        val isFlipped = !primaryLeft

        val leftByteIndex = if (isFlipped) 2 else 1
        val rightByteIndex = if (isFlipped) 1 else 2

        val (isLeftCharging, leftBattery) = formatBattery(decrypted[leftByteIndex].toInt() and 0xFF)
        val (isRightCharging, rightBattery) = formatBattery(decrypted[rightByteIndex].toInt() and 0xFF)

        val rawCaseBatteryByte = decrypted[3].toInt() and 0xFF
        val (isCaseCharging, rawCaseBattery) = formatBattery(rawCaseBatteryByte)
        val caseBattery = rawCaseBattery.takeIf { it in 0..100 }
        if (io.automated.ventures.everypods.BuildConfig.DEBUG) {
            Log.d("CaseBatteryTrace", "raw=0x${rawCaseBatteryByte.toString(16)} level=$caseBattery")
        }

        val lidOpen = ((lid shr 3) and 0x01) == 0

        return AirPodsStatus(
            address = address,
            lastSeen = System.currentTimeMillis(),
            paired = paired,
            model = model,
            leftBattery = leftBattery,
            rightBattery = rightBattery,
            caseBattery = caseBattery,
            isLeftInEar = isLeftInEar,
            isRightInEar = isRightInEar,
            isLeftCharging = isLeftCharging,
            isRightCharging = isRightCharging,
            isCaseCharging = caseBattery != null && isCaseCharging,
            lidOpen = lidOpen,
            color = color,
            connectionState = conn
        )
    }

    private fun cleanupStaleDevices() {
        assertMain()
        val now = System.currentTimeMillis()
        val staleCutoff = now - STALE_DEVICE_TIMEOUT_MS
        val hadDevices = deviceStatusMap.isNotEmpty()

        val staleDevices = deviceStatusMap.filter { it.value.lastSeen < staleCutoff }

        for (device in staleDevices) {
            deviceStatusMap.remove(device.key)
            Log.d(TAG, "Removed stale device from tracking: ${device.key}")
        }
        if (staleDevices.isNotEmpty()) refreshLatestStatus()

        if (hadDevices && deviceStatusMap.isEmpty()) {
            LastHeard.silent(context)
            airPodsStatusListener?.onDeviceDisappeared()
        }
    }

    private fun checkLidStateTimeout() {
        assertMain()
        val currentTime = SystemClock.elapsedRealtime()
        val timeoutMs = io.automated.ventures.everypods.utils.LidAutoconnectPolicy.lidSilenceTimeoutMs(
            lastLiveAdvertElapsedMs, lastBatchAdvertElapsedMs, LID_CLOSE_TIMEOUT_MS, BATCH_LID_CLOSE_TIMEOUT_MS)
        if (lastBroadcastElapsedMs > 0 && currentTime - lastBroadcastElapsedMs > timeoutMs && currentGlobalLidState == true) {
            Log.d(TAG, "No broadcasts for ${timeoutMs}ms, lid state unknown")
            currentGlobalLidState = null
            airPodsStatusListener?.onLidStateUnknown()
        }
    }

    @OptIn(ExperimentalEncodingApi::class)
    private fun getIrkFromPreferences(): ByteArray? {
        val irkBase64 = sharedPreferences.getString(AACPManager.Companion.ProximityKeyType.IRK.name, null)
        return if (irkBase64 != null) {
            try {
                Base64.decode(irkBase64)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to decode IRK", e)
                null
            }
        } else {
            null
        }
    }

    private fun parseProximityMessage(address: String, data: ByteArray): AirPodsStatus {
        val paired = data[2].toInt() == 1
        val modelId = ((data[3].toInt() and 0xFF) shl 8) or (data[4].toInt() and 0xFF)
        val model = modelNames[modelId] ?: "Unknown ($modelId)"

        val status = data[5].toInt() and 0xFF
        val podsBattery = data[6].toInt() and 0xFF
        val flagsCase = data[7].toInt() and 0xFF
        val lid = data[8].toInt() and 0xFF
        val color = colorNames[data[9].toInt()] ?: "Unknown"
        val conn = connStates[data[10].toInt()] ?: "Unknown (${data[10].toInt()})"

        val primaryLeft = ((status shr 5) and 0x01) == 1
        val thisInCase = ((status shr 6) and 0x01) == 1
        val xorFactor = primaryLeft xor thisInCase

        val isLeftInEar = if (xorFactor) (status and 0x08) != 0 else (status and 0x02) != 0
        val isRightInEar = if (xorFactor) (status and 0x02) != 0 else (status and 0x08) != 0

        val isFlipped = !primaryLeft

        val leftBatteryNibble = if (isFlipped) (podsBattery shr 4) and 0x0F else podsBattery and 0x0F
        val rightBatteryNibble = if (isFlipped) podsBattery and 0x0F else (podsBattery shr 4) and 0x0F

        val caseBattery = flagsCase and 0x0F
        val flags = (flagsCase shr 4) and 0x0F

        val isLeftCharging = if (isFlipped) (flags and 0x02) != 0 else (flags and 0x01) != 0
        val isRightCharging = if (isFlipped) (flags and 0x01) != 0 else (flags and 0x02) != 0
        val isCaseCharging = (flags and 0x04) != 0

        val lidOpen = ((lid shr 3) and 0x01) == 0

        fun decodeBattery(n: Int): Int? = when (n) {
            in 0x0..0x9 -> n * 10
            in 0xA..0xE -> 100
            0xF -> null
            else -> null
        }

        return AirPodsStatus(
            address = address,
            lastSeen = System.currentTimeMillis(),
            paired = paired,
            model = model,
            leftBattery = decodeBattery(leftBatteryNibble),
            rightBattery = decodeBattery(rightBatteryNibble),
            caseBattery = decodeBattery(caseBattery),
            isLeftInEar = isLeftInEar,
            isRightInEar = isRightInEar,
            isLeftCharging = isLeftCharging,
            isRightCharging = isRightCharging,
            isCaseCharging = decodeBattery(caseBattery) != null && isCaseCharging,
            lidOpen = lidOpen,
            color = color,
            connectionState = conn
        )
    }

    init {
        active = this
    }

    companion object {
        /** The service's instance, for [BleBatchScanReceiver]. */
        @Volatile var active: BLEManager? = null
            private set
        private const val TAG = "AirPodsBLE"
        private const val CLEANUP_INTERVAL_MS = 10000L
        private const val STALE_DEVICE_TIMEOUT_MS = 15000L
        private const val LID_CLOSE_TIMEOUT_MS = 2500L
        /** A batch-only scanner reports every ~5.5 s on HyperOS; allow two batches. */
        private const val BATCH_LID_CLOSE_TIMEOUT_MS = 12_000L
        private const val BATCH_REPORT_DELAY_MS = 1_000L
        private const val BATCH_FLUSH_INTERVAL_MS = 5_000L
        /** Each restart is a scan start; Android refuses more than 5 per app in 30 s. */
        private const val BATCH_FLUSHER_MIN_RESTART_MS = 10_000L
        /** Live silence after which batched results are used where the live scan works. */
        private const val BATCH_FALLBACK_AFTER_LIVE_MS = 10_000L
        /** Silence is uncertain; probe without discarding the existing registration. */
        const val STALE_SCAN_RESTART_MS = 45_000L
        private const val SCAN_PROBE_TIMEOUT_MS = 20_000L
        /** Time in the foreground before a scan start is trusted to pass HyperOS's check. */
        private const val FOREGROUND_SETTLE_MS = 1_000L
        /**
         * Wait for a scanner that works to deliver (HyperOS batches arrive ~5.5 s apart) before
         * restarting it; Android silently drops a 6th scan start within 30 s.
         */
        private const val FOREGROUND_SCAN_CHECK_DELAY_MS = 8_000L
        private const val SCAN_RETRY_BASE_MS = 2_000L
        private const val SCAN_RETRY_MAX_MS = 30_000L
        // Minimum RSSI (dBm) accepted when no IRK is available (limited-mode devices).
        // Rejects distant/neighbour AirPods while accepting the user's own device which
        // is worn on the body and typically reads −45 to −65 dBm.
        private const val RSSI_THRESHOLD_LIMITED_MODE = -75
    }
}
