package com.harmonichq.data

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/**
 * The pump's wall clock, worked out here with Android's zone data: Python on
 * Android has none, so the engine is only ever handed wall-clock times.
 */
internal class PumpClock(private val zone: ZoneId) {
    /** An instant on the pump's wall clock, as the engine stores times. */
    fun wallClock(epochMs: Long): String =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(epochMs), zone).format(FORMAT)

    /**
     * The instant of a pump time (seconds since 2008 on its wall clock). In the hour
     * that repeats when clocks go back this is the first one, and in the hour that is
     * skipped when they go forward it counts on from the hour before, both as
     * Python's zone-tagged times do on the website.
     */
    fun epochSec(pumpTimeSec: Long): Long =
        LocalDateTime.ofEpochSecond(pumpTimeSec + EPOCH_2008, 0, ZoneOffset.UTC).atZone(zone).toEpochSecond()

    private companion object {
        const val EPOCH_2008 = 1199145600L
        val FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}
