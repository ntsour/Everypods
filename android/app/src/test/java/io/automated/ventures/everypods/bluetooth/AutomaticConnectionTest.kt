package io.automated.ventures.everypods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers.AUTOMATIC_CONNECTION_CONFIG
import io.mockk.every
import io.mockk.mockk
import java.io.ByteArrayOutputStream
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutomaticConnectionTest {
    private val prefs = ApplicationProvider.getApplicationContext<Application>()
        .getSharedPreferences("settings", Context.MODE_PRIVATE)

    @After fun tearDown() = BluetoothConnectionManager.clearCurrentConnection()

    @Test fun `switches the setting off on the AirPods without any screen`() {
        val sent = ByteArrayOutputStream()
        val socket = mockk<BluetoothSocket>(relaxed = true)
        every { socket.isConnected } returns true
        every { socket.outputStream } returns sent
        BluetoothConnectionManager.setCurrentConnection(socket, mockk<BluetoothDevice>(relaxed = true))
        prefs.edit().putBoolean("automatic_connection_ctrl_cmd", true).commit()

        val manager = AACPManager()
        AutomaticConnection.enforceOff(prefs, manager)

        assertArrayEquals(byteArrayOf(4, 0, 4, 0, 9, 0, 0x20, 2, 0, 0, 0), sent.toByteArray())
        assertArrayEquals(byteArrayOf(2), manager.getControlCommandStatus(AUTOMATIC_CONNECTION_CONFIG)?.value)
        assertFalse(prefs.getBoolean("automatic_connection_ctrl_cmd", true))
    }
}
