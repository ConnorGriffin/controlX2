package com.harmonichq.dexcomtest

import android.app.Application
import com.harmonichq.glucose.Glucose

/**
 * Only in the fakeServer build, for the emulator check: points the feed at the
 * fake Share server whose address the check wrote into `share_url` over adb.
 * The build Connor installs has neither this class nor plain-HTTP access.
 */
class FakeServerApp : Application() {
    override fun onCreate() {
        super.onCreate()
        getSharedPreferences("dexcom-test", MODE_PRIVATE).getString("share_url", null)?.let {
            Glucose.serverOverrideForTesting = it
        }
    }
}
