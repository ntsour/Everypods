package io.automated.ventures.everypods.bluetooth

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.IntentCompat

/** Receives [BLEManager]'s batched scan, which runs as a PendingIntent scan (see startBatchScan). */
class BleBatchScanReceiver : BroadcastReceiver() {
    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val manager = BLEManager.active
        if (manager == null || !manager.isScanningDesiredForPendingBatch()) {
            // A scan outliving the process or the service that wanted it: stop it.
            runCatching {
                context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
                    ?.stopScan(pendingIntent(context, flusher = intent.action == FLUSH_ACTION))
            }
            return
        }
        val error = intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, 0)
        if (error != 0) {
            manager.onPendingBatchFailed(error)
            return
        }
        val results = IntentCompat.getParcelableArrayListExtra(
            intent, BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT, ScanResult::class.java
        ) ?: return
        manager.onPendingBatchResults(results)
    }

    companion object {
        private const val ACTION = "io.automated.ventures.everypods.BLE_BATCH_SCAN"
        private const val FLUSH_ACTION = "io.automated.ventures.everypods.BLE_BATCH_FLUSH_SCAN"

        /**
         * Mutable: the system fills in the results. Equal across calls, so it also stops the
         * scan. [flusher] is the second batch scan BLEManager restarts to flush the first.
         */
        fun pendingIntent(context: Context, flusher: Boolean = false): PendingIntent = PendingIntent.getBroadcast(
            context, if (flusher) 1 else 0,
            Intent(context, BleBatchScanReceiver::class.java).setAction(if (flusher) FLUSH_ACTION else ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
    }
}
