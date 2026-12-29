/*
    EveryPods - AirPods liberated from Apple's ecosystem
    Copyright (C) 2025 EveryPods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.automated.ventures.everypods.bluetooth

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.edit
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.automated.ventures.everypods.automation.GymGeofenceRegistrar

/**
 * When, and if the user wants it, where our AirPods were last heard. A closed case sends
 * nothing the finder can recognize, so this is what is left to go by.
 *
 * Only the latest time and place are kept, on this phone. Never logs coordinates.
 */
object LastHeard {
    data class Place(val latitude: Double, val longitude: Double, val savedAt: Long)
    data class Record(val heardAt: Long?, val place: Place?, val savesPlace: Boolean)

    private const val PREFS = "airpods_last_heard"
    private const val KEY_HEARD_AT = "heard_at"
    private const val KEY_SAVE_PLACE = "save_place"
    private const val KEY_LATITUDE = "latitude"
    private const val KEY_LONGITUDE = "longitude"
    private const val KEY_PLACE_AT = "place_at"

    private const val TIME_INTERVAL_MS = 30_000L
    /** While they are heard. The place that matters is asked for when they go silent. */
    private const val PLACE_INTERVAL_MS = 10 * 60_000L
    /** Later than this after the last signal, the phone may already be somewhere else. */
    const val PLACE_VALID_MS = 60_000L
    private const val MAX_LOCATION_AGE_MS = 30_000L

    private val main = Handler(Looper.getMainLooper())
    private var heardElapsedMs = 0L
    private var savedElapsedMs = 0L
    private var placeElapsedMs = 0L

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun read(context: Context): Record {
        val p = prefs(context)
        val place = if (p.contains(KEY_PLACE_AT)) Place(
            Double.fromBits(p.getLong(KEY_LATITUDE, 0L)),
            Double.fromBits(p.getLong(KEY_LONGITUDE, 0L)),
            p.getLong(KEY_PLACE_AT, 0L)
        ) else null
        return Record(p.getLong(KEY_HEARD_AT, 0L).takeIf { it > 0L }, place, p.getBoolean(KEY_SAVE_PLACE, false))
    }

    /** Turning it off also deletes the saved place. */
    fun setSavesPlace(context: Context, on: Boolean) {
        placeElapsedMs = 0L // ask for the place at the next signal
        prefs(context).edit {
            putBoolean(KEY_SAVE_PLACE, on)
            if (!on) {
                remove(KEY_LATITUDE)
                remove(KEY_LONGITUDE)
                remove(KEY_PLACE_AT)
            }
        }
    }

    fun hasPermission(context: Context): Boolean = GymGeofenceRegistrar.hasPermissions(context)

    /** Main thread. Call for every advert known to be from our AirPods; it limits its own work. */
    fun heard(context: Context) {
        val now = SystemClock.elapsedRealtime()
        heardElapsedMs = now
        if (savedElapsedMs == 0L || now - savedElapsedMs >= TIME_INTERVAL_MS) {
            savedElapsedMs = now
            prefs(context).edit { putLong(KEY_HEARD_AT, System.currentTimeMillis()) }
        }
        if (placeElapsedMs == 0L || now - placeElapsedMs >= PLACE_INTERVAL_MS) savePlace(context, now)
    }

    /** Main thread. The AirPods went silent: the place now is the best one to keep. */
    fun silent(context: Context) {
        val now = SystemClock.elapsedRealtime()
        if (isPlaceValid(heardElapsedMs, now)) savePlace(context, now)
    }

    /** Pure: whether the phone is still where it was when the AirPods were heard. */
    fun isPlaceValid(heardAtMs: Long, nowMs: Long): Boolean = heardAtMs > 0L && nowMs - heardAtMs <= PLACE_VALID_MS

    @SuppressLint("MissingPermission") // hasPermission checks it.
    private fun savePlace(context: Context, now: Long) {
        placeElapsedMs = now
        val app = context.applicationContext
        if (!prefs(app).getBoolean(KEY_SAVE_PLACE, false) || !hasPermission(app)) return
        val request = CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setDurationMillis(MAX_LOCATION_AGE_MS)
            .setMaxUpdateAgeMillis(MAX_LOCATION_AGE_MS)
            .build()
        runCatching {
            LocationServices.getFusedLocationProviderClient(app).getCurrentLocation(request, null)
                .addOnSuccessListener { location ->
                    main.post {
                        // Turned off, or walked on, while waiting for it.
                        if (location == null || !prefs(app).getBoolean(KEY_SAVE_PLACE, false) ||
                            !isPlaceValid(heardElapsedMs, SystemClock.elapsedRealtime())) return@post
                        prefs(app).edit {
                            putLong(KEY_LATITUDE, location.latitude.toRawBits())
                            putLong(KEY_LONGITUDE, location.longitude.toRawBits())
                            putLong(KEY_PLACE_AT, System.currentTimeMillis())
                        }
                    }
                }
        }
    }
}
