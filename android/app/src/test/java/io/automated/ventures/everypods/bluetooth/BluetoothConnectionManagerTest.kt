package io.automated.ventures.everypods.bluetooth

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BluetoothConnectionManagerTest {
    @After fun cleanUp() = BluetoothConnectionManager.clearCurrentConnection()

    @Test fun `delayed disconnect generation cannot clear replacement socket`() {
        val firstSocket = mockk<BluetoothSocket>(relaxed = true)
        val secondSocket = mockk<BluetoothSocket>(relaxed = true)
        val device = mockk<BluetoothDevice> { every { address } returns "00:11:22:33:44:55" }

        val oldGeneration = BluetoothConnectionManager.setCurrentConnection(firstSocket, device)
        val replacementGeneration = BluetoothConnectionManager.setCurrentConnection(secondSocket, device)

        assertTrue(replacementGeneration > oldGeneration)
        assertFalse(BluetoothConnectionManager.clearCurrentConnectionIfGeneration(oldGeneration))
        assertSame(secondSocket, BluetoothConnectionManager.getCurrentSocket())
        verify(exactly = 0) { secondSocket.close() }
    }

    @Test fun `disconnect broadcast remains valid after its own socket was already cleared`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val device = mockk<BluetoothDevice> { every { address } returns "00:11:22:33:44:55" }
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)

        assertTrue(BluetoothConnectionManager.clearCurrentConnectionIfGeneration(generation))
        assertNull(BluetoothConnectionManager.getCurrentSocket())
        assertTrue(BluetoothConnectionManager.isCurrentConnectionGeneration(generation))

        val laterSocket = mockk<BluetoothSocket>(relaxed = true)
        BluetoothConnectionManager.setCurrentConnection(laterSocket, device)
        assertFalse(BluetoothConnectionManager.isCurrentConnectionGeneration(generation))
        assertSame(laterSocket, BluetoothConnectionManager.getCurrentSocket())
    }

    private val device = mockk<BluetoothDevice> { every { address } returns "00:11:22:33:44:55" }

    @Test fun `getters do not depend on any monitor`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)
        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = Thread {
            synchronized(BluetoothConnectionManager) {
                held.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }.also { it.isDaemon = true; it.start() }
        try {
            assertTrue(held.await(2, TimeUnit.SECONDS))
            val result = AtomicReference<Triple<Any?, Long, Boolean>>()
            val reader = Thread {
                result.set(Triple(
                    BluetoothConnectionManager.getCurrentSocket(),
                    BluetoothConnectionManager.connectionGeneration(),
                    BluetoothConnectionManager.isCurrentConnectionGeneration(generation),
                ))
            }.also { it.isDaemon = true; it.start() }
            reader.join(2_000)
            assertFalse("reader blocked on the monitor", reader.isAlive)
            assertEquals(Triple<Any?, Long, Boolean>(socket, generation, true), result.get())
        } finally {
            release.countDown()
            holder.join(2_000)
        }
    }

    @Test fun `current returns socket and generation from one snapshot`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)
        val snapshot = BluetoothConnectionManager.current()
        assertSame(socket, snapshot.socket)
        assertSame(device, snapshot.device)
        assertEquals(generation, snapshot.generation)
    }

    @Test fun `clearCurrentConnectionIfGeneration clears and closes only the matching generation`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)

        assertFalse(BluetoothConnectionManager.clearCurrentConnectionIfGeneration(generation + 1))
        assertSame(socket, BluetoothConnectionManager.getCurrentSocket())
        verify(exactly = 0) { socket.close() }

        assertTrue(BluetoothConnectionManager.clearCurrentConnectionIfGeneration(generation))
        assertNull(BluetoothConnectionManager.getCurrentSocket())
        assertNull(BluetoothConnectionManager.current().device)
        verify(exactly = 1) { socket.close() }
    }

    @Test fun `clearCurrentConnectionIf requires the same socket and generation`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val other = mockk<BluetoothSocket>(relaxed = true)
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)

        assertFalse(BluetoothConnectionManager.clearCurrentConnectionIf(other, generation))
        assertFalse(BluetoothConnectionManager.clearCurrentConnectionIf(socket, generation + 1))
        assertSame(socket, BluetoothConnectionManager.getCurrentSocket())
        verify(exactly = 0) { socket.close() }

        assertTrue(BluetoothConnectionManager.clearCurrentConnectionIf(socket, generation))
        assertNull(BluetoothConnectionManager.getCurrentSocket())
        verify(exactly = 1) { socket.close() }
    }

    @Test fun `isLive is false once the connection is cleared even though the generation is kept`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)
        assertTrue(BluetoothConnectionManager.isLive(generation))

        assertTrue(BluetoothConnectionManager.clearCurrentConnectionIfGeneration(generation))
        assertTrue(BluetoothConnectionManager.isCurrentConnectionGeneration(generation))
        assertFalse(BluetoothConnectionManager.isLive(generation))

        val next = BluetoothConnectionManager.setCurrentConnection(mockk(relaxed = true), device)
        assertFalse(BluetoothConnectionManager.isLive(generation))
        assertTrue(BluetoothConnectionManager.isLive(next))
    }
}
