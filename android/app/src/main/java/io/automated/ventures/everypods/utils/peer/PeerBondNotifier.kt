package io.automated.ventures.everypods.utils.peer

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationCompat
import io.automated.ventures.everypods.R

/** Tells the user that a peer lost its Bluetooth pairing with this phone (see [PeerBondLossTracker]). */
object PeerBondNotifier {
    private const val CHANNEL_ID = "peer_pairing"
    private const val BASE_ID = 0x0B0D00

    private fun id(address: String) = BASE_ID + (address.uppercase().hashCode() and 0xFF)

    fun show(context: Context, address: String, name: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.peer_bond_lost_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val tap = PendingIntent.getActivity(
            context, id(address),
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = context.getString(R.string.peer_bond_lost_text, name)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle(context.getString(R.string.peer_bond_lost_title, name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(id(address), notification) }
    }

    fun clear(context: Context, address: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(id(address))
    }

    // A Mac bonded over Classic only (see [ClassicOnlyMacBond]): same channel, its own notification id.
    private fun classicOnlyId(address: String) = BASE_ID + 0x100 + (address.uppercase().hashCode() and 0xFF)

    fun showClassicOnly(context: Context, address: String, name: String) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.peer_bond_lost_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val tap = PendingIntent.getActivity(
            context, classicOnlyId(address),
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val text = context.getString(R.string.peer_classic_only_text, name)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle(context.getString(R.string.peer_classic_only_title, name))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(tap)
            .setAutoCancel(true)
            .build()
        runCatching { manager.notify(classicOnlyId(address), notification) }
    }

    fun clearClassicOnly(context: Context, address: String) {
        context.getSystemService(NotificationManager::class.java)?.cancel(classicOnlyId(address))
    }
}
