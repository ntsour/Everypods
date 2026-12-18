/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.automation

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import io.automated.ventures.everypods.services.AirPodsService
import java.util.UUID

/**
 * Short high-accuracy location burst started by the approach geofence. An idle phone computes
 * almost no locations, so the inner ENTER fence can fire very late; this emulates an app that
 * asks for a precise location while the user is near a gym. Only INSIDE readings are dispatched.
 * Never logs coordinates.
 */
object GymLocationBurst {
    const val BURST_MS = 15 * 60_000L
    const val INTERVAL_MS = 30_000L
    const val MIN_INTERVAL_MS = 15_000L

    /** Why a burst must not start, or null when it may. Pure. */
    fun skipReason(ruleEnabled: Boolean, hasLocation: Boolean, hasPermissions: Boolean,
                   journalPresence: Presence, journalHasVisit: Boolean, active: Boolean): String? = when {
        !ruleEnabled || !hasLocation -> "rule_off"
        !hasPermissions -> "permission"
        journalPresence == Presence.INSIDE && journalHasVisit -> "already_inside"
        active -> "already_active"
        else -> null
    }

    /** Only a confirmed INSIDE reading may reach the reducer while approaching. */
    fun shouldDispatch(reading: GymPresenceFix.Reading) = reading.presence == Presence.INSIDE

    @Volatile var active = false
        private set
    private val main = Handler(Looper.getMainLooper())
    private var callback: LocationCallback? = null
    private var appCtx: Context? = null
    private var startedAt = 0L
    private var updates = 0
    private val timeout = Runnable { stop("timeout") }

    @SuppressLint("MissingPermission") // skipReason checks permissions.
    fun start(ctx: Context, reason: String) {
        val app = ctx.applicationContext
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { start(app, reason) }; return }
        val rule = GymAutomationRepository.rule(app)
        val journal = GymAutomationRepository.journal(app)
        val skip = skipReason(rule.enabled, rule.hasLocation, GymGeofenceRegistrar.hasPermissions(app),
            journal.presence, journal.visitId != null, active)
        if (skip != null) {
            GymAutomationDiagnostics.record(app, "burst skipped reason=$skip")
            return
        }
        appCtx = app
        startedAt = SystemClock.elapsedRealtime()
        updates = 0
        active = true
        GymAutomationDiagnostics.record(app, "burst start reason=$reason ${GymAutomationDiagnostics.environment(app)}")
        val cb = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.locations.forEach { onLocation(app, it) }
            }
        }
        callback = cb
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(MIN_INTERVAL_MS)
            .setDurationMillis(BURST_MS)
            .build()
        try {
            LocationServices.getFusedLocationProviderClient(app).requestLocationUpdates(request, cb, Looper.getMainLooper())
        } catch (e: Exception) {
            GymAutomationDiagnostics.record(app, "burst request_failed error=${e.javaClass.simpleName}")
            stop("request_failed")
            return
        }
        main.postDelayed(timeout, BURST_MS)
        // Background apps get few location updates; run the service in the foreground with the location type.
        promote(app)
    }

    fun stop(reason: String = "stopped") {
        if (Looper.myLooper() != Looper.getMainLooper()) { main.post { stop(reason) }; return }
        if (!active) return
        val app = appCtx
        active = false
        main.removeCallbacks(timeout)
        val cb = callback
        callback = null
        if (app != null) {
            cb?.let { runCatching { LocationServices.getFusedLocationProviderClient(app).removeLocationUpdates(it) } }
            GymAutomationDiagnostics.record(app, "burst stop reason=$reason updates=$updates elapsedMs=${SystemClock.elapsedRealtime() - startedAt}")
        }
        runCatching { AirPodsService.refreshForegroundTypes() }
    }

    private fun promote(app: Context) {
        runCatching { AirPodsService.refreshForegroundTypes() }
            .onFailure { GymAutomationDiagnostics.record(app, "burst fgs_location_failed error=${it.javaClass.simpleName}") }
    }

    private fun onLocation(app: Context, loc: Location) {
        if (!active) return
        updates++
        val rule = GymAutomationRepository.rule(app)
        if (!rule.enabled || !GymGeofenceRegistrar.hasPermissions(app)) { stop("rule_or_permission"); return }
        val reading = runCatching { GymPresenceFix.classify(app, loc, rule.validZones, "burst") }.getOrElse {
            GymAutomationDiagnostics.record(app, "burst classification_failed error=${it.javaClass.simpleName}")
            return
        }
        if (shouldDispatch(reading)) {
            val observedAt = loc.elapsedRealtimeNanos / 1_000_000
            GymAutomationCoordinator.dispatch(app, Event.PresenceFix(rule.revision, reading.presence,
                UUID.randomUUID().toString(), reading.inside, observedAt, reading.outside, reading.beyondArrival))
        }
        val journal = GymAutomationRepository.journal(app)
        if (journal.presence == Presence.INSIDE && journal.visitId != null) stop("arrived")
    }
}
