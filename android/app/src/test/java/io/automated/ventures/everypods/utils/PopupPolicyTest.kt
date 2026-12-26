package io.automated.ventures.everypods.utils

import io.automated.ventures.everypods.utils.PopupEvent.CASE_OPENED
import io.automated.ventures.everypods.utils.PopupEvent.CONNECTED
import io.automated.ventures.everypods.utils.PopupEvent.HANDOVER_HERE
import io.automated.ventures.everypods.utils.PopupEvent.MOVED_AWAY
import io.automated.ventures.everypods.utils.PopupEvent.WORN
import io.automated.ventures.everypods.utils.PopupSurface.ISLAND
import io.automated.ventures.everypods.utils.PopupSurface.NONE
import io.automated.ventures.everypods.utils.PopupSurface.SHEET
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PopupPolicyTest {
    private val both = PopupPolicy.State(islandOn = true, sheetOn = true)
    private val islandOnly = PopupPolicy.State(islandOn = true, sheetOn = false)
    private val sheetOnly = PopupPolicy.State(islandOn = false, sheetOn = true)
    private val off = PopupPolicy.State(islandOn = false, sheetOn = false)

    private fun check(event: PopupEvent, both: PopupSurface, island: PopupSurface, sheet: PopupSurface) {
        assertEquals("both on", both, PopupPolicy.surface(event, this.both))
        assertEquals("island only", island, PopupPolicy.surface(event, islandOnly))
        assertEquals("sheet only", sheet, PopupPolicy.surface(event, sheetOnly))
        assertEquals("both off", NONE, PopupPolicy.surface(event, off))
    }

    @Test fun `case opened shows the sheet`() = check(CASE_OPENED, SHEET, NONE, SHEET)
    @Test fun `connecting shows the island`() = check(CONNECTED, ISLAND, ISLAND, NONE)
    @Test fun `putting them in shows the island`() = check(WORN, ISLAND, ISLAND, NONE)
    @Test fun `a handover here falls back to the sheet`() = check(HANDOVER_HERE, ISLAND, ISLAND, SHEET)
    @Test fun `moving away shows the island`() = check(MOVED_AWAY, ISLAND, ISLAND, NONE)

    @Test
    fun `nothing but handover progress shows during a call`() {
        PopupEvent.entries.forEach { assertEquals(NONE, PopupPolicy.surface(it, both.copy(inCall = true))) }
    }

    @Test
    fun `a flickering lid does not repeat the sheet, a later opening shows it again`() {
        assertEquals(NONE, PopupPolicy.surface(CASE_OPENED, both.copy(sinceSheetMs = 29_999)))
        assertEquals(SHEET, PopupPolicy.surface(CASE_OPENED, both.copy(sinceSheetMs = 30_000)))
    }

    @Test
    fun `one action shows one pop-up`() {
        for (event in listOf(CONNECTED, WORN)) {
            assertEquals(NONE, PopupPolicy.surface(event, both.copy(sheetOpen = true, sincePopupMs = 11_000)))
            assertEquals(NONE, PopupPolicy.surface(event, both.copy(sincePopupMs = 9_999)))
            assertEquals(ISLAND, PopupPolicy.surface(event, both.copy(sincePopupMs = 10_000)))
        }
    }

    @Test
    fun `call progress stays away from the call buttons, whichever pop-up is on`() {
        for ((island, sheet) in listOf(true to true, true to false, false to true)) {
            assertEquals(SHEET, PopupPolicy.progressSurface(island, sheet, inCall = true, ringing = true, locked = false))
            assertEquals(ISLAND, PopupPolicy.progressSurface(island, sheet, inCall = true, ringing = true, locked = true))
            assertEquals(ISLAND, PopupPolicy.progressSurface(island, sheet, inCall = true, ringing = false, locked = false))
        }
        assertEquals(NONE, PopupPolicy.progressSurface(false, false, inCall = true, ringing = true, locked = false))
    }

    @Test
    fun `an answered phone call stops ringing before the audio mode changes`() {
        fun ringing(flag: Boolean, offHook: Boolean, mode: Boolean) = PopupPolicy.isRinging(flag, offHook, mode)
        assertTrue(ringing(flag = true, offHook = false, mode = false))
        assertTrue(ringing(flag = false, offHook = false, mode = true))
        assertFalse(ringing(flag = false, offHook = true, mode = true))
        // A second call rings during the first.
        assertTrue(ringing(flag = true, offHook = true, mode = false))
        assertTrue(PopupPolicy.isAnswered(ringing = false, offHook = true, callMode = false))
        assertTrue(PopupPolicy.isAnswered(ringing = false, offHook = false, callMode = true))
        assertFalse(PopupPolicy.isAnswered(ringing = true, offHook = true, callMode = true))
        assertFalse(PopupPolicy.isAnswered(ringing = false, offHook = false, callMode = false))
    }

    @Test
    fun `media progress follows the setting`() {
        assertEquals(ISLAND, PopupPolicy.progressSurface(true, true, inCall = false, ringing = false, locked = false))
        assertEquals(SHEET, PopupPolicy.progressSurface(false, true, inCall = false, ringing = false, locked = true))
        assertEquals(NONE, PopupPolicy.progressSurface(false, false, inCall = false, ringing = false, locked = false))
    }

    @Test
    fun `only an opening with the AirPods inside counts as opening the case`() {
        fun at(m: Int, s: Int) = (m * 60 + s) * 1_000L
        // Pixel 10, 23 Dec 2026: taken out 13:10:58, put back 13:13:41 (closed 13:13:47), taken out 13:14:10.
        assertFalse(PopupPolicy.isPuttingAway(at(10, 58), lastWornAtMs = 0, lidClosedAtMs = 0))
        assertTrue(PopupPolicy.isPuttingAway(at(13, 41), lastWornAtMs = at(13, 36), lidClosedAtMs = 0))
        assertFalse(PopupPolicy.isPuttingAway(at(14, 10), lastWornAtMs = at(13, 36), lidClosedAtMs = at(13, 47)))
        // The lid's closing was missed: the wear no longer counts after a while.
        assertFalse(PopupPolicy.isPuttingAway(at(23, 36), lastWornAtMs = at(13, 36), lidClosedAtMs = 0))
    }

    @Test
    fun `a brief drop is not a new connection, unless the case was opened`() {
        assertTrue(PopupPolicy.isBriefDrop(nowMs = 100_000, disconnectedAtMs = 90_000, caseOpenedAtMs = 50_000))
        assertFalse(PopupPolicy.isBriefDrop(nowMs = 100_000, disconnectedAtMs = 90_000, caseOpenedAtMs = 98_000))
        assertFalse(PopupPolicy.isBriefDrop(nowMs = 130_000, disconnectedAtMs = 90_000, caseOpenedAtMs = 0))
        assertFalse(PopupPolicy.isBriefDrop(nowMs = 100_000, disconnectedAtMs = 0, caseOpenedAtMs = 0))
    }

    private fun computerCall(
        island: Boolean = true, sheet: Boolean = true, inCall: Boolean = false, locked: Boolean = false, since: Long? = null,
    ) = PopupPolicy.computerCallSurface(island, sheet, inCall, locked, since)

    @Test
    fun `playing here during a computer's call shows the island, whichever pop-up is on`() {
        assertEquals(ISLAND, computerCall())
        assertEquals(ISLAND, computerCall(sheet = false))
        assertEquals(ISLAND, computerCall(island = false))
        assertEquals(NONE, computerCall(island = false, sheet = false))
    }

    @Test
    fun `a locked phone or a call here leaves it to the notification`() {
        assertEquals(NONE, computerCall(locked = true))
        assertEquals(NONE, computerCall(inCall = true))
    }

    @Test
    fun `one video that starts three times shows one island`() {
        assertEquals(NONE, computerCall(since = 1_680))
        assertEquals(NONE, computerCall(since = 4_470))
        assertEquals(ISLAND, computerCall(since = 30_000))
    }
}
