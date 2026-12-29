package io.automated.ventures.everypods.bluetooth

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProximitySignalPipelineTest {



    @Test
    fun scoreFromRssi_midRangeDropIsPunchy() {
        val at57 = ProximityBands.scoreFromRssi(-57f)
        val at63 = ProximityBands.scoreFromRssi(-63f)
        val drop = at57 - at63
        assertTrue(
            "6 dB mid-apartment drop should move radar a lot (got drop=$drop)",
            drop >= 12,
        )
    }

    @Test
    fun scoreFromRssi_apartmentSpanUsesMostOfRadar() {
        val nearCorner = ProximityBands.scoreFromRssi(-44f)
        val farCorner = ProximityBands.scoreFromRssi(-74f)
        val span = nearCorner - farCorner
        assertTrue(
            "apartment corner-to-corner should use a large share of the radar (got span=$span)",
            span >= 55,
        )
        // Old -100..-45 mapping gave only ~36 points for -55..-75
        val oldStyleSpan = ((((-55f + 100f) / 55f) * 100f) - (((-75f + 100f) / 55f) * 100f)).toInt()
        assertTrue(span > oldStyleSpan)
    }

    @Test
    fun medianOf_oddAndEvenWindows() {
        assertEquals(5f, DeviceSignalTracker.medianOf(listOf(1, 5, 9)))
        assertEquals(6.5f, DeviceSignalTracker.medianOf(listOf(4, 9, 5, 8)))
    }

    @Test
    fun spikeReject_requiresConfirmation() {
        val tracker = DeviceSignalTracker()
        var t = 1_000L
        repeat(5) {
            tracker.push(-65, txPower = null, nowMs = t)
            t += 200L
        }
        val before = tracker.push(-65, null, t).smoothedRssi
        t += 200L
        val spiked = tracker.push(-25, null, t)
        assertTrue(
            "single spike should be rejected or heavily limited",
            kotlin.math.abs(spiked.smoothedRssi - before) < 15f
        )
        var settled = spiked
        repeat(5) { // the change lasts a second: it is real
            t += 200L
            settled = tracker.push(-25, null, t)
        }
        assertTrue(
            "confirmed spike should pull smoothed RSSI upward",
            settled.smoothedRssi > before + 5f
        )
    }

    @Test
    fun bandHysteresis_sameRoomThroughWallAndBack() {
        var band = RoomBand.SEARCHING
        // SAME_ROOM_LOW=-56 → enter Same room with -54
        band = DeviceSignalTracker.updateBand(band, -54f, pathLossDb = null)
        assertEquals(RoomBand.SAME_ROOM, band)

        // Exit low = -59; stay inside hysteresis
        band = DeviceSignalTracker.updateBand(band, -58f, null)
        assertEquals("should stay SAME_ROOM inside exit hysteresis", RoomBand.SAME_ROOM, band)

        band = DeviceSignalTracker.updateBand(band, -60f, null)
        assertEquals(RoomBand.NEXT_ROOM, band)

        band = DeviceSignalTracker.updateBand(band, -80f, null)
        assertEquals(RoomBand.FARTHER, band)

        // NEXT_ROOM enter from far = -72
        band = DeviceSignalTracker.updateBand(band, -71f, null)
        assertEquals(RoomBand.NEXT_ROOM, band)

        // SAME_ROOM enter from next = -53
        band = DeviceSignalTracker.updateBand(band, -52f, null)
        assertEquals(RoomBand.SAME_ROOM, band)

        band = DeviceSignalTracker.updateBand(band, -46f, null)
        assertEquals(RoomBand.RIGHT_HERE, band)

        // RIGHT_HERE exit = -51
        band = DeviceSignalTracker.updateBand(band, -50f, null)
        assertEquals(RoomBand.RIGHT_HERE, band)
        band = DeviceSignalTracker.updateBand(band, -52f, null)
        assertEquals(RoomBand.SAME_ROOM, band)
    }

    @Test
    fun trend_classifiesCloserFartherStable() {
        val tracker = DeviceSignalTracker()
        var t = 10_000L
        repeat(4) {
            val snap = tracker.push(-88, null, t)
            t += 300L
            if (it == 3) assertEquals(RoomBand.FARTHER, snap.band)
        }
        var lastTrend = SignalTrend.STABLE
        for (rssi in listOf(-82, -76, -70, -64, -58, -52, -48)) {
            lastTrend = tracker.push(rssi, null, t).trend
            t += 500L
        }
        assertEquals(SignalTrend.CLOSER, lastTrend)

        for (rssi in listOf(-52, -60, -68, -76, -84, -90)) {
            lastTrend = tracker.push(rssi, null, t).trend
            t += 500L
        }
        assertEquals(SignalTrend.FARTHER, lastTrend)
    }


    @Test
    fun trend_farBand_respondsToSmallDeltas() {
        val tracker = DeviceSignalTracker()
        var t = 20_000L
        // Settle in FARTHER (~-90)
        repeat(8) {
            tracker.push(-90, null, t)
            t += 400L
        }
        // Slow walk closer with ~0.7 dB steps — under near threshold but over FAR 0.6
        var last = SignalTrend.STABLE
        for (rssi in listOf(-89, -88, -87, -86, -85, -84, -83, -82)) {
            last = tracker.push(rssi, null, t).trend
            t += 450L
        }
        assertEquals(SignalTrend.CLOSER, last)
    }

    @Test
    fun pathLoss_nudgesNearEdge() {
        val band = DeviceSignalTracker.updateBand(
            current = RoomBand.SAME_ROOM,
            rssi = -55f,
            pathLossDb = 75f,
        )
        assertEquals(RoomBand.NEXT_ROOM, band)

        val closer = DeviceSignalTracker.updateBand(
            current = RoomBand.SAME_ROOM,
            rssi = -56f,
            pathLossDb = 40f,
        )
        assertEquals(RoomBand.RIGHT_HERE, closer)
    }

    @Test
    fun missingTxPower_isNotAPower() {
        assertEquals(null, ProximityBands.validTxPower(127))
        assertEquals(-7, ProximityBands.validTxPower(-7))
        // Near the edge of two zones, where a bogus path loss used to push it one zone out.
        val snap = DeviceSignalTracker().push(-47, 127, 1_000L)
        assertEquals(null, snap.pathLossDb)
        assertEquals(RoomBand.RIGHT_HERE, snap.band)
    }

    @Test
    fun trend_staysStableInNoiseWhileStandingStill() {
        val random = java.util.Random(7)
        val tracker = DeviceSignalTracker()
        val total = 4_000
        val moving = (1..total).count {
            tracker.push((-65 + 4 * random.nextGaussian()).toInt(), null, it * 250L).trend != SignalTrend.STABLE
        }
        assertTrue("showed a direction $moving of $total times", moving < total / 10)
    }

    @Test
    fun smoothing_lagsTheSameAtAnyReportRate() {
        fun lagMs(periodMs: Long): Long {
            val tracker = DeviceSignalTracker()
            var t = 0L
            repeat(30) { t += periodMs; tracker.push(-70, null, t) }
            val changed = t
            do { t += periodMs } while (tracker.push(-58, null, t).smoothedRssi < -60f)
            return t - changed
        }
        assertTrue(lagMs(150L) <= 2_000L)
        assertTrue(lagMs(1_000L) <= 3_000L)
    }

    @Test
    fun offset_movesTheZonesToThisPhone() {
        // This phone hears AirPods beside it at -54, 12 dB weaker than the reference one.
        val tracker = DeviceSignalTracker(ProximityBands.offsetFrom(-54f))
        assertEquals(RoomBand.RIGHT_HERE, tracker.push(-56, null, 1_000L).band)
        assertEquals(RoomBand.NEXT_ROOM, DeviceSignalTracker().push(-58, null, 1_000L).band)
    }

    @Test
    fun sparseReports_stillShowADirectionAndStayFound() {
        // As a Pixel 10 hears AirPods in an open case: about one report every 2.3 s.
        val tracker = DeviceSignalTracker()
        var t = 0L
        repeat(6) { t += 2_300L; tracker.push(-74, null, t) }
        assertTrue(tracker.lostAfterMs() > 2 * 2_300L)
        var last = SignalTrend.STABLE
        for (rssi in listOf(-71, -68, -65, -62, -59)) {
            t += 2_300L
            last = tracker.push(rssi, null, t).trend
        }
        assertEquals(SignalTrend.CLOSER, last)
    }

    @Test
    fun frequentReports_areLostSooner() {
        val tracker = DeviceSignalTracker()
        repeat(20) { tracker.push(-60, null, it * 200L) }
        assertEquals(ProximityBands.LOST_AFTER_MIN_MS, tracker.lostAfterMs())
    }
}
