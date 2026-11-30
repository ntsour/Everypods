package io.automated.ventures.everypods.utils.peer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AirPodsKeysPacketTest {
    private val irk = ByteArray(16) { it.toByte() }
    private val enc = ByteArray(16) { (0xA0 + it).toByte() }

    @Test
    fun `round trip with both keys`() {
        val packet = AirPodsKeysPacket.encode(AirPodsKeysPacket.Keys(irk, enc))!!
        assertEquals(37, packet.size)
        assertEquals(0x03, packet[4].toInt())
        assertEquals(AirPodsKeysPacket.Keys(irk, enc), AirPodsKeysPacket.decode(packet))
    }

    @Test
    fun `one key only leaves the other as zeros and absent`() {
        val packet = AirPodsKeysPacket.encode(AirPodsKeysPacket.Keys(irk, null))!!
        assertTrue(packet.copyOfRange(21, 37).all { it == 0.toByte() })
        assertEquals(AirPodsKeysPacket.Keys(irk, null), AirPodsKeysPacket.decode(packet))
    }

    @Test
    fun `nothing to send without a 16-byte key`() {
        assertNull(AirPodsKeysPacket.encode(AirPodsKeysPacket.Keys(null, null)))
        assertNull(AirPodsKeysPacket.encode(AirPodsKeysPacket.Keys(ByteArray(8), null)))
    }

    @Test
    fun `malformed packets are rejected`() {
        val packet = AirPodsKeysPacket.encode(AirPodsKeysPacket.Keys(irk, enc))!!
        assertNull(AirPodsKeysPacket.decode(packet.copyOf(36)))
        assertNull(AirPodsKeysPacket.decode(packet.copyOf().also { it[4] = 0x04 }))
        assertNull(AirPodsKeysPacket.decode(packet.copyOf().also { it[4] = 0x00 }))
        assertFalse(AirPodsKeysPacket.isPacket(PeerBatteryPacket.HEADER + ByteArray(33)))
    }

    @Test
    fun `toString never shows key bytes`() {
        assertEquals("Keys(irk=true, enc=false)", AirPodsKeysPacket.Keys(irk, null).toString())
    }
}
