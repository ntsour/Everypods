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

import io.automated.ventures.everypods.data.AncProfile
import io.automated.ventures.everypods.data.NoiseControlMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AncProfileGateTest {
    private val gate = AncProfileGate()
    private val sent = mutableListOf<NoiseControlMode>()
    private val commute = AncProfile("a", "Commute", 8 * 60, 9 * 60, NoiseControlMode.NOISE_CANCELLATION)
    private val office = AncProfile("b", "Office", 9 * 60, 17 * 60, NoiseControlMode.TRANSPARENCY)

    private fun update(match: AncProfile?, connection: Long?, works: Boolean = true) =
        gate.update(match, connection) { sent += it; works }

    @Test fun a_window_applies_once_so_a_manual_change_stays() {
        repeat(5) { update(commute, 1) }
        assertEquals(listOf(NoiseControlMode.NOISE_CANCELLATION), sent)
    }

    @Test fun airpods_connected_after_the_window_started_get_the_mode() {
        update(commute, null)
        assertTrue(sent.isEmpty())
        update(commute, 1)
        assertEquals(listOf(NoiseControlMode.NOISE_CANCELLATION), sent)
    }

    @Test fun a_new_connection_applies_again() {
        update(commute, 1)
        update(commute, null)
        update(commute, 2)
        assertEquals(2, sent.size)
    }

    @Test fun the_same_profile_applies_again_the_next_day() {
        update(commute, 1)
        update(null, 1)
        update(commute, 1)
        assertEquals(2, sent.size)
    }

    @Test fun the_next_profile_and_an_edited_profile_apply() {
        update(commute, 1)
        update(office, 1)
        update(office.copy(ancMode = NoiseControlMode.ADAPTIVE), 1)
        assertEquals(listOf(NoiseControlMode.NOISE_CANCELLATION, NoiseControlMode.TRANSPARENCY, NoiseControlMode.ADAPTIVE), sent)
    }

    @Test fun a_failed_send_is_retried() {
        update(commute, 1, works = false)
        update(commute, 1)
        update(commute, 1)
        assertEquals(2, sent.size)
    }

    @Test fun windows_can_wrap_past_midnight() {
        val night = AncProfile("c", "Night", 22 * 60, 7 * 60, NoiseControlMode.OFF)
        assertTrue(night.matches(23 * 60))
        assertTrue(night.matches(6 * 60 + 59))
        assertFalse(night.matches(7 * 60))
        assertFalse(night.matches(12 * 60))
    }

    @Test fun profiles_survive_storage() {
        assertEquals(office, AncProfile.deserialize(office.serialize()))
    }
}
