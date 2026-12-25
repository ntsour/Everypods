package io.automated.ventures.everypods.bluetooth

import android.content.SharedPreferences
import androidx.core.content.edit
import io.automated.ventures.everypods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers

/**
 * Product experiment: Automatic Connection is hidden and the AirPods' own setting is kept off
 * ("last connected" style), so EveryPods alone decides on handovers.
 */
object AutomaticConnection {
    /** Flip to false to restore the Automatic Connection toggle and user control. */
    const val FORCE_OFF: Boolean = true

    private const val PREF_KEY = "automatic_connection_ctrl_cmd"

    /** Called by the service on every connection, so it also happens with no screen open. */
    fun enforceOff(prefs: SharedPreferences, aacpManager: AACPManager) {
        if (!FORCE_OFF) return
        prefs.edit { putBoolean(PREF_KEY, false) }
        aacpManager.sendControlCommand(ControlCommandIdentifiers.AUTOMATIC_CONNECTION_CONFIG.value, false)
    }
}
