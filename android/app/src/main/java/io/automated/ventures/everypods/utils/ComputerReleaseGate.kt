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

/**
 * Explicit takeover from a computer peer must not connect while the computer
 * is still tearing down its own AirPods link. On 2026-11-20/21 the phone
 * connected the moment it sent REQUEST_DISCONNECT; the Windows client had
 * released within ~0.4 s, but the phone's page landed during the teardown,
 * the AirPods never answered it, and Android only retried after a 30 s
 * timeout (handover took ~41 s instead of ~4 s).
 *
 * The phone therefore waits for each computer holder's AIRPODS_DISCONNECTED
 * (bounded by [ACK_TIMEOUT_MS]) and connects as soon as it arrives.
 * Phone peers keep the immediate connect.
 *
 * The Windows client acks only once its link is actually down (up to 5 s),
 * so [ACK_TIMEOUT_MS] must outlast that: at 2 s the phone gave up while the
 * PC was still tearing down and the handover took 29 s. Because the ack means
 * the link is down, no extra settle delay is added after it.
 */
object ComputerReleaseGate {
    const val ACK_TIMEOUT_MS = 6_000L
    const val POLL_MS = 100L

    /** Online handover peers that hold the AirPods and are computers. */
    fun computerHolders(
        onlineHandoverPeers: Collection<String>,
        holders: Collection<String>,
        isComputer: (String) -> Boolean,
    ): Set<String> {
        val held = holders.map { it.uppercase() }.toSet()
        return onlineHandoverPeers.map { it.uppercase() }.filter { it in held && isComputer(it) }.toSet()
    }

    /**
     * Computer holders whose fresh snapshot says they are in a call. An automatic takeover
     * (media started or a phone call rang here) must not pull the AirPods out of that call:
     * the computer refuses REQUEST_DISCONNECT then, and before this check the phone read
     * the refusal as a slow ack and connected after [ACK_TIMEOUT_MS] anyway (Mac in a
     * Teams call, 2026-11-24 20:46).
     */
    fun computersInCall(
        computerHolders: Collection<String>,
        audioUse: Map<String, io.automated.ventures.everypods.utils.peer.PeerAudioUse>,
    ): Set<String> {
        val byPeer = audioUse.mapKeys { it.key.uppercase() }
        return computerHolders.map { it.uppercase() }
            .filter { byPeer[it] == io.automated.ventures.everypods.utils.peer.PeerAudioUse.CALL }
            .toSet()
    }

    /**
     * The computer holders worth waiting for. One in a call refuses at once and keeps its link up, so "Take
     * AirPods" has no teardown to wait for: on 26 Dec 2026 it lost 6 s to [ACK_TIMEOUT_MS]. An automatic
     * takeover keeps waiting, because it gives up when it sees the call.
     */
    fun computersToAwait(
        computerHolders: Set<String>,
        audioUse: Map<String, io.automated.ventures.everypods.utils.peer.PeerAudioUse>,
        manual: Boolean,
    ): Set<String> =
        if (manual) computerHolders - computersInCall(computerHolders, audioUse) else computerHolders
}
