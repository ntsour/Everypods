package io.automated.ventures.everypods.bluetooth

import android.app.Application
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE
import io.automated.ventures.everypods.data.ControlCommandRepository
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** An open screen subscribes once, so its subscription has to outlive an AirPods reconnect. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ControlCommandReconnectTest {
    private val manager = AACPManager()
    private val repository = ControlCommandRepository(manager)
    private val adaptive = 4
    private val transparency = 3

    private fun airPodsReport(mode: Int) =
        manager.receivePacket(byteArrayOf(4, 0, 4, 0, 9, 0, 0x0D, mode.toByte(), 0, 0, 0))

    @Test fun `an open screen gets the mode set after a reconnect`() {
        var shown = 0
        repository.observe(LISTENING_MODE) { shown = it[0].toInt() }
        airPodsReport(adaptive)
        assertEquals(adaptive, shown)

        manager.disconnected()
        airPodsReport(transparency)

        assertEquals(transparency, shown)
    }

    @Test fun `a closed screen gets nothing after a reconnect`() {
        var shown = 0
        val subscription = repository.observe(LISTENING_MODE) { shown = it[0].toInt() }
        airPodsReport(adaptive)
        repository.remove(LISTENING_MODE, subscription)

        manager.disconnected()
        airPodsReport(transparency)

        assertEquals(adaptive, shown)
    }

    @Test fun `values from before a disconnect are still forgotten`() {
        airPodsReport(adaptive)
        manager.disconnected()
        assertEquals(null, repository.getValue(LISTENING_MODE))
    }
}
