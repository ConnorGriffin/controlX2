package com.harmonichq.bolus

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** ControlX2's pending bolus confirmation, as the bolus layer reads it. Every value is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ControlX2PumpLinkTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val prefs = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)

    @After
    fun teardown() {
        ControlX2PumpLink.detach()
        prefs.edit().clear().commit()
    }

    private fun pendingAt(timeMs: Long) {
        prefs.edit().putString("initiateBolusRequest", "00").putLong("initiateBolusTime", timeMs).commit()
        ControlX2PumpLink.attach(context, { true }, {}, {}) { 1001 }
    }

    @Test
    fun aConfirmationStampedAfterTheClockMovedBackStillCounts() {
        pendingAt(System.currentTimeMillis() + 5 * 60_000)

        assertTrue(ControlX2PumpLink.controlX2Pending)
    }

    @Test
    fun aConfirmationPastItsWindowDoesNot() {
        pendingAt(System.currentTimeMillis() - 61_000)

        assertFalse(ControlX2PumpLink.controlX2Pending)
    }
}
