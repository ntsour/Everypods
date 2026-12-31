/*
    EveryPods - AirPods liberated from Apple's ecosystem
    Copyright (C) 2025 EveryPods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.automated.ventures.everypods.utils

import io.automated.ventures.everypods.utils.peer.AirPodsKeysPacket
import java.io.File
import java.io.IOException

/**
 * Keeps the AirPods' own keys (IRK and encryption key) out of logs, traces and exports.
 *
 * Whoever has them can recognize the user's AirPods from their beacons and read what those say. They pass through
 * the app in two packets: the AirPods' answer to the keys request (04 00 04 00 31 ...) and [AirPodsKeysPacket],
 * which hands them to the user's computers.
 */
object AirPodsKeyRedaction {
    private val KEYS_RESPONSE = byteArrayOf(0x04, 0x00, 0x04, 0x00, 0x31)

    /** What builds up to 1.3.1 (and the Windows app) wrote with the keys in it, as hex with or without spaces. */
    private val HEX_KEYS = Regex(
        "(?:04 ?00 ?04 ?00 ?31|00 ?07 ?00 ?01 ?0[1-3])(?: ?[0-9A-F]{2})+", RegexOption.IGNORE_CASE)
    private val PARSED_KEY = Regex(
        "(Parsed Proximity Key: Type: -?\\d+, Length: -?\\d+|incorrect key type received: -?\\d+), .*")

    fun hasKeys(packet: ByteArray): Boolean =
        AirPodsKeysPacket.isPacket(packet) ||
            (0..packet.size - KEYS_RESPONSE.size).any { at -> KEYS_RESPONSE.indices.all { packet[at + it] == KEYS_RESPONSE[it] } }

    /** A packet as hex for a log line, or only its size when it holds the keys. */
    fun hex(packet: ByteArray, separator: String = " ", format: String = "%02X"): String =
        if (hasKeys(packet)) "[AirPods keys, ${packet.size} bytes, not logged]"
        else packet.joinToString(separator) { format.format(it) }

    /** [line] without the keys an earlier build wrote into it; the same line when it has none. */
    fun redactLine(line: String): String =
        line.replace(HEX_KEYS, "[AirPods keys removed]").replace(PARSED_KEY, "$1, [removed]")

    /** Saved packet log entries without those that hold the keys. */
    fun withoutKeys(entries: Set<String>): Set<String> = entries.filterTo(LinkedHashSet()) { redactLine(it) == it }

    /**
     * Rewrites [file] without the keys and keeps its date; a file without them is left alone.
     * On an [IOException] the file is unchanged.
     */
    fun redactFile(file: File, onProgress: () -> Unit = {}) {
        // One char per byte, so whatever else is in the file comes out as it went in.
        val charset = Charsets.ISO_8859_1
        val dirty = file.bufferedReader(charset).useLines { lines ->
            lines.any { onProgress(); redactLine(it) != it }
        }
        if (!dirty) return
        val modified = file.lastModified()
        val clean = File(file.path + ".redacting")
        try {
            clean.bufferedWriter(charset).use { out ->
                file.bufferedReader(charset).useLines { lines ->
                    for (line in lines) {
                        onProgress()
                        out.write(redactLine(line))
                        out.write("\n")
                    }
                }
            }
            if (!clean.renameTo(file)) throw IOException("cannot replace ${file.name}")
            file.setLastModified(modified)
        } finally {
            clean.delete()
        }
    }
}
