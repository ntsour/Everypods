package io.automated.ventures.everypods.utils

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CallAudioStateTest {
    // AudioManager's mode constants.
    private val modeNormal = 0
    private val modeRingtone = 1
    private val modeInCommunication = 3

    private class FakePlatform : CallAudioState.Platform {
        @Volatile var mode = 0
        @Volatile var permitted = true
        @Volatile var telecom = false
        @Volatile var telecomFailure: RuntimeException? = null
        @Volatile var music = false
        @Volatile var musicFailure: RuntimeException? = null
        /** While set, a playback read blocks here, like isMusicActive during an audio HAL stall. */
        @Volatile var musicGate: CountDownLatch? = null
        val telecomReads = AtomicInteger()
        val musicReads = AtomicInteger()
        val calls = mutableListOf<String>()

        override fun audioMode(): Int { calls += "mode"; return mode }
        override fun phoneStatePermitted() = permitted
        override fun telecomInCall(): Boolean {
            telecomReads.incrementAndGet()
            telecomFailure?.let { throw it }
            return telecom
        }
        override fun musicActive(): Boolean {
            musicReads.incrementAndGet()
            musicGate?.await(10, TimeUnit.SECONDS)
            musicFailure?.let { throw it }
            return music
        }
    }

    /** Holds work until the test runs it, so a test can tell what ran on the caller. */
    private class ManualExecutor : Executor {
        val queue = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) { queue += command }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private val platform = FakePlatform()
    private val manual = ManualExecutor()
    private val telecomChanges = mutableListOf<Boolean>()
    private val state = CallAudioState(manual, platform) { telecomChanges += it }
    private val thread = Executors.newSingleThreadExecutor()

    @After fun stopThread() {
        platform.musicGate?.countDown()
        thread.shutdownNow()
    }

    @Test fun `the mode is normal until the seed read lands, which registers first and reports it`() {
        val seeded = mutableListOf<Int>()
        platform.mode = modeInCommunication
        state.start(register = { platform.calls += "register" }) { seeded += it }
        assertEquals(modeNormal, state.audioMode)
        assertTrue(platform.calls.isEmpty())  // nothing on the caller's thread

        manual.runAll()
        assertEquals(listOf("register", "mode"), platform.calls)
        assertEquals(modeInCommunication, state.audioMode)
        assertEquals(listOf(modeInCommunication), seeded)
    }

    @Test fun `a listener report beats a seed read that lands after it`() {
        val seeded = mutableListOf<Int>()
        state.start { seeded += it }
        state.onModeChanged(modeRingtone)
        platform.mode = modeNormal  // read before the report, landing after it
        manual.runAll()
        assertEquals(modeRingtone, state.audioMode)
        assertTrue(seeded.isEmpty())

        state.onModeChanged(modeInCommunication)
        assertEquals(modeInCommunication, state.audioMode)
    }

    @Test fun `a failed registration still seeds the mode`() {
        platform.mode = modeRingtone
        state.start(register = { throw IllegalStateException("no audio service") })
        manual.runAll()
        assertEquals(modeRingtone, state.audioMode)
    }

    @Test fun `telecom is read on the worker and requests during a read queue only one more`() {
        platform.telecom = true
        repeat(3) { state.refreshTelecom() }
        assertEquals(0, platform.telecomReads.get())
        assertEquals(1, manual.queue.size)
        assertFalse(state.telecomInCall)

        manual.runAll()
        assertEquals(2, platform.telecomReads.get())
        assertTrue(state.telecomInCall)

        state.refreshTelecom()
        manual.runAll()
        assertEquals(3, platform.telecomReads.get())
    }

    @Test fun `a telecom change is reported once per change`() {
        platform.telecom = true
        state.refreshTelecom(); manual.runAll()
        state.refreshTelecom(); manual.runAll()
        platform.telecom = false
        state.refreshTelecom(); manual.runAll()
        assertEquals(listOf(true, false), telecomChanges)
    }

    @Test fun `without phone-state permission telecom is not in a call and is not read`() {
        platform.permitted = false
        platform.telecom = true
        state.refreshTelecom(); manual.runAll()
        assertFalse(state.telecomInCall)
        assertEquals(0, platform.telecomReads.get())
    }

    @Test fun `a failing telecom read counts as not in a call and the next one still runs`() {
        platform.telecomFailure = SecurityException("denied")
        state.refreshTelecom(); manual.runAll()
        assertFalse(state.telecomInCall)

        platform.telecomFailure = null
        platform.telecom = true
        state.refreshTelecom(); manual.runAll()
        assertTrue(state.telecomInCall)
    }

    @Test fun `a peer read returns the platform state and updates the telecom cache`() {
        val peers = CallAudioState(thread, platform) { telecomChanges += it }
        platform.telecom = true
        platform.music = true
        assertEquals(CallAudioState.PeerReading(true, true, true), peers.readForPeers(2_000))
        assertTrue(peers.telecomInCall)
        assertEquals(listOf(true), telecomChanges)

        platform.permitted = false
        assertEquals(CallAudioState.PeerReading(false, false, true), peers.readForPeers(2_000))
    }

    @Test fun `a playback read that fails is unknown, not idle`() {
        val peers = CallAudioState(thread, platform)
        platform.musicFailure = IllegalStateException("dead object")
        assertEquals(CallAudioState.PeerReading(true, false, null), peers.readForPeers(2_000))
    }

    @Test fun `a stalled read gives up in time, is shared while it hangs, and a later read is fresh`() {
        val peers = CallAudioState(thread, platform)
        val gate = CountDownLatch(1)
        platform.musicGate = gate

        val started = System.nanoTime()
        assertNull(peers.readForPeers(50))
        assertNull(peers.readForPeers(50))
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 2_000)
        assertEquals(1, platform.musicReads.get())  // the second caller joined the hung read

        platform.musicGate = null
        platform.music = true
        gate.countDown()
        var reading: CallAudioState.PeerReading? = null
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (reading == null && System.nanoTime() < deadline) reading = peers.readForPeers(500)
        assertNotNull(reading)
        assertEquals(true, reading!!.musicActive)
    }

    @Test fun `with the worker shut down nothing throws and peer reads are unknown`() {
        val peers = CallAudioState(thread, platform)
        thread.shutdown()
        peers.refreshTelecom()
        peers.start()
        assertNull(peers.readForPeers(50))
        assertFalse(peers.telecomInCall)
    }
}
