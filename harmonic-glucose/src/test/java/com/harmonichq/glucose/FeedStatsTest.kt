package com.harmonichq.glucose

import org.junit.Assert.assertEquals
import org.junit.Test

class FeedStatsTest {
    private val min = 60_000L
    private val now = 1_700_000_000_000L

    private fun every5(fromMinutesAgo: Int, toMinutesAgo: Int) =
        (fromMinutesAgo downTo toMinutesAgo step 5).map { GlucoseReading(now - it * min, 100, null) }

    @Test fun `a full day is 288 of 288 with a five minute gap`() {
        val readings = every5(1435, 0)
        val s = FeedStats.of(readings, now, firstEverMs = now - 30 * FeedStats.DAY_MS)
        assertEquals(288, s.received)
        assertEquals(288, s.expected)
        assertEquals(5 * min, s.longestGapMs)
    }

    @Test fun `a missed hour is the longest gap`() {
        val readings = every5(1435, 0).filterNot { it.timeMs in (now - 600 * min)..(now - 545 * min) }
        val s = FeedStats.of(readings, now, firstEverMs = now - 30 * FeedStats.DAY_MS)
        assertEquals(276, s.received)
        assertEquals(65 * min, s.longestGapMs)
    }

    @Test fun `the gap since the last reading counts`() {
        val s = FeedStats.of(every5(1435, 120), now, firstEverMs = now - 30 * FeedStats.DAY_MS)
        assertEquals(120 * min, s.longestGapMs)
    }

    @Test fun `a feed started two hours ago is judged on two hours`() {
        val s = FeedStats.of(every5(120, 0), now, firstEverMs = now - 120 * min)
        assertEquals(24, s.received)
        assertEquals(24, s.expected)
        assertEquals(now - 120 * min, s.windowStartMs)
    }

    @Test fun `readings out of step with the start still count as expected`() {
        val start = now - 14 * min - 50_000
        val readings = listOf(4.7, 9.75, 14.8).map { GlucoseReading(start + (it * min).toLong(), 100, null) }
        val s = FeedStats.of(readings, now, firstEverMs = start)
        assertEquals(3, s.received)
        assertEquals(3, s.expected)
    }

    @Test fun `no readings at all`() {
        val s = FeedStats.of(emptyList(), now, firstEverMs = null)
        assertEquals(0, s.received)
        assertEquals(0, s.expected)
    }
}
