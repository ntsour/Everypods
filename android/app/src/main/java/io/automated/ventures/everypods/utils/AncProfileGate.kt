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

/**
 * Decides when the active profile's mode has to be sent to the AirPods: once when its window starts, once
 * per AirPods connection inside the window, and again if the profile is edited. In between, a mode the user
 * picks by hand stays. Android-free so it can be unit tested.
 */
class AncProfileGate {
    private data class Applied(val profile: AncProfile, val connection: Long)

    private var applied: Applied? = null

    /**
     * @param connection generation of the AirPods connection, or null while they are not connected
     * @param send sends the mode; false means it was not sent, so the next call tries again
     */
    fun update(match: AncProfile?, connection: Long?, send: (NoiseControlMode) -> Boolean) {
        if (match == null) {
            // Outside every window: the same profile has to apply again next time, for example tomorrow.
            applied = null
            return
        }
        if (connection == null) return
        val wanted = Applied(match, connection)
        if (wanted != applied && send(match.ancMode)) applied = wanted
    }

    fun reset() {
        applied = null
    }
}
