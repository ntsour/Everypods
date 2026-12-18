package io.automated.ventures.everypods.bluetooth.hrm

import org.junit.Assert.*
import org.junit.Test

class HeartRateContinuityTest {
    private var now = 100L
    private val sensor = HeartRateContinuity { now }

    @Test fun `freshness is monotonic and expires at five seconds`() {
        assertTrue(HeartRateContinuity.fresh(100, 5_099))
        assertFalse(HeartRateContinuity.fresh(100, 5_100))
        assertFalse(HeartRateContinuity.fresh(200, 100))
    }

    @Test fun `successful commands do not renew original deadline`() {
        sensor.beginOutage()
        assertEquals(60_100L, sensor.deadline)
        assertEquals(2_000L, sensor.nextDelay())
        now += 2_000
        sensor.commandAccepted()
        assertTrue(sensor.waitingForSample())
        now += 15_000
        assertFalse(sensor.waitingForSample())
        sensor.beginOutage()
        assertEquals(60_100L, sensor.deadline)
        assertEquals(4_000L, sensor.nextDelay())
        assertEquals(8_000L, sensor.nextDelay())
        now = 60_100
        assertTrue(sensor.expired())
        sensor.sampleAccepted()
        assertFalse(sensor.recovering)
        sensor.beginOutage()
        assertEquals(120_100L, sensor.deadline)
    }

    @Test fun `sensor silence on a live link holds without a deadline`() {
        sensor.beginHold()
        assertTrue(sensor.recovering)
        assertTrue(sensor.held)
        assertNull(sensor.deadline)
        now += 10 * 60_000
        assertFalse(sensor.expired())
        sensor.beginHold()
        assertNull(sensor.deadline)
        sensor.sampleAccepted()
        assertFalse(sensor.recovering)
    }

    @Test fun `link loss bounds a hold and reconnection reopens it`() {
        sensor.beginHold()
        sensor.beginOutage()
        assertFalse(sensor.held)
        assertEquals(60_100L, sensor.deadline)
        // A later silence report keeps the bounded deadline.
        sensor.beginHold()
        assertEquals(60_100L, sensor.deadline)
        now += 20_000
        sensor.linkRestored()
        assertTrue(sensor.held)
        assertNull(sensor.deadline)
        now += 120_000
        assertFalse(sensor.expired())
    }

    @Test fun `BLE consecutive failures reset only after stable advertising`() {
        val transport = HeartRateTransportContinuity { now }
        assertEquals(2_000L, transport.nextFailureDelay())
        now += 2_000
        transport.ready()
        now += 29_999
        transport.stable()
        assertFalse(transport.recovering)
        now++
        transport.stable()
        assertFalse(transport.recovering)
        assertEquals(2_000L, transport.nextFailureDelay())
        assertEquals(4_000L, transport.nextFailureDelay())
        assertEquals(8_000L, transport.nextFailureDelay())
        assertFalse(transport.exhausted())
        transport.nextFailureDelay()
        assertTrue(transport.exhausted())
    }

    @Test fun `monitor grace rejects changed device and expires at sixty seconds`() {
        val monitor = HeartRateMonitorWindow { now }
        monitor.start("airpods-a")
        assertTrue(monitor.suspend())
        assertFalse(monitor.suspend())
        assertFalse(monitor.canResume("airpods-b"))
        now += 59_999
        assertTrue(monitor.canResume("airpods-a"))
        now++
        assertTrue(monitor.expired())
        assertFalse(monitor.canResume("airpods-a"))
        monitor.clear()
        assertFalse(monitor.requested)
    }
}
