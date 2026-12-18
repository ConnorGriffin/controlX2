package com.harmonichq.android

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.CommService
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.shared.enums.DeviceRole
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The phone finishing its start, or Harmonic being updated, brings its service back, once the app has been set up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class StartOnBootTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = Prefs(app)

    @After fun clear() {
        app.getSharedPreferences("WearX2", 0).edit().clear().commit()
    }

    private fun boot(action: String = Intent.ACTION_BOOT_COMPLETED) {
        StartOnBoot().onReceive(app, Intent(action))
    }

    private fun startedService(): Intent? = shadowOf(app).nextStartedService

    @Test fun `the receiver is in the manifest for the phone starting`() {
        val receivers = app.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED).setPackage(app.packageName), 0)
        assertEquals(listOf(StartOnBoot::class.java.name), receivers.map { it.activityInfo.name })
    }

    @Test fun `the receiver is in the manifest for Harmonic being updated`() {
        val receivers = app.packageManager.queryBroadcastReceivers(Intent(Intent.ACTION_MY_PACKAGE_REPLACED).setPackage(app.packageName), 0)
        assertEquals(listOf(StartOnBoot::class.java.name), receivers.map { it.activityInfo.name })
    }

    @Test fun `a set-up app starts its service again when it is updated`() {
        prefs.setTosAccepted(true)
        prefs.setServiceEnabled(true)
        boot(Intent.ACTION_MY_PACKAGE_REPLACED)
        assertEquals(CommService::class.java.name, startedService()?.component?.className)
    }

    @Test fun `a service turned off stays off after an update`() {
        prefs.setTosAccepted(true)
        prefs.setServiceEnabled(false)
        boot(Intent.ACTION_MY_PACKAGE_REPLACED)
        assertNull(startedService())
    }

    @Test fun `a set-up app starts its service when the phone starts`() {
        prefs.setTosAccepted(true)
        prefs.setServiceEnabled(true)
        boot()
        assertEquals(CommService::class.java.name, startedService()?.component?.className)
    }

    @Test fun `an app never set up stays off`() {
        boot()
        assertNull(startedService())
    }

    @Test fun `a service turned off stays off`() {
        prefs.setTosAccepted(true)
        prefs.setServiceEnabled(false)
        boot()
        assertNull(startedService())
    }

    @Test fun `a phone that is not the pump's host stays off`() {
        prefs.setTosAccepted(true)
        prefs.setServiceEnabled(true)
        prefs.setDeviceRole(DeviceRole.CLIENT)
        boot()
        assertNull(startedService())
    }

    @Test fun `other broadcasts start nothing`() {
        prefs.setTosAccepted(true)
        prefs.setServiceEnabled(true)
        boot(Intent.ACTION_TIMEZONE_CHANGED)
        assertNull(startedService())
    }
}
