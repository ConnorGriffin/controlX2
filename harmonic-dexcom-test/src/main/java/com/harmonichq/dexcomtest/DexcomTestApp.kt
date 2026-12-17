package com.harmonichq.dexcomtest

import android.app.Application
import com.harmonichq.glucose.Glucose

/**
 * Points the feed at a fake server when, and only when, the emulator check
 * wrote `share_url` into this app's preferences over adb. Nothing in the app
 * sets it, so on a phone the feed always talks to Dexcom.
 */
class DexcomTestApp : Application() {
    override fun onCreate() {
        super.onCreate()
        getSharedPreferences("dexcom-test", MODE_PRIVATE).getString("share_url", null)?.let {
            Glucose.serverOverrideForTesting = it
        }
    }
}
