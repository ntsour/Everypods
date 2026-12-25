/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.utils

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import io.automated.ventures.everypods.utils.Autostart.Phone
import io.automated.ventures.everypods.utils.Autostart.Starts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutostartTest {
    private val app: Application = ApplicationProvider.getApplicationContext()
    private val minute = 60_000L
    private val day = 24 * 60 * minute
    private val now = 100 * day

    private fun updated(agoMs: Long) = Phone(now, sinceBootMs = day, bootCount = 5, installedAtMs = day, updatedAtMs = now - agoMs)
    private fun restarted(agoMs: Long) = Phone(now, sinceBootMs = agoMs, bootCount = 5, installedAtMs = day, updatedAtMs = 2 * day)

    @After fun reset() { Autostart.appOpened = false }

    @Test fun `an update without a start is noticed after a minute`() {
        val before = Starts(updateMs = 2 * day, boot = 5)
        assertNull(Autostart.missedStart(updated(minute / 2), before))
        assertEquals("update ${now - 2 * minute}", Autostart.missedStart(updated(2 * minute), before))
        assertNull(Autostart.missedStart(updated(2 * minute), Starts(updateMs = now - 2 * minute, boot = 5)))
    }

    @Test fun `a first install is not an update`() {
        val phone = updated(2 * minute).copy(installedAtMs = now - 2 * minute)
        assertNull(Autostart.missedStart(phone, Starts(0, -1)))
    }

    @Test fun `a restart without a start is noticed after five minutes`() {
        val before = Starts(updateMs = 2 * day, boot = 4)
        assertNull(Autostart.missedStart(restarted(4 * minute), before))
        assertEquals("boot 5", Autostart.missedStart(restarted(6 * minute), before))
        assertNull(Autostart.missedStart(restarted(6 * minute), Starts(updateMs = 2 * day, boot = 5)))
    }

    @Test fun `a restart before the update is not judged`() {
        assertNull(Autostart.missedStart(updated(2 * minute), Starts(updateMs = now - 2 * minute, boot = -1)))
    }

    @Test fun `a broadcast let through by opening the app is no start`() {
        assertTrue(Autostart.countsAsBootStart(appOpenedFirst = false, sinceBootMs = 30 * minute))
        assertTrue(Autostart.countsAsBootStart(appOpenedFirst = true, sinceBootMs = minute))
        assertFalse(Autostart.countsAsBootStart(appOpenedFirst = true, sinceBootMs = 30 * minute))
    }

    private fun updatePackage() {
        val info = shadowOf(app.packageManager).getInternalMutablePackageInfo(app.packageName)
        info.firstInstallTime = 1L
        info.lastUpdateTime = System.currentTimeMillis() - 2 * minute
    }

    @Test fun `on a Xiaomi a missed start warns until the setting was opened`() {
        ShadowBuild.setManufacturer("Xiaomi")
        updatePackage()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(10))
        assertTrue(Autostart.isBlocked(app))
        Autostart.openSettings(app)
        assertFalse(Autostart.isBlocked(app))
    }

    @Test fun `a recorded start is no problem and other phones are never warned`() {
        updatePackage()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(java.time.Duration.ofMinutes(10))
        ShadowBuild.setManufacturer("Google")
        assertFalse(Autostart.isBlocked(app))
        ShadowBuild.setManufacturer("Xiaomi")
        assertTrue(Autostart.isBlocked(app))
        Autostart.recordStart(app, Intent.ACTION_MY_PACKAGE_REPLACED)
        assertFalse(Autostart.isBlocked(app))
    }
}
