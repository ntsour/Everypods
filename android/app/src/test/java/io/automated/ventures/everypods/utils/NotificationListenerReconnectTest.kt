/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import io.automated.ventures.everypods.services.CallNotifListener
import io.automated.ventures.everypods.services.NotificationAnnouncementService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationListenerReconnectTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val calls = ComponentName(context, CallNotifListener::class.java)
    private val spoken = ComponentName(context, NotificationAnnouncementService::class.java)

    private fun grant(vararg listeners: ComponentName) = Settings.Secure.putString(
        context.contentResolver, "enabled_notification_listeners", listeners.joinToString(":") { it.flattenToString() },
    )

    @After fun tearDown() { grant() }

    @Test fun `only granted listeners that are not connected are missing`() {
        grant()
        assertTrue(NotificationListenerReconnect.missing(context).isEmpty())
        grant(calls)
        assertEquals(listOf(calls), NotificationListenerReconnect.missing(context))
        grant(calls, spoken)
        assertEquals(listOf(calls, spoken), NotificationListenerReconnect.missing(context))
    }

    @Test fun `every attempt changes the unused component and never a listener`() {
        val packages = context.packageManager
        val trigger = ComponentName(context, ListenerRebindTrigger::class.java)
        val seen = List(3) {
            NotificationListenerReconnect.reconnect(context, listOf(calls, spoken))
            packages.getComponentEnabledSetting(trigger)
        }
        assertEquals(
            listOf(
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            ),
            seen,
        )
        listOf(calls, spoken).forEach {
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, packages.getComponentEnabledSetting(it))
        }
    }

    @Test fun `attempts start soon and become rare`() {
        val schedule = ListenerReconnectSchedule()
        val delays = mutableListOf(schedule.nextCheckDelayMs())
        repeat(5) {
            assertTrue(schedule.onCheck(missing = true))
            delays += schedule.nextCheckDelayMs()
        }
        assertEquals(listOf(10_000L, 30_000L, 60_000L, 300_000L, 1_800_000L, 1_800_000L), delays)
    }

    @Test fun `stuck only after two failed attempts and cleared by a connection`() {
        val schedule = ListenerReconnectSchedule()
        schedule.onCheck(missing = true)
        schedule.onCheck(missing = true)
        assertFalse(schedule.isStuck)
        schedule.onCheck(missing = true)
        assertTrue(schedule.isStuck)
        assertFalse(schedule.onCheck(missing = false))
        assertFalse(schedule.isStuck)
        assertEquals(300_000L, schedule.nextCheckDelayMs())
    }
}
