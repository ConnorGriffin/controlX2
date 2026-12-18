package com.harmonichq.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jwoglom.controlx2.CommService
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.shared.enums.DeviceRole
import timber.log.Timber

/**
 * Starts Harmonic's service when the phone finishes starting, and after
 * Harmonic is updated (an update stops it), so readings, the pump and the
 * watch come back without opening the app, as Tandem's app does.
 * It starts only a service the app has already run: set up, turned on, and
 * talking to the pump itself. Missing Bluetooth permissions are the service's
 * own check, as when the app starts it.
 */
class StartOnBoot : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val prefs = Prefs(context)
        if (!prefs.tosAccepted() || !prefs.serviceEnabled() || prefs.deviceRole() != DeviceRole.PUMP_HOST) {
            Timber.i("StartOnBoot: service not set up, not started")
            return
        }
        Timber.i("StartOnBoot: starting the service")
        context.startForegroundService(Intent(context, CommService::class.java))
    }
}
