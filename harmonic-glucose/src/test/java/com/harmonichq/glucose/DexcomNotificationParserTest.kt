package com.harmonichq.glucose

import com.harmonichq.glucose.notification.DexcomNotificationParser.parse
import com.harmonichq.glucose.notification.NotificationPart
import com.harmonichq.glucose.notification.NotificationSnapshot
import com.harmonichq.glucose.notification.Parsed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// Every reading here is made up.
class DexcomNotificationParserTest {
    private fun layout(vararg texts: String, pkg: String = "com.dexcom.g7", ongoing: Boolean = true) =
        NotificationSnapshot(
            packageName = pkg, postTimeMs = 0, whenMs = 0, ongoing = ongoing,
            parts = texts.mapIndexed { i, t -> NotificationPart("view:content/text$i:TextView", t) },
        )

    @Test fun `reads the one number in the layout`() =
        assertEquals(Parsed.Reading(123), parse(layout("123", "Dexcom G7")))

    @Test fun `ignores unit and arrow beside the number`() {
        assertEquals(Parsed.Reading(150), parse(layout("150 mg/dL →")))
        assertEquals(Parsed.Reading(88), parse(layout("88 mg/dL↘")))
    }

    @Test fun `reads mmol per litre and converts it`() {
        assertEquals(Parsed.Reading(101), parse(layout("5.6 mmol/L")))
        assertEquals(Parsed.Reading(101), parse(layout("5,6")))
        assertEquals(Parsed.Reading(108), parse(layout("6", "mmol/L")))
    }

    @Test fun `out of range values are unreadable`() {
        assertTrue(parse(layout("39")) is Parsed.Unreadable)
        assertTrue(parse(layout("401")) is Parsed.Unreadable)
        assertTrue(parse(layout("30.1 mmol/L")) is Parsed.Unreadable)
    }

    @Test fun `LOW and HIGH are readings at the sensor's limits`() {
        assertEquals(Parsed.Reading(40, Bound.BELOW), parse(layout("LOW")))
        assertEquals(Parsed.Reading(400, Bound.ABOVE), parse(layout("High")))
    }

    @Test fun `dashes mean no reading`() = assertEquals(Parsed.NoReading, parse(layout("---", "Signal loss")))

    @Test fun `two numbers are unreadable`() =
        assertEquals(Parsed.Unreadable("2 numbers"), parse(layout("123", "118")))

    @Test fun `text with no number is unreadable`() =
        assertEquals(Parsed.Unreadable("no number"), parse(layout("Sensor warmup", "Time left: soon")))

    @Test fun `times and minutes-ago text are not readings`() =
        assertEquals(Parsed.Reading(97), parse(layout("97", "10:42 AM", "5 min ago")))

    @Test fun `alerts and other apps are not glucose`() {
        assertEquals(Parsed.NotGlucose, parse(layout("54", ongoing = false)))
        assertEquals(Parsed.NotGlucose, parse(layout("123", pkg = "com.example.other")))
    }

    @Test fun `falls back to the title when there is no layout`() {
        val s = NotificationSnapshot(
            "com.dexcom.g7", 0, 0, true,
            listOf(NotificationPart("extra:android.title", "142 mg/dL"), NotificationPart("extra:android.text", "Updated 2 min ago")),
        )
        assertEquals(Parsed.Reading(142), parse(s))
    }

    @Test fun `content descriptions are not read as the value`() {
        val s = layout("131").let {
            it.copy(parts = it.parts + NotificationPart("view:content/arrow:ImageView#desc", "Rising 2 mg/dL per minute"))
        }
        assertEquals(Parsed.Reading(131), parse(s))
    }

    @Test fun `a layout that could not be drawn says so`() {
        val s = NotificationSnapshot(
            "com.dexcom.g7", 0, 0, true,
            listOf(NotificationPart("failed:content", "InflateException: boom")),
        )
        assertEquals(Parsed.Unreadable("layout could not be drawn"), parse(s))
    }

    @Test fun `no text at all is unreadable`() =
        assertEquals(Parsed.Unreadable("no text"), parse(layout()))
}
