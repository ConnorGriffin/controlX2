package com.harmonichq.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class PumpClockTest {
    private val denver = PumpClock(ZoneId.of("America/Denver"))

    private fun pumpTime(wall: String) =
        LocalDateTime.parse(wall).toEpochSecond(ZoneOffset.UTC) - 1199145600L

    private fun utc(instant: String) = Instant.parse(instant).epochSecond

    @Test
    fun dexcomsInstantBecomesThePumpsWallClock() {
        assertEquals("2026-12-01 08:02:30", denver.wallClock(Instant.parse("2026-12-01T15:02:30.400Z").toEpochMilli()))
    }

    @Test
    fun aPumpTimeIsItsInstantInThePumpsZone() {
        assertEquals(utc("2026-12-01T15:00:00Z"), denver.epochSec(pumpTime("2026-12-01T08:00:00")))
    }

    @Test
    fun theRepeatedHourIsTheFirstOneAndTheSkippedHourCountsOnAsOnTheWebsite() {
        // Clocks go back on 1 November 2026: 01:30 comes first in daylight time (UTC-6).
        assertEquals(utc("2026-11-01T07:30:00Z"), denver.epochSec(pumpTime("2026-11-01T01:30:00")))
        // Clocks go forward on 8 March 2026: 02:30 does not exist, and counts on from standard time (UTC-7).
        assertEquals(utc("2026-03-08T09:30:00Z"), denver.epochSec(pumpTime("2026-03-08T02:30:00")))
    }
}
