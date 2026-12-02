/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */

package io.automated.ventures.everypods.bluetooth.connection

import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import io.automated.ventures.everypods.bluetooth.BluetoothConnectionManager
import io.mockk.every
import io.mockk.mockk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class AacpInboxTest {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "test-aacp-inbox").apply { isDaemon = true } }

    @After fun tearDown() {
        executor.shutdownNow()
        BluetoothConnectionManager.clearCurrentConnection()
    }

    /** Blocks until everything queued so far has run. */
    private fun AacpInbox.drain() {
        val done = CountDownLatch(1)
        post { done.countDown() }
        assertTrue(done.await(2, TimeUnit.SECONDS))
    }

    @Test fun `packets from a stale generation are dropped`() {
        val current = AtomicLong(2L)
        val inbox = AacpInbox(executor) { it == current.get() }
        val seen = CopyOnWriteArrayList<Int>()

        inbox.submitPacket(1L, byteArrayOf(1)) { seen += it[0].toInt() }
        inbox.submitPacket(2L, byteArrayOf(2)) { seen += it[0].toInt() }
        inbox.drain()
        current.set(3L)
        inbox.submitPacket(2L, byteArrayOf(3)) { seen += it[0].toInt() }
        inbox.drain()

        assertEquals(listOf(2), seen.toList())
    }

    @Test fun `generation is rechecked when the packet runs not when it is queued`() {
        val gate = CountDownLatch(1)
        val current = AtomicLong(1L)
        val inbox = AacpInbox(executor) { it == current.get() }
        val seen = CopyOnWriteArrayList<Int>()

        inbox.post { gate.await(2, TimeUnit.SECONDS) }
        inbox.submitPacket(1L, byteArrayOf(9)) { seen += 9 }
        current.set(2L)
        gate.countDown()
        inbox.drain()

        assertTrue(seen.isEmpty())
    }

    @Test fun `posts and packets run in submission order`() {
        val inbox = AacpInbox(executor) { true }
        val order = CopyOnWriteArrayList<String>()

        inbox.post { order += "reset" }
        repeat(20) { i -> inbox.submitPacket(1L, byteArrayOf(i.toByte())) { order += "p$i" } }
        inbox.post { order += "disconnected" }
        inbox.drain()

        assertEquals(listOf("reset") + (0 until 20).map { "p$it" } + "disconnected", order.toList())
    }

    @Test fun `an exception in a packet does not stop later packets`() {
        val inbox = AacpInbox(executor) { true }
        val seen = CopyOnWriteArrayList<Int>()

        inbox.submitPacket(1L, byteArrayOf(1)) { throw IllegalStateException("bad packet") }
        inbox.post { throw Error("bad post") }
        inbox.submitPacket(1L, byteArrayOf(2)) { seen += 2 }
        inbox.drain()

        assertEquals(listOf(2), seen.toList())
    }

    @Test fun `callback can read connection state while another thread holds the old monitor`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val device = mockk<BluetoothDevice> { every { address } returns "00:11:22:33:44:55" }
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)
        val inbox = AacpInbox(executor)

        val held = CountDownLatch(1)
        val release = CountDownLatch(1)
        val holder = Thread {
            synchronized(BluetoothConnectionManager) {
                held.countDown()
                release.await(10, TimeUnit.SECONDS)
            }
        }.also { it.isDaemon = true; it.start() }
        assertTrue(held.await(2, TimeUnit.SECONDS))

        val callbackFinished = CountDownLatch(1)
        val readerTimedOut = AtomicBoolean(true)
        inbox.submitPacket(generation, byteArrayOf(1)) {
            val reader = Thread { BluetoothConnectionManager.connectionGeneration() }.also { it.isDaemon = true; it.start() }
            reader.join(2_000)
            readerTimedOut.set(reader.isAlive)
            callbackFinished.countDown()
        }
        try {
            assertTrue(callbackFinished.await(5, TimeUnit.SECONDS))
            assertFalse("connectionGeneration() blocked on a held monitor", readerTimedOut.get())
        } finally {
            release.countDown()
            holder.join(2_000)
        }
    }

    @Test fun `a packet submitted after its connection is cleared never runs after disconnected`() {
        val socket = mockk<BluetoothSocket>(relaxed = true)
        val device = mockk<BluetoothDevice> { every { address } returns "00:11:22:33:44:55" }
        val generation = BluetoothConnectionManager.setCurrentConnection(socket, device)
        val inbox = AacpInbox(executor) // production predicate
        val events = CopyOnWriteArrayList<String>()

        inbox.submitPacket(generation, byteArrayOf(1)) { events += "packet-before-clear" }
        inbox.drain()
        // Clearing keeps the generation number; the packet must still be refused.
        assertTrue(BluetoothConnectionManager.clearCurrentConnectionIf(socket, generation))
        inbox.post { events += "disconnected" }
        inbox.submitPacket(generation, byteArrayOf(2)) { events += "packet-after-clear" }
        inbox.drain()

        assertEquals(listOf("packet-before-clear", "disconnected"), events.toList())
    }
}
