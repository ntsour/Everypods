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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLinkRepairTest {
    private class Phone : CallLinkRepair.Port {
        var now = 0L
        var inCall = false
        var sound = CallSound.EARPIECE
        var worn = true
        var accepts = true
        val commands = mutableListOf<String>()
        override fun nowMs() = now
        override fun phoneCallAudioRunning() = inCall
        override fun callSound() = sound
        override fun mayBeWorn() = worn
        override fun dropMusicLink(): Boolean { commands += "drop@$now"; return accepts }
        override fun restoreMusicLink() { commands += "restore@$now" }
    }

    private val phone = Phone()
    private val repair = CallLinkRepair(phone)

    private fun runUntil(end: Long) {
        while (phone.now < end) { phone.now += 250; repair.tick() }
    }

    /** 28 Dec: rang at 0 s, headset link at 2.5 s, answered at 9 s. */
    private fun answeredWithAirPodsJoiningMidRing() {
        repair.onRinging()
        runUntil(2_500)
        repair.onHeadsetConnected()
        runUntil(9_000)
        repair.onAnswered()
        phone.inCall = true
    }

    @Test
    fun `a call left on the earpiece gets the music link dropped, then put back once it is on the AirPods`() {
        answeredWithAirPodsJoiningMidRing()
        runUntil(11_500)
        assertEquals(emptyList<String>(), phone.commands)
        runUntil(12_000)
        assertEquals(listOf("drop@11750"), phone.commands)
        assertTrue(repair.ownsMusicLinkChanges)
        phone.sound = CallSound.AIRPODS
        runUntil(15_000)
        assertEquals(listOf("drop@11750", "restore@14250"), phone.commands)
        assertTrue(repair.ownsMusicLinkChanges)
        repair.onMusicLinkConnected()
        assertFalse(repair.ownsMusicLinkChanges)
        assertFalse(repair.watching)
    }

    @Test
    fun `nothing happens when Android moves the call itself`() {
        answeredWithAirPodsJoiningMidRing()
        runUntil(10_750)
        phone.sound = CallSound.AIRPODS
        runUntil(11_000)
        // Moving to the earpiece later is the user's choice.
        phone.sound = CallSound.EARPIECE
        runUntil(30_000)
        assertEquals(emptyList<String>(), phone.commands)
    }

    @Test
    fun `a chosen speaker is left alone`() {
        answeredWithAirPodsJoiningMidRing()
        runUntil(10_000)
        phone.sound = CallSound.OTHER
        runUntil(10_500)
        phone.sound = CallSound.EARPIECE
        runUntil(30_000)
        assertEquals(emptyList<String>(), phone.commands)
    }

    @Test
    fun `AirPods connected before the call are left to Android`() {
        repair.onHeadsetConnected()
        runUntil(1_000)
        repair.onRinging()
        repair.onAnswered()
        phone.inCall = true
        runUntil(30_000)
        assertEquals(emptyList<String>(), phone.commands)
    }

    @Test
    fun `AirPods joining after the answer count too`() {
        repair.onAnswered()
        phone.inCall = true
        runUntil(5_000)
        repair.onHeadsetConnected()
        runUntil(8_000)
        assertEquals(listOf("drop@7750"), phone.commands)
    }

    @Test
    fun `an unanswered call and AirPods out of the ears change nothing`() {
        repair.onRinging()
        repair.onHeadsetConnected()
        runUntil(20_000)
        phone.worn = false
        repair.onAnswered()
        phone.inCall = true
        runUntil(40_000)
        assertEquals(emptyList<String>(), phone.commands)
    }

    @Test
    fun `a try that did not help puts the music link back and is not repeated`() {
        answeredWithAirPodsJoiningMidRing()
        runUntil(18_000)
        repair.onMusicLinkConnected()
        runUntil(60_000)
        assertEquals(listOf("drop@11750", "restore@17750"), phone.commands)
    }

    @Test
    fun `hanging up while the music link is down puts it back at once, and only once`() {
        answeredWithAirPodsJoiningMidRing()
        runUntil(12_000)
        repair.onCallEnded()
        repair.onCallEnded()
        assertEquals(listOf("drop@11750", "restore@12000"), phone.commands)
        assertTrue(repair.watching)
        // The next call starts clean.
        repair.onMusicLinkConnected()
        assertFalse(repair.watching)
    }

    @Test
    fun `AirPods taken by another device are not pulled back`() {
        answeredWithAirPodsJoiningMidRing()
        runUntil(12_000)
        repair.onAirPodsLost()
        repair.onCallEnded()
        runUntil(40_000)
        assertEquals(listOf("drop@11750"), phone.commands)
        assertFalse(repair.ownsMusicLinkChanges)
    }

    @Test
    fun `a refused drop leaves the music link's events alone`() {
        phone.accepts = false
        answeredWithAirPodsJoiningMidRing()
        runUntil(30_000)
        assertEquals(listOf("drop@11750"), phone.commands)
        assertFalse(repair.ownsMusicLinkChanges)
    }

    @Test
    fun `a reconnect that never lands stops hiding the music link's events`() {
        answeredWithAirPodsJoiningMidRing()
        runUntil(17_750)
        runUntil(28_000)
        assertFalse(repair.ownsMusicLinkChanges)
    }
}
