package com.harmonichq.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SettingsCaptureTest {
    private val hour = SettingsCapture.EVERY_MS
    private var change: Long? = null
    private var reachable = true
    private val written = mutableListOf<String>()
    private val capture = SettingsCapture(
        newestChange = { change },
        read = { if (reachable) "settings" else throw IllegalStateException("pump not connected") },
        write = { written += it },
    )

    @Test
    fun theFirstPassCaptures() = runBlocking {
        assertEquals(SettingsCapture.Mark(10 * hour, null), capture.pass(10 * hour, SettingsCapture.Mark(0, null)))
        assertEquals(1, written.size)
    }

    @Test
    fun anHourAfterTheLastCaptureItCapturesAgain() = runBlocking {
        val last = SettingsCapture.Mark(10 * hour, null)
        assertEquals(last, capture.pass(11 * hour - 1, last))
        assertEquals(0, written.size)
        capture.pass(11 * hour, last)
        assertEquals(1, written.size)
    }

    @Test
    fun aSettingsChangeInThePumpsHistoryCapturesAtOnce() = runBlocking {
        change = 500
        val last = SettingsCapture.Mark(10 * hour, 400)
        assertEquals(SettingsCapture.Mark(10 * hour + 60_000, 500), capture.pass(10 * hour + 60_000, last))
        assertEquals(1, written.size)
        // The same change again is not a new one.
        capture.pass(10 * hour + 120_000, SettingsCapture.Mark(10 * hour + 60_000, 500))
        assertEquals(1, written.size)
    }

    @Test
    fun aPumpOutOfReachKeepsTheCaptureDue() {
        reachable = false
        val last = SettingsCapture.Mark(0, null)
        assertThrows(IllegalStateException::class.java) { runBlocking { capture.pass(10 * hour, last) } }
        assertEquals(0, written.size)
    }
}
