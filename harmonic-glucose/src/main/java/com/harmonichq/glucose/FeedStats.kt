package com.harmonichq.glucose

/** How well the feed kept up over the last day: the answer to the one-day test. */
data class FeedStats(
    /** Readings stored after the window's start. */
    val received: Int,
    /** Readings Dexcom would have taken in the window, rounded: 288 for a full day. */
    val expected: Int,
    /** The longest stretch in the window with no reading, counting up to now. */
    val longestGapMs: Long,
    /** Where the window starts: a day ago, or the first reading this phone received if later. */
    val windowStartMs: Long,
    /** The middle of how long on-time readings took to reach the phone after the sensor took them. */
    val medianDelayMs: Long?,
    /** Readings that arrived more than [LATE_MS] after their time: missed, then fetched after a gap. */
    val filledLate: Int,
) {
    companion object {
        const val DAY_MS = 24 * 60 * 60_000L
        const val INTERVAL_MS = 5 * 60_000L
        const val LATE_MS = 10 * 60_000L

        /**
         * [readings] are the stored readings from the last day, oldest first.
         * [firstArrivedMs] is when this phone received its first reading, so a
         * feed that started an hour ago is judged on that hour.
         */
        fun of(readings: List<GlucoseReading>, nowMs: Long, firstArrivedMs: Long?): FeedStats {
            val start = maxOf(nowMs - DAY_MS, firstArrivedMs ?: nowMs)
            val inWindow = readings.filter { it.timeMs > start && it.timeMs <= nowMs }
            val expected = Math.round((nowMs - start).toDouble() / INTERVAL_MS).toInt().coerceAtMost(288)
            val times = listOf(start) + inWindow.map { it.timeMs } + nowMs
            val longestGap = times.zipWithNext { a, b -> b - a }.maxOrNull() ?: 0L
            val delays = inWindow.map { it.arrivedMs - it.timeMs }
            val onTime = delays.filter { it <= LATE_MS }.sorted()
            return FeedStats(
                received = inWindow.size,
                expected = expected,
                longestGapMs = longestGap,
                windowStartMs = start,
                medianDelayMs = onTime.getOrNull(onTime.size / 2),
                filledLate = delays.count { it > LATE_MS },
            )
        }
    }
}
