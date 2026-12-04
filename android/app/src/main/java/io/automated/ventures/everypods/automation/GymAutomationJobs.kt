/* Copyright (C) 2026 EveryPods contributors. GPL-3.0. */
package io.automated.ventures.everypods.automation

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle
import android.os.SystemClock

/** One-shot work that Android can run even after the AirPods service has stopped. */
class GymAutomationJobs : JobService() {
    private val active = mutableMapOf<Int, JobParameters>()

    override fun onStartJob(params: JobParameters): Boolean {
        active[params.jobId] = params
        if (params.jobId != REGISTRATION && params.jobId != DEPARTURE) {
            active.remove(params.jobId)
            return false
        }
        Handler(Looper.getMainLooper()).post {
            if (active[params.jobId] !== params) return@post
            when (params.jobId) {
                REGISTRATION -> GymGeofenceRegistrar.sync(this, retry = true) { complete(params) }
                DEPARTURE -> GymAutomationCoordinator.checkDeparture(
                    this, params.extras.getString(VISIT), params.extras.getLong(REVISION)
                ) { complete(params) }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (active[params.jobId] === params) active.remove(params.jobId)
        GymAutomationDiagnostics.record(this, "job stopped id=${params.jobId} reason=${params.stopReason}")
        return params.stopReason != JobParameters.STOP_REASON_CANCELLED_BY_APP
    }

    private fun complete(params: JobParameters) {
        if (active[params.jobId] === params) {
            active.remove(params.jobId)
            jobFinished(params, false)
        }
    }

    companion object {
        private const val REGISTRATION = 4713
        private const val DEPARTURE = 4714
        /** Former dwell job id: cancelled on sight (the dwell check is an idle-capable alarm now). */
        private const val DWELL = 4715
        private const val DWELL_ALARM = 4715
        /**
         * Visit/revision/timer the alarm was set for in this process. In memory on purpose: alarms
         * do not survive package updates or force-stops, so a new process always sets it again.
         */
        @Volatile private var dwellKey: String? = null
        @Volatile private var dwellCancelledThisProcess = false
        const val EXTRA_VISIT = "visit"
        const val EXTRA_REVISION = "revision"
        private const val DWELL_MIN_OVERDUE_MS = 5 * 60_000L
        private const val DWELL_MIN_MS = 60_000L
        private const val VISIT = "visit"
        private const val REVISION = "revision"
        private const val DEPARTURE_DELAY_MS = 4 * 60_000L

        fun retryRegistration(ctx: Context, attempt: Int) =
            schedule(ctx, REGISTRATION, 30_000L shl attempt)

        fun cancelRegistrationRetry(ctx: Context) = scheduler(ctx).cancel(REGISTRATION)

        fun scheduleDeparture(ctx: Context, source: String) {
            val rule = GymAutomationRepository.rule(ctx)
            val journal = GymAutomationRepository.journal(ctx)
            val visit = journal.visitId ?: return
            if (!rule.enabled || !rule.restoreOnExit || !journal.ownsGym && !journal.ownsHr ||
                !GymGeofenceRegistrar.hasPermissions(ctx)) return
            val pending = scheduler(ctx).getPendingJob(DEPARTURE)
            if (pending?.extras?.getString(VISIT) == visit &&
                pending.extras.getLong(REVISION) == rule.revision) return
            schedule(ctx, DEPARTURE, DEPARTURE_DELAY_MS, PersistableBundle().apply {
                putString(VISIT, visit)
                putLong(REVISION, rule.revision)
            }, source)
        }

        fun cancelDeparture(ctx: Context) = scheduler(ctx).cancel(DEPARTURE)

        /**
         * Keeps one dwell alarm in step with [journal]'s beyond-arrival timer; cancels it otherwise.
         * An allow-while-idle alarm, because JobScheduler held the check back while the phone idled.
         */
        fun syncDwell(ctx: Context, journal: Journal, rule: GymAutomationRule) {
            val visit = journal.visitId
            val since = journal.beyondArrivalSince
            if (visit == null || since == null || !rule.enabled || !rule.restoreOnExit ||
                !journal.ownsGym && !journal.ownsHr || journal.presence != Presence.INSIDE ||
                !GymGeofenceRegistrar.hasPermissions(ctx)) {
                if (dwellKey != null || !dwellCancelledThisProcess) {
                    ctx.getSystemService(AlarmManager::class.java).cancel(dwellIntent(ctx, null, 0))
                    scheduler(ctx).cancel(DWELL)
                    dwellKey = null
                    dwellCancelledThisProcess = true
                }
                return
            }
            val key = "$visit:${rule.revision}:$since"
            if (dwellKey == key) return
            scheduler(ctx).cancel(DWELL)
            val remaining = since + PresenceEvidence.DWELL_TIMEOUT_MS - SystemClock.elapsedRealtime()
            val delay = if (remaining <= 0) DWELL_MIN_OVERDUE_MS else maxOf(remaining, DWELL_MIN_MS)
            runCatching {
                val alarms = ctx.getSystemService(AlarmManager::class.java)
                val at = SystemClock.elapsedRealtime() + delay
                val intent = dwellIntent(ctx, visit, rule.revision)
                // Exact when allowed (e.g. battery-optimisation exempt); inexact can drift by minutes.
                val exact = alarms.canScheduleExactAlarms()
                if (exact) alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, intent)
                else alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, intent)
                dwellKey = key
                GymAutomationDiagnostics.record(ctx, "alarm scheduled source=dwell delayMs=$delay exact=$exact")
            }.onFailure {
                GymAutomationDiagnostics.record(ctx, "alarm schedule_failed source=dwell error=${it.javaClass.simpleName}")
            }
        }

        /** The alarm fired: forget it so a still-running timer can be rescheduled after the check. */
        fun onDwellAlarm() { dwellKey = null }

        private fun dwellIntent(ctx: Context, visit: String?, revision: Long) = PendingIntent.getBroadcast(
            ctx, DWELL_ALARM, Intent(ctx, GymGeofenceReceiver::class.java)
                .setAction(GymGeofenceReceiver.ACTION_DWELL_CHECK)
                .putExtra(EXTRA_VISIT, visit).putExtra(EXTRA_REVISION, revision),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        private fun scheduler(ctx: Context) = ctx.getSystemService(JobScheduler::class.java)

        private fun schedule(ctx: Context, id: Int, delayMs: Long, extras: PersistableBundle = PersistableBundle(),
                             source: String = "registration") {
            runCatching {
                val job = JobInfo.Builder(id, ComponentName(ctx, GymAutomationJobs::class.java))
                    .setMinimumLatency(delayMs)
                    .setExtras(extras)
                    .build()
                val accepted = scheduler(ctx).schedule(job) == JobScheduler.RESULT_SUCCESS
                GymAutomationDiagnostics.record(ctx, "job scheduled source=$source delayMs=$delayMs accepted=$accepted")
            }.onFailure {
                GymAutomationDiagnostics.record(ctx, "job schedule_failed source=$source error=${it.javaClass.simpleName}")
            }
        }
    }
}
