package com.harmonichq.android

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.Prefs
import com.jwoglom.pumpx2.pump.PumpState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

/** Send a problem report: the logs, zipped, with every secret taken out. Every value is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ProblemReportTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    private fun log(name: String, vararg lines: String) = File(context.filesDir, name).writeText(lines.joinToString("\n"))

    private fun report(): String {
        val zip = ZipFile(problemReport(context))
        return zip.entries().toList().joinToString("\n") { zip.getInputStream(it).bufferedReader().readText() }
    }

    @Test
    fun theLogsGoWithoutTheCodeOrAnyStoredSecret() {
        PumpState.setPairingCode(context, "a1b2c3d4e5f6g7h8")
        PumpState.setJpakeDerivedSecret(context, "0f0e0d0c0b0a")
        Prefs(context).setTandemSourceEmail("someone@example.invalid")
        Prefs(context).setTandemSourcePassword("made-up-password")
        log(
            "debugLog-MUA.txt",
            "12:00:01 I mobile sendMessage: /to-server/set-pairing-code 417256",
            "12:00:02 W invalid-pairing-code with code: 417256",
            "12:00:03 I enterPairingCode: 417256 SHORT_6CHAR",
            "12:00:04 D derived 0f0e0d0c0b0a and a1b2c3d4e5f6g7h8 in passing",
            "12:00:05 I tandem source login someone@example.invalid made-up-password",
            "12:00:06 I pump connected",
        )
        log("debugLog-CS.txt", "12:00:07 D Authorization: Bearer madeuptoken123", "12:00:08 I cgm reading")

        val text = report()

        listOf("417256", "a1b2c3d4e5f6g7h8", "0f0e0d0c0b0a", "someone@example.invalid", "made-up-password", "madeuptoken123")
            .forEach { assertFalse("$it is in the report", it in text) }
        assertTrue("12:00:06 I pump connected" in text)
        assertTrue("12:00:08 I cgm reading" in text)
        assertTrue("/to-server/set-pairing-code" in text)
    }

    @Test
    fun itOpensTheShareSheetAddressedToNoOne() {
        log("debugLog-MUA.txt", "12:00:06 I pump connected")

        shareProblemReport(context)

        val chooser = shadowOf(androidx.test.core.app.ApplicationProvider.getApplicationContext<android.app.Application>()).nextStartedActivity
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)!!
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("application/zip", send.type)
        assertNull(send.getStringArrayExtra(Intent.EXTRA_EMAIL))
        assertTrue(send.getParcelableExtra(Intent.EXTRA_STREAM, android.net.Uri::class.java) != null)
    }
}
