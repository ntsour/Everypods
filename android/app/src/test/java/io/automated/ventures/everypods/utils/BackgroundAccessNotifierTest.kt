/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.automated.ventures.everypods.EXTRA_OPEN_AUTOSTART
import io.automated.ventures.everypods.EXTRA_OPEN_PERMISSIONS
import io.automated.ventures.everypods.R
import io.automated.ventures.everypods.utils.BackgroundAccessNotifier.Problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BackgroundAccessNotifierTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val manager = app.getSystemService(NotificationManager::class.java)
    private fun shown(): Notification? = shadowOf(manager).getNotification(BackgroundAccessNotifier.NOTIFICATION_ID)

    @Before fun allowNotifications() = shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)

    @Test fun `missing notifications come before a missed start`() {
        assertEquals(Problem.NOTIFICATIONS_STUCK, BackgroundAccessNotifier.problem(true, true))
        assertEquals(Problem.AUTOSTART_BLOCKED, BackgroundAccessNotifier.problem(false, true))
        assertNull(BackgroundAccessNotifier.problem(false, false))
    }

    @Test fun `explains the problem and opens permissions`() {
        BackgroundAccessNotifier.update(app, Problem.AUTOSTART_BLOCKED)
        val shown = shown()!!
        assertEquals(app.getString(R.string.autostart_blocked_title), shown.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(app.getString(R.string.autostart_blocked_text), shown.extras.getCharSequence(Notification.EXTRA_BIG_TEXT).toString())
        assertTrue(shadowOf(shown.contentIntent).savedIntent.getBooleanExtra(EXTRA_OPEN_PERMISSIONS, false))
    }

    @Test fun `on a Xiaomi the button opens the setting through the app`() {
        ShadowBuild.setManufacturer("Xiaomi")
        BackgroundAccessNotifier.update(app, Problem.AUTOSTART_BLOCKED)
        val action = shown()!!.actions.single()
        assertEquals(app.getString(R.string.autostart_open_settings), action.title.toString())
        assertTrue(shadowOf(action.actionIntent).savedIntent.getBooleanExtra(EXTRA_OPEN_AUTOSTART, false))
    }

    @Test fun `a dismissed warning returns only after a restart or when it happens again`() {
        BackgroundAccessNotifier.update(app, Problem.AUTOSTART_BLOCKED)
        manager.cancelAll()
        BackgroundAccessNotifier.update(app, Problem.AUTOSTART_BLOCKED)
        assertNull(shown())

        Settings.Global.putInt(app.contentResolver, Settings.Global.BOOT_COUNT, 7)
        BackgroundAccessNotifier.update(app, Problem.AUTOSTART_BLOCKED)
        assertTrue(shown() != null)

        BackgroundAccessNotifier.update(app, null)
        assertNull(shown())
        BackgroundAccessNotifier.update(app, Problem.AUTOSTART_BLOCKED)
        assertTrue(shown() != null)
    }

    @Test fun `not counted as shown while notifications are not allowed`() {
        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        BackgroundAccessNotifier.update(app, Problem.NOTIFICATIONS_STUCK)
        assertNull(shown())
        allowNotifications()
        BackgroundAccessNotifier.update(app, Problem.NOTIFICATIONS_STUCK)
        assertTrue(shown() != null)
    }
}
