package io.automated.ventures.everypods.utils

import io.automated.ventures.everypods.utils.peer.AirPodsKeysPacket
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AirPodsKeyRedactionTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private val irk = ByteArray(16) { (0xA0 + it).toByte() }
    private val enc = ByteArray(16) { (0xC0 + it).toByte() }
    private val battery = byteArrayOf(4, 0, 4, 0, 4, 0, 1, 2, 1, 0x50, 1, 1)
    private val response = byteArrayOf(4, 0, 4, 0, 0x31, 0, 2, 1, 0, 16, 0) + irk + byteArrayOf(4, 0, 16, 0) + enc
    private val toComputer = AirPodsKeysPacket.encode(AirPodsKeysPacket.Keys(irk, enc))!!

    private fun ByteArray.hex(separator: String) = joinToString(separator) { "%02X".format(it) }

    private fun assertNoKeys(text: String) {
        for (key in listOf(irk, enc)) for (part in listOf(key.copyOfRange(0, 3), key.copyOfRange(13, 16))) {
            for (separator in listOf("", " ")) {
                assertFalse(text, text.contains(part.hex(separator), ignoreCase = true))
            }
        }
    }

    @Test fun `packets with keys are never written as hex`() {
        for (packet in listOf(response, battery + response, toComputer)) {
            assertTrue(AirPodsKeyRedaction.hasKeys(packet))
            assertNoKeys(AirPodsKeyRedaction.hex(packet))
            assertNoKeys(AirPodsKeyRedaction.hex(packet, ""))
        }
    }

    @Test fun `other packets keep their bytes`() {
        assertEquals(battery.hex(" "), AirPodsKeyRedaction.hex(battery))
        assertFalse(AirPodsKeyRedaction.hasKeys(ByteArray(0)))
        assertFalse(AirPodsKeyRedaction.hasKeys(byteArrayOf(4, 0, 4, 0)))
    }

    @Test fun `every line earlier builds wrote with keys is cleaned`() {
        listOf(
            "D AACPManager: Parsing Proximity Keys Response: ${response.hex(" ")}",
            "D AACPManager: Parsed Proximity Key: Type: 1, Length: 16, Key: ${irk.hex(" ")}",
            "E AACPManager: incorrect key type received: 9, ${enc.hex("").lowercase()}",
            "D AACPManager: RX: ${response.hex(" ")}",
            "D AirPodsData: Data received: ${(battery + response).hex(" ")}",
            "D CrossDevice: Sent to AA:BB:CC:DD:EE:FF: ${toComputer.hex("").lowercase()}",
            "RFCOMM 112233445566 recv 37 bytes: ${toComputer.hex(" ")} ",
        ).forEach { line ->
            assertNoKeys(AirPodsKeyRedaction.redactLine(line))
            assertNotEquals(line, AirPodsKeyRedaction.redactLine(line))
        }
        val harmless = "D AACPManager: RX: ${battery.hex(" ")}"
        assertEquals(harmless, AirPodsKeyRedaction.redactLine(harmless))
    }

    @Test fun `saved packet log loses only the entries with keys`() {
        val kept = "AirPods: ${battery.hex(" ")}"
        assertEquals(setOf(kept), AirPodsKeyRedaction.withoutKeys(setOf(kept, "AirPods: ${response.hex(" ")}")))
    }

    @Test fun `saved trace is rewritten without keys and keeps everything else`() {
        val file = temporaryFolder.newFile("android-20261228.log")
        file.writeText("before é\nRX: ${response.hex(" ")}\nafter\n")
        file.setLastModified(1_800_000_000_000L)

        AirPodsKeyRedaction.redactFile(file)

        assertEquals("before é\nRX: [AirPods keys removed]\nafter\n", file.readText())
        assertEquals(1_800_000_000_000L, file.lastModified())
        assertEquals(listOf(file.name), temporaryFolder.root.list()!!.toList())
    }

    @Test fun `trace without keys is left untouched`() {
        val file = temporaryFolder.newFile("windows-20261228-101010-pid1.log")
        file.writeText("one\r\ntwo")
        AirPodsKeyRedaction.redactFile(file)
        assertEquals("one\r\ntwo", file.readText())
    }
}
