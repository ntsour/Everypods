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

@file:OptIn(ExperimentalEncodingApi::class)

package io.automated.ventures.everypods.receivers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlin.io.encoding.ExperimentalEncodingApi
import io.automated.ventures.everypods.services.AirPodsService

class BootReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        android.util.Log.i(io.automated.ventures.everypods.startup.StartupGate.TAG, "boot receiver action=${intent?.action}")
        if (context != null && (intent?.action == Intent.ACTION_BOOT_COMPLETED || intent?.action == Intent.ACTION_MY_PACKAGE_REPLACED)) {
            runCatching { io.automated.ventures.everypods.utils.Autostart.recordStart(context, intent.action) }
            val pending = goAsync()
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            val finished = java.util.concurrent.atomic.AtomicBoolean()
            val finish = Runnable { if (finished.compareAndSet(false, true)) pending.finish() }
            handler.postDelayed(finish, 8_000)
            io.automated.ventures.everypods.automation.GymAutomationDiagnostics.record(context, "system event=${intent.action}")
            try {
                io.automated.ventures.everypods.automation.GymGeofenceRegistrar.sync(context, force = true) {
                    handler.removeCallbacks(finish)
                    finish.run()
                }
            } catch (e: Exception) {
                io.automated.ventures.everypods.automation.GymAutomationDiagnostics.record(context, "registration exception=${e.javaClass.simpleName}")
                finish.run()
            }
        }
        when (intent?.action) {
            Intent.ACTION_MY_PACKAGE_REPLACED -> try { context?.startForegroundService(
                Intent(
                    context,
                    AirPodsService::class.java
                )
            ) } catch (e: Exception) { e.printStackTrace() }
            Intent.ACTION_BOOT_COMPLETED -> try { context?.startForegroundService(
                Intent(
                    context,
                    AirPodsService::class.java
                )
            ) } catch (e: Exception) { e.printStackTrace() }
        }
    }
}
