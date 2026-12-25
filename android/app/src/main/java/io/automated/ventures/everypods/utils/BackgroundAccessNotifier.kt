/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.util.Log
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.core.app.NotificationCompat
import io.automated.ventures.everypods.EXTRA_OPEN_PERMISSIONS
import io.automated.ventures.everypods.MainActivity
import io.automated.ventures.everypods.R

/**
 * Tells the user when the phone keeps EveryPods from working in the background, and how to fix it. Without
 * this the only sign is that call gestures and announcements silently stop.
 */
object BackgroundAccessNotifier {
    enum class Problem { NOTIFICATIONS_STUCK, AUTOSTART_BLOCKED }

    const val CHANNEL_ID = "background_access"
    internal const val NOTIFICATION_ID = 0x0BAC60
    private const val TAG = "BackgroundAccess"
    private const val PREFS = "background_access"
    private const val KEY_ANNOUNCED = "announced"

    /** Missing notifications come first: calls are affected now, and that text covers Autostart too. */
    internal fun problem(notificationsStuck: Boolean, autostartBlocked: Boolean): Problem? = when {
        notificationsStuck -> Problem.NOTIFICATIONS_STUCK
        autostartBlocked -> Problem.AUTOSTART_BLOCKED
        else -> null
    }

    /** Shows the current problem, or removes the notification once it is fixed. */
    fun update(context: Context) = update(context, current(context))

    /** Removes the notification if everything works again; never shows one. */
    fun clearIfFixed(context: Context) {
        if (current(context) == null) update(context, null)
    }

    private fun current(context: Context) = problem(NotificationListenerReconnect.isStuck(context), Autostart.isBlocked(context))

    internal fun update(context: Context, problem: Problem?) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (problem == null) {
            manager.cancel(NOTIFICATION_ID)
            if (prefs.contains(KEY_ANNOUNCED)) prefs.edit().remove(KEY_ANNOUNCED).apply()
            return
        }
        // Once per problem, and again after each update or restart, because that is when it does harm.
        val occasion = "$problem|${updatedAt(context)}|${Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)}"
        if (prefs.getString(KEY_ANNOUNCED, null) == occasion) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        runCatching { post(context, manager, problem) }
            .onSuccess {
                prefs.edit().putString(KEY_ANNOUNCED, occasion).apply()
                Log.w(TAG, "told the user: $problem")
            }
            .onFailure { Log.w(TAG, "could not tell the user: $problem", it) }
    }

    private fun updatedAt(context: Context): Long =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime }.getOrDefault(0L)

    @OptIn(ExperimentalMaterial3Api::class) // MainActivity carries this marker
    private fun post(context: Context, manager: NotificationManager, problem: Problem) {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, context.getString(R.string.background_access_channel), NotificationManager.IMPORTANCE_DEFAULT)
        )
        val (title, text) = when (problem) {
            Problem.NOTIFICATIONS_STUCK -> R.string.notification_access_stuck_title to R.string.notification_access_stuck
            Problem.AUTOSTART_BLOCKED -> R.string.autostart_blocked_title to R.string.autostart_blocked_text
        }
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val permissions = PendingIntent.getActivity(
            context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_PERMISSIONS, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            flags,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.airpods)
            .setContentTitle(context.getString(title))
            .setContentText(context.getString(text))
            .setStyle(NotificationCompat.BigTextStyle().bigText(context.getString(text)))
            .setContentIntent(permissions)
            .setAutoCancel(true)
        if (Autostart.applies()) {
            builder.addAction(
                0, context.getString(R.string.autostart_open_settings),
                PendingIntent.getActivity(context, NOTIFICATION_ID + 1, Autostart.settingsIntent(), flags),
            )
        }
        manager.notify(NOTIFICATION_ID, builder.build())
    }
}
