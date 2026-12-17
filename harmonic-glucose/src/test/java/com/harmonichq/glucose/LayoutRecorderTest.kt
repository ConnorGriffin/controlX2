package com.harmonichq.glucose

import androidx.test.core.app.ApplicationProvider
import com.harmonichq.glucose.notification.LayoutRecorder
import com.harmonichq.glucose.notification.NotificationPart
import com.harmonichq.glucose.notification.NotificationSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LayoutRecorderTest {
    private val snapshot = NotificationSnapshot(
        "com.dexcom.g7", 1_700_000_000_000L, 1_700_000_000_000L, true,
        listOf(
            NotificationPart("view:content/glucose_value:TextView", "123 mg/dL"),
            NotificationPart("view:content/0x7f0a0012:TextView", "5.6"),
            NotificationPart("view:content/arrow:ImageView#desc", "Rising"),
        ),
    )

    /** Every line but the package name, which is not a reading. */
    private fun contentLines(text: String) = text.lines().filterNot { it.startsWith("package: ") }.joinToString("\n")

    @Test fun `the description keeps the layout and no digit`() {
        val text = LayoutRecorder.describe(snapshot, "2 numbers")
        assertTrue(text.contains("package: com.dexcom.g7"))
        assertFalse(contentLines(text).any { it.isDigit() })
        assertTrue(text.contains("view:content/glucose_value:TextView = ### mg/dL"))
        assertTrue(text.contains("view:content/#x#f#a####:TextView = #.#"))
        assertTrue(text.contains("view:content/arrow:ImageView#desc = Rising"))
    }

    @Test fun `recordings are kept to the last twenty and can be cleared`() {
        val recorder = LayoutRecorder(ApplicationProvider.getApplicationContext())
        repeat(25) { recorder.record(snapshot, "no number"); Thread.sleep(2) }
        assertEquals(LayoutRecorder.KEEP, recorder.count())
        assertFalse(contentLines(recorder.allText()).any { it.isDigit() })
        recorder.clear()
        assertEquals(0, recorder.count())
    }
}
