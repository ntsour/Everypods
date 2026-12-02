/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */

package io.automated.ventures.everypods.bluetooth

import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.os.Looper
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.runs
import io.mockk.verify
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BLEManagerThreadingTest {
    private fun BLEManager.setField(name: String, value: Any?) {
        BLEManager::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }

    private fun BLEManager.installScanCallback(): ScanCallback {
        val callback = BLEManager::class.java.getDeclaredMethod("newScanCallback")
            .apply { isAccessible = true }.invoke(this) as ScanCallback
        setField("mScanCallback", callback)
        setField("scanCallbackActive", true)
        return callback
    }

    private fun advert(address: String, lidOpen: Boolean): ScanResult {
        val payload = ByteArray(27)
        payload[0] = 7
        payload[1] = 25
        payload[2] = 1
        payload[8] = if (lidOpen) 0 else 0x08
        val record = mockk<ScanRecord> { every { getManufacturerSpecificData(76) } returns payload }
        val device = mockk<android.bluetooth.BluetoothDevice> { every { this@mockk.address } returns address }
        return mockk {
            every { timestampNanos } returns SystemClock.elapsedRealtime().coerceAtLeast(1L) * 1_000_000L
            every { scanRecord } returns record
            every { this@mockk.device } returns device
            every { rssi } returns -50
        }
    }

    /** Runs [probe] on another thread and joins it; returns whether it finished in time. */
    private fun joinedProbe(probe: () -> Unit): Boolean {
        val thread = Thread(probe).also { it.isDaemon = true; it.start() }
        thread.join(2_000)
        return !thread.isAlive
    }

    @Test fun `listener on main can let another thread read status without deadlock`() {
        val manager = BLEManager(ApplicationProvider.getApplicationContext())
        val callback = manager.installScanCallback()
        val finished = AtomicReference<Boolean>()
        val statusSeenByReader = AtomicReference<BLEManager.AirPodsStatus?>()
        val statusSeenByListener = AtomicReference<BLEManager.AirPodsStatus?>()
        val lidEvents = mutableListOf<Boolean>()

        manager.setAirPodsStatusListener(object : BLEManager.AirPodsStatusListener {
            override fun onDeviceStatusChanged(device: BLEManager.AirPodsStatus, previousStatus: BLEManager.AirPodsStatus?) {}
            override fun onBroadcastFromNewAddress(device: BLEManager.AirPodsStatus) {}
            override fun onLidStateChanged(lidOpen: Boolean) {
                lidEvents += lidOpen
                statusSeenByListener.set(manager.getMostRecentStatus())
                finished.set(joinedProbe {
                    statusSeenByReader.set(manager.getMostRecentStatus())
                    manager.isIdentityVerified("AA:BB:CC:DD:EE:FF")
                })
            }
            override fun onEarStateChanged(device: BLEManager.AirPodsStatus, leftInEar: Boolean, rightInEar: Boolean) {}
            override fun onBatteryChanged(device: BLEManager.AirPodsStatus) {}
            override fun onDeviceDisappeared() {}
        })

        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, advert("AA:BB:CC:DD:EE:FF", lidOpen = true))

        assertEquals(listOf(true), lidEvents)
        assertEquals("reader thread blocked", true, finished.get())
        assertNotNull("status must be published before listeners run", statusSeenByListener.get())
        assertEquals("AA:BB:CC:DD:EE:FF", statusSeenByReader.get()?.address)
        assertTrue(statusSeenByReader.get()!!.lidOpen)
    }

    @Test fun `device status listener sees the new status via getMostRecentStatus`() {
        val manager = BLEManager(ApplicationProvider.getApplicationContext())
        val callback = manager.installScanCallback()
        val seenInCallback = AtomicReference<BLEManager.AirPodsStatus?>()
        val finished = AtomicReference<Boolean>()

        manager.setAirPodsStatusListener(object : BLEManager.AirPodsStatusListener {
            override fun onDeviceStatusChanged(device: BLEManager.AirPodsStatus, previousStatus: BLEManager.AirPodsStatus?) {
                finished.set(joinedProbe { seenInCallback.set(manager.getMostRecentStatus()) })
            }
            override fun onBroadcastFromNewAddress(device: BLEManager.AirPodsStatus) {}
            override fun onLidStateChanged(lidOpen: Boolean) {}
            override fun onEarStateChanged(device: BLEManager.AirPodsStatus, leftInEar: Boolean, rightInEar: Boolean) {}
            override fun onBatteryChanged(device: BLEManager.AirPodsStatus) {}
            override fun onDeviceDisappeared() {}
        })

        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, advert("AA:BB:CC:DD:EE:01", lidOpen = true))
        // Same address, lid closes: a status change for a known device.
        SystemClock.setCurrentTimeMillis(SystemClock.uptimeMillis() + 50)
        callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, advert("AA:BB:CC:DD:EE:01", lidOpen = false))

        assertEquals(true, finished.get())
        assertEquals(false, seenInCallback.get()?.lidOpen)
    }

    @Test fun `ensureScanning from another thread is posted to main`() {
        val manager = BLEManager(ApplicationProvider.getApplicationContext())
        val scanner = mockk<BluetoothLeScanner>(relaxed = true)
        val existing = mockk<ScanCallback>(relaxed = true)
        every { scanner.startScan(any<List<android.bluetooth.le.ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) } just runs
        manager.setField("mBluetoothLeScanner", scanner)
        manager.setField("mScanCallback", existing)
        manager.setField("scanCallbackActive", true)

        assertTrue(joinedProbe { manager.ensureScanning("watchdog", force = true) })

        // Nothing ran on the caller's thread; the work waits for the main looper.
        verify(exactly = 0) { scanner.startScan(any<List<android.bluetooth.le.ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }
        shadowOf(Looper.getMainLooper()).idle()
        verify(exactly = 1) { scanner.startScan(any<List<android.bluetooth.le.ScanFilter>>(), any<ScanSettings>(), any<ScanCallback>()) }
        assertTrue(manager.isScanningDesired())
        manager.stopScanning()
    }
}
