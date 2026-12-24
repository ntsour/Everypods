package io.automated.ventures.everypods.bluetooth

import android.app.Application
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION
import io.automated.ventures.everypods.data.ControlCommandRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread

/** Every reader gets the latest value of a control command, whoever changed it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ControlCommandStatusTest {
    private val manager = AACPManager()
    private val repository = ControlCommandRepository(manager)

    private fun airPodsReport(identifier: ControlCommandIdentifiers, vararg value: Int) {
        val padded = ByteArray(4) { value.getOrElse(it) { 0 }.toByte() }
        manager.receivePacket(byteArrayOf(4, 0, 4, 0, 9, 0, identifier.value) + padded)
    }

    private fun assertEveryReaderGets(identifier: ControlCommandIdentifiers, vararg expected: Int) {
        val bytes = expected.toList()
        fun ByteArray?.ints() = this?.map { it.toInt() }
        assertEquals(bytes, manager.getControlCommandStatus(identifier)?.value.ints())
        assertEquals(bytes, repository.getValue(identifier).ints())
        assertEquals(bytes, repository.getMap()[identifier].ints())
        assertEquals(1, manager.controlCommandStatusList.count { it.identifier == identifier })
    }

    @Test fun `a changed value replaces the old one`() {
        airPodsReport(LISTENING_MODE, 2)
        airPodsReport(LISTENING_MODE, 3)
        assertEveryReaderGets(LISTENING_MODE, 3)
        airPodsReport(LISTENING_MODE, 4)
        assertEveryReaderGets(LISTENING_MODE, 4)
    }

    @Test fun `a repeated value is stored once`() {
        repeat(3) { airPodsReport(LISTENING_MODE, 2) }
        assertEveryReaderGets(LISTENING_MODE, 2)
    }

    @Test fun `going back to an earlier value is seen`() {
        for (mode in listOf(2, 3, 2)) airPodsReport(LISTENING_MODE, mode)
        assertEveryReaderGets(LISTENING_MODE, 2)
    }

    @Test fun `changing one command leaves the others alone`() {
        airPodsReport(CALL_MANAGEMENT_CONFIG, 0, 3)
        airPodsReport(LISTENING_MODE, 2)
        airPodsReport(CALL_MANAGEMENT_CONFIG, 0, 2)
        assertEveryReaderGets(CALL_MANAGEMENT_CONFIG, 0, 2)
        assertEveryReaderGets(LISTENING_MODE, 2)
    }

    @Test fun `ownership follows every handover on one connection`() {
        for (owned in listOf(1, 0, 1, 0)) {
            manager.sendControlCommand(OWNS_CONNECTION.value, owned)
            assertEveryReaderGets(OWNS_CONNECTION, owned)
            assertEquals(owned == 1, manager.owns)
        }
        airPodsReport(OWNS_CONNECTION, 1)
        assertEveryReaderGets(OWNS_CONNECTION, 1)
        assertTrue(manager.owns)
    }

    @Test fun `a listener that reads the store gets the value it was told about`() {
        val read = mutableListOf<Int?>()
        repository.observe(LISTENING_MODE) { read += repository.getValue(LISTENING_MODE)?.first()?.toInt() }
        airPodsReport(LISTENING_MODE, 2)
        airPodsReport(LISTENING_MODE, 3)
        assertEquals(listOf<Int?>(2, 3), read.distinct())
    }

    @Test fun `a disconnect forgets values and the next connection starts fresh`() {
        airPodsReport(LISTENING_MODE, 2)
        airPodsReport(OWNS_CONNECTION, 1)

        manager.disconnected()
        assertNull(manager.getControlCommandStatus(LISTENING_MODE))
        assertNull(manager.getControlCommandStatus(OWNS_CONNECTION))
        assertTrue(repository.getMap().isEmpty())
        assertFalse(manager.owns)

        airPodsReport(LISTENING_MODE, 3)
        assertEveryReaderGets(LISTENING_MODE, 3)
        assertNull(manager.getControlCommandStatus(OWNS_CONNECTION))
    }

    @Test fun `reading while other threads write is safe`() {
        val failures = ConcurrentLinkedQueue<Throwable>()
        val start = CountDownLatch(1)
        val commands = ControlCommandIdentifiers.entries
        fun worker(block: (Int) -> Unit) = thread {
            start.await()
            try { repeat(2_000, block) } catch (t: Throwable) { failures += t }
        }
        val workers = listOf(
            worker { manager.sendControlCommand(commands[it % commands.size].value, it % 2) },
            worker { manager.sendControlCommand(commands[it % commands.size].value, it % 3) },
            worker { if (it % 50 == 0) manager.disconnected() },
            worker { repository.getMap(); manager.controlCommandStatusList.forEach { s -> s.value.size } },
            worker { repository.getValue(commands[it % commands.size]) },
        )
        start.countDown()
        workers.forEach { it.join() }

        assertEquals(emptyList<Throwable>(), failures.toList())
        val stored = manager.controlCommandStatusList.map { it.identifier }
        assertEquals(stored.distinct(), stored)
    }

    @Test fun `copying the values while the only one is cleared is safe`() {
        val failures = ConcurrentLinkedQueue<Throwable>()
        val writer = thread {
            repeat(50_000) {
                airPodsReport(LISTENING_MODE, 2)
                manager.disconnected()
            }
        }
        while (writer.isAlive) {
            try { manager.controlCommandStatusList } catch (e: NoSuchElementException) { failures += e }
        }
        writer.join()
        assertEquals(0, failures.size)
    }
}
