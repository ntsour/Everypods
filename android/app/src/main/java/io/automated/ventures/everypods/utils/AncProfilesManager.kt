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

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.automated.ventures.everypods.data.AncProfile
import io.automated.ventures.everypods.data.NoiseControlMode
import java.util.Calendar

/**
 * Persistence + evaluation + application + watcher for time-based auto-ANC
 * profiles.
 *
 * Storage: SharedPreferences string set under [KEY]; one rule per entry,
 * pipe-delimited (see [AncProfile.serialize]).
 *
 * Engine: while the service runs, a 60s tick and every AirPods connection
 * re-evaluate the active profile. [AncProfileGate] decides whether its mode
 * has to be sent, and the service sends it ([Host]).
 */
object AncProfilesManager {

    private const val TAG = "AncProfiles"
    private const val KEY = "anc_profiles_set"
    private const val KEY_ENABLED = "anc_profiles_enabled"
    private const val TICK_MS = 60_000L
    private const val CONNECT_SETTLE_MS = 2_000L

    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var ticker: Runnable? = null
    private val gate = AncProfileGate()
    private var host: Host? = null
    private val listeners = mutableListOf<() -> Unit>()

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun isEnabled(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ENABLED, false)

    fun setEnabled(ctx: Context, enabled: Boolean) {
        prefs(ctx).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (enabled) startWatcher(ctx) else stopWatcher()
    }

    fun loadAll(ctx: Context): List<AncProfile> {
        val raw = prefs(ctx).getStringSet(KEY, emptySet()) ?: emptySet()
        return raw.mapNotNull { AncProfile.deserialize(it) }
            .sortedBy { it.startMinute }
    }

    fun saveAll(ctx: Context, profiles: List<AncProfile>) {
        prefs(ctx).edit().putStringSet(KEY, profiles.map { it.serialize() }.toSet()).apply()
        notifyListeners()
        // Re-evaluate immediately so a newly-added rule applies without waiting
        // for the next tick.
        if (isEnabled(ctx)) evaluateAndApply(ctx)
    }

    fun add(ctx: Context, profile: AncProfile) {
        saveAll(ctx, loadAll(ctx) + profile)
    }

    fun update(ctx: Context, profile: AncProfile) {
        saveAll(ctx, loadAll(ctx).map { if (it.id == profile.id) profile else it })
    }

    fun delete(ctx: Context, id: String) {
        saveAll(ctx, loadAll(ctx).filter { it.id != id })
    }

    fun currentMatch(ctx: Context, now: Calendar = Calendar.getInstance()): AncProfile? {
        val mins = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        return loadAll(ctx).firstOrNull { it.matches(mins) }
    }

    /** The running service: the only place that knows the connection and can send a mode. */
    interface Host {
        /** Generation of the current AirPods control connection, or null when there is none. */
        fun connectionGeneration(): Long?
        /** Sends [mode]; false when this model doesn't support it or the command wasn't sent. */
        fun sendMode(mode: NoiseControlMode): Boolean
    }

    /** Called on the main thread when the service starts, so the schedule survives app and phone restarts. */
    fun attach(ctx: Context, newHost: Host) {
        host = newHost
        gate.reset()
        if (isEnabled(ctx)) startWatcher(ctx)
    }

    fun detach(oldHost: Host) {
        if (host !== oldHost) return
        host = null
        stopWatcher()
    }

    /** The AirPods connected or disconnected. The delay lets them report their own mode first. */
    fun onConnectionChanged(ctx: Context) {
        val appCtx = ctx.applicationContext
        handler.postDelayed({ if (isEnabled(appCtx)) evaluateAndApply(appCtx) }, CONNECT_SETTLE_MS)
    }

    private fun startWatcher(ctx: Context) {
        if (ticker != null) return
        val appCtx = ctx.applicationContext
        val task = object : Runnable {
            override fun run() {
                if (!isEnabled(appCtx)) {
                    ticker = null
                    return
                }
                evaluateAndApply(appCtx)
                handler.postDelayed(this, TICK_MS)
            }
        }
        ticker = task
        // First evaluation immediately, then every minute.
        handler.post(task)
        Log.d(TAG, "Watcher started")
    }

    private fun stopWatcher() {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
        gate.reset()
        Log.d(TAG, "Watcher stopped")
    }

    private fun evaluateAndApply(ctx: Context) {
        val target = host ?: return
        gate.update(currentMatch(ctx), target.connectionGeneration()) { mode ->
            target.sendMode(mode).also { Log.d(TAG, "Applying $mode: sent=$it") }
        }
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyListeners() { listeners.toList().forEach { it.invoke() } }
}
