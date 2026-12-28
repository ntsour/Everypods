/*
    EveryPods - AirPods liberated from Apple’s ecosystem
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

/** Where a phone call's sound goes right now. */
enum class CallSound { AIRPODS, EARPIECE, OTHER }

/**
 * Gets a phone call onto AirPods that connected after it began ringing.
 *
 * Android 17 picks the call's output from a list it refreshes when an audio device comes or goes. On 28 Dec 2026 the
 * AirPods joined a ringing Pixel 6 s before the answer, but the list still held only the earpiece and the speaker
 * afterwards, so Android never opened the call link. Nothing refreshes it again by itself, and an app may neither
 * set a phone call's output nor open the link. It may drop the AirPods' music link, which a call doesn't use: that
 * is a device going away, so Android reads the list again and finds the AirPods' call link. The music link is put
 * back once the call is on the AirPods.
 *
 * Not thread safe: the service calls it on the main thread. See docs/dev/playback-hold.md.
 */
class CallLinkRepair(private val port: Port) {
    interface Port {
        fun nowMs(): Long
        /** The audio mode is MODE_IN_CALL: a phone call is answered and Android has set its sound up. */
        fun phoneCallAudioRunning(): Boolean
        fun callSound(): CallSound
        /** False only when the AirPods are known to be out of the ears. */
        fun mayBeWorn(): Boolean
        /** Returns whether Android took the request. */
        fun dropMusicLink(): Boolean
        fun restoreMusicLink()
    }

    private var callAt: Long? = null
    private var answered = false
    private var headsetAt: Long? = null
    private var done = false
    private var audioRunningAt: Long? = null
    private var droppedAt: Long? = null
    private var onAirPodsAt: Long? = null
    private var restoringAt: Long? = null

    /** From our drop until the music link is back: its state changes are ours, not the AirPods leaving. */
    val ownsMusicLinkChanges: Boolean get() = droppedAt != null

    /** Whether [tick] has something to watch. */
    val watching: Boolean
        get() = droppedAt != null || (!done && answered && headsetJoinedThisCall())

    fun onRinging() {
        if (callAt == null) callAt = port.nowMs()
    }

    fun onAnswered() {
        onRinging()
        answered = true
    }

    fun onHeadsetConnected() {
        headsetAt = port.nowMs()
    }

    fun onMusicLinkConnected() {
        // Also when the AirPods reconnected it themselves, before our own request.
        droppedAt = null
        restoringAt = null
    }

    fun onCallEnded() {
        if (droppedAt != null && restoringAt == null) restore()
        callAt = null
        answered = false
        headsetAt = null
        done = false
        audioRunningAt = null
        onAirPodsAt = null
    }

    /** The AirPods left, or another device takes them: reconnecting would pull them back. */
    fun onAirPodsLost() {
        droppedAt = null
        restoringAt = null
        headsetAt = null
        done = true
    }

    fun tick() {
        val now = port.nowMs()
        val dropped = droppedAt
        if (dropped != null) {
            val restoring = restoringAt
            if (restoring != null) {
                if (now - restoring >= RESTORE_TIMEOUT_MS) onMusicLinkConnected()
                return
            }
            if (port.callSound() != CallSound.AIRPODS) onAirPodsAt = null
            else if (onAirPodsAt == null) onAirPodsAt = now
            val settled = onAirPodsAt?.let { now - it >= SETTLED_MS } == true
            if (settled || now - dropped >= GIVE_UP_MS) restore()
            return
        }
        if (!watching || !port.phoneCallAudioRunning()) return
        val since = maxOf(audioRunningAt ?: now.also { audioRunningAt = it }, headsetAt ?: now)
        when (port.callSound()) {
            CallSound.AIRPODS -> done = true
            // The speaker, a car or another headset: somebody chose it.
            CallSound.OTHER -> done = true
            CallSound.EARPIECE -> if (now - since >= WAIT_FOR_ANDROID_MS) {
                // Once per call: a second try would only interrupt again.
                done = true
                if (port.mayBeWorn() && port.dropMusicLink()) droppedAt = now
            }
        }
    }

    private fun headsetJoinedThisCall(): Boolean {
        val call = callAt ?: return false
        return headsetAt?.let { it >= call } == true
    }

    private fun restore() {
        restoringAt = port.nowMs()
        port.restoreMusicLink()
    }

    companion object {
        /** A call that Android did move was on the AirPods within 1.9 s of the answer (Pixel, 22 Dec 2026). */
        const val WAIT_FOR_ANDROID_MS = 2_500L
        const val SETTLED_MS = 2_000L
        const val GIVE_UP_MS = 6_000L
        const val RESTORE_TIMEOUT_MS = 10_000L
    }
}
