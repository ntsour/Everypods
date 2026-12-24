package io.automated.ventures.everypods.presentation.viewmodel

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.automated.ventures.everypods.billing.BillingManager
import io.automated.ventures.everypods.billing.FOSSBillingProvider
import io.automated.ventures.everypods.bluetooth.AACPManager
import io.automated.ventures.everypods.data.AirPodsNotifications
import io.automated.ventures.everypods.data.ControlCommandRepository
import io.automated.ventures.everypods.services.AirPodsService
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.isActive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AirPodsViewModelLifetimeTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val created = mutableListOf<AirPodsViewModel>()
    private var boundService by mutableStateOf<AirPodsService?>(null)

    @Before fun setUp() {
        BillingManager.provider = FOSSBillingProvider(app)
    }

    private fun service() = mockk<AirPodsService>(relaxed = true).also {
        every { it.aacpManager } returns AACPManager()
        every { it.airpodsInstance } returns null
        every { it.device } returns null
    }

    private fun openScreen(): ActivityController<ComponentActivity> {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        controller.get().setContent {
            rememberViewModelFor(boundService) { service ->
                AirPodsViewModel(
                    service = service,
                    sharedPreferences = app.getSharedPreferences("settings", Context.MODE_PRIVATE),
                    controlRepo = ControlCommandRepository(service.aacpManager),
                    appContext = app,
                ).also(created::add)
            }
        }
        shadowOf(app.mainLooper).idle()
        return controller
    }

    private fun receivers() = shadowOf(app).registeredReceivers
        .count { it.intentFilter.hasAction(AirPodsNotifications.EQ_DATA) }

    private fun running() = created.filter { it.viewModelScope.isActive }

    @Test fun `opening and closing leaves only the open screen running`() {
        boundService = service()
        repeat(3) { openScreen().pause().stop().destroy() }
        assertEquals(3, created.size)
        assertEquals(0, receivers())
        assertTrue(running().isEmpty())

        openScreen()

        assertEquals(1, receivers())
        assertEquals(listOf(created.last()), running())
    }

    @Test fun `rebinding to a new service clears the old ViewModel`() {
        boundService = service()
        openScreen()

        boundService = null
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        shadowOf(app.mainLooper).idle()
        assertFalse(created.single().viewModelScope.isActive)
        assertEquals(0, receivers())

        boundService = service()
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        shadowOf(app.mainLooper).idle()
        assertEquals(2, created.size)
        assertEquals(1, receivers())
        assertEquals(listOf(created.last()), running())
    }
}
