package io.automated.ventures.everypods.utils.peer

/**
 * The AirPods' own keys, passed from a phone to the user's computers.
 *
 * A phone reads them from the AirPods over their control channel (AACP proximity keys). Computers cannot open
 * that channel, and without the keys they cannot tell our AirPods' beacons from other people's: their RSSI filter
 * let other AirPods nearby through (30 Nov: this phone rejected 1,138 beacons from other AirPods in 8 minutes,
 * some as strong as -69 dBm). Windows checks each beacon's random address with the IRK; the Mac, which cannot see
 * addresses, checks that the beacon decrypts with the encryption key.
 *
 * Sent only to authorized computer peers, over the existing encrypted link. Never logged.
 *
 * Wire format (37 bytes): HEADER, flags (0x01 IRK, 0x02 ENC), IRK (16), ENC (16); a missing key is zeros.
 * Keys are in the order the AirPods send them, as stored in preferences.
 */
object AirPodsKeysPacket {
    val HEADER = byteArrayOf(0x00, 0x07, 0x00, 0x01)
    const val SIZE = 37
    private const val KEY_SIZE = 16

    data class Keys(val irk: ByteArray?, val enc: ByteArray?) {
        override fun equals(other: Any?): Boolean =
            other is Keys && irk.contentEqualsNullable(other.irk) && enc.contentEqualsNullable(other.enc)
        override fun hashCode(): Int = (irk?.contentHashCode() ?: 0) * 31 + (enc?.contentHashCode() ?: 0)
        override fun toString(): String = "Keys(irk=${irk != null}, enc=${enc != null})"  // never the bytes
    }

    /** Null when neither key is a 16-byte key. */
    fun encode(keys: Keys): ByteArray? {
        val irk = keys.irk?.takeIf { it.size == KEY_SIZE }
        val enc = keys.enc?.takeIf { it.size == KEY_SIZE }
        if (irk == null && enc == null) return null
        val out = ByteArray(SIZE)
        HEADER.copyInto(out)
        out[4] = ((if (irk != null) 0x01 else 0) or (if (enc != null) 0x02 else 0)).toByte()
        irk?.copyInto(out, 5)
        enc?.copyInto(out, 21)
        return out
    }

    fun isPacket(raw: ByteArray): Boolean =
        raw.size == SIZE && raw.copyOfRange(0, HEADER.size).contentEquals(HEADER)

    fun decode(raw: ByteArray): Keys? {
        if (!isPacket(raw)) return null
        val flags = raw[4].toInt() and 0xFF
        if (flags and 0x03.inv() != 0 || flags == 0) return null
        return Keys(
            if (flags and 0x01 != 0) raw.copyOfRange(5, 21) else null,
            if (flags and 0x02 != 0) raw.copyOfRange(21, 37) else null,
        )
    }

    private fun ByteArray?.contentEqualsNullable(other: ByteArray?): Boolean =
        if (this == null) other == null else other != null && contentEquals(other)
}
