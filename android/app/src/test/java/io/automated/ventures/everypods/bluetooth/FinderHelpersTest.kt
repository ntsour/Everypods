package io.automated.ventures.everypods.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos

class FinderHelpersTest {
    private fun turn(rssiAt: (Int) -> Int) = TurnScan().apply {
        for (deg in 0 until 360 step 5) add(deg.toFloat(), rssiAt(deg))
    }

    @Test
    fun turn_findsTheStrongestDirection() {
        val best = turn { (-65 + 5 * cos(Math.toRadians(it - 100.0))).toInt() }.result()!!
        assertTrue("found $best", abs(TurnScan.relative(best, 100f)) <= 30f)
    }

    @Test
    fun turn_findsNothingInAFlatSignal() = assertNull(turn { -65 }.result())

    @Test
    fun turn_worksWithFewReadings() {
        val scan = TurnScan()
        for (deg in 0 until 360 step 30) scan.add(deg.toFloat(), (-60 + 5 * cos(Math.toRadians(deg - 200.0))).toInt())
        assertTrue(abs(TurnScan.relative(scan.result()!!, 200f)) <= 30f)
    }

    @Test
    fun turn_needsTheWholeTurn() {
        val scan = TurnScan()
        for (deg in 0 until 180 step 5) scan.add(deg.toFloat(), -60)
        assertTrue(scan.progress < 1f)
        assertNull(scan.result())
    }

    @Test
    fun relative_takesTheShortWayRound() {
        assertEquals(20f, TurnScan.relative(10f, 350f))
        assertEquals(-20f, TurnScan.relative(350f, 10f))
    }

    @Test
    fun chirp_neverPlaysInAnEar() {
        assertEquals(AirPodsChirp.State.WORN, AirPodsChirp.obstacleFor(listOf(1, 0), true))
        assertEquals(AirPodsChirp.State.WORN, AirPodsChirp.obstacleFor(listOf(0, 2), true))
        assertEquals(AirPodsChirp.State.IN_CASE, AirPodsChirp.obstacleFor(listOf(2, 2), true))
        assertEquals(AirPodsChirp.State.NOT_CONNECTED, AirPodsChirp.obstacleFor(listOf(1, 1), false))
        assertNull(AirPodsChirp.obstacleFor(listOf(1, 2), true))
        assertTrue(AirPodsChirp.rampVolume(0L) < 0.1f)
    }

    @Test
    fun trace_neverShowsTheKeys() {
        val header = byteArrayOf(4, 0, 4, 0)
        assertFalse("AB" in AACPManager.traceHex(header + byteArrayOf(0x31, 0, 2) + ByteArray(40) { 0xAB.toByte() }))
        assertEquals("04 00 04 00 06 00", AACPManager.traceHex(header + byteArrayOf(6, 0)))
    }

    @Test
    fun place_isOnlyKeptWhileThePhoneIsStillThere() {
        assertTrue(LastHeard.isPlaceValid(1_000L, 20_000L))
        assertFalse(LastHeard.isPlaceValid(1_000L, 1_000L + LastHeard.PLACE_VALID_MS + 1))
        assertFalse(LastHeard.isPlaceValid(0L, 1_000L))
    }
}
