package io.automated.ventures.everypods.services

import android.Manifest
import android.app.Application
import android.app.Service
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AirPodsServicePermissionTest {
    @Test
    fun `stops instead of crashing when restarted without the Bluetooth permission`() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .denyPermissions(Manifest.permission.BLUETOOTH_CONNECT)

        val controller = Robolectric.buildService(AirPodsService::class.java).create()
        val service = controller.get()

        assertTrue(shadowOf(service).isStoppedBySelf)
        assertEquals(Service.START_NOT_STICKY, service.onStartCommand(null, 0, 1))
        controller.destroy()
    }
}
