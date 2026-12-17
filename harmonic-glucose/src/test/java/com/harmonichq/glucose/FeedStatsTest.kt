package com.harmonichq.glucose

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FeedStatsTest {
    private val min = 60_000L
    private val now = 1_800_000_000_000L

    private fun every5(fromMinutesAgo: Int, toMinutesAgo: Int, delayMs: Long = 30_000) =
        (fromMinutesAgo downTo toMinutesAgo step 5).map {
            val t = now - it * min
            GlucoseReading(t, 100, null, arrivedMs = t + delayMs)
        }

    @Test fun `a full day is 288 of 288 with a five minute gap`() {
        val s = FeedStats.of(every5(1435, 0), now, firstArrivedMs = now - 30 * FeedStats.DAY_MS)
        assertEquals(288, s.received)
        assertEquals(288, s.expected)
        assertEquals(5 * min, s.longestGapMs)
        assertEquals(30_000L, s.medianDelayMs)
        assertEquals(0, s.filledLate)
    }

    @Test fun `a missed hour is the longest gap`() {
        val readings = every5(1435, 0).filterNot { it.timeMs in (now - 600 * min)..(now - 545 * min) }
        val s = FeedStats.of(readings, now, firstArrivedMs = now - 30 * FeedStats.DAY_MS)
        assertEquals(276, s.received)
        assertEquals(65 * min, s.longestGapMs)
    }

    @Test fun `the gap since the last reading counts`() {
        val s = FeedStats.of(every5(1435, 120), now, firstArrivedMs = now - 30 * FeedStats.DAY_MS)
        assertEquals(120 * min, s.longestGapMs)
    }

    @Test fun `the day fetched at sign-in counts as received but not as late`() {
        val signIn = now - 120 * min
        val backfill = every5(1435, 125).map { it.copy(arrivedMs = signIn) }
        val s = FeedStats.of(backfill + every5(120, 0), now, firstArrivedMs = signIn)
        assertEquals(288, s.received)
        assertEquals(288, s.expected)
        assertEquals(0, s.filledLate)
        assertEquals(30_000L, s.medianDelayMs)
    }

    @Test fun `readings fetched after a gap are counted as late, not in the median`() {
        val late = every5(60, 35, delayMs = 40 * min)
        val onTime = every5(30, 0, delayMs = 20_000)
        val s = FeedStats.of(late + onTime, now, firstArrivedMs = now - 30 * FeedStats.DAY_MS)
        assertEquals(6, s.filledLate)
        assertEquals(20_000L, s.medianDelayMs)
    }

    @Test fun `no readings at all`() {
        val s = FeedStats.of(emptyList(), now, firstArrivedMs = null)
        assertEquals(0, s.received)
        assertEquals(288, s.expected)
        assertEquals(FeedStats.DAY_MS, s.longestGapMs)
        assertNull(s.medianDelayMs)
    }
}
