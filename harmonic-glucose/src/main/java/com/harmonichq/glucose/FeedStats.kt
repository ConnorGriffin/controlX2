package com.harmonichq.glucose

/** How well the feed kept up over the last day: the answer to the one-day test. */
data class FeedStats(
    /** Readings stored after the window's start. */
    val received: Int,
    /** Readings Dexcom would have taken in the window, rounded: 288 for a full day. */
    val expected: Int,
    /** The longest stretch in the window with no reading, counting up to now. */
    val longestGapMs: Long,
    /** Where the window starts: a day ago, or the first reading ever if later. */
    val windowStartMs: Long,
) {
    companion object {
        const val DAY_MS = 24 * 60 * 60_000L
        const val INTERVAL_MS = 5 * 60_000L

        /**
         * [readings] are the stored readings from the last day, oldest first.
         * [firstEverMs] is the first reading ever stored, so a feed that started
         * an hour ago is judged on that hour, not on the day before it.
         */
        fun of(readings: List<GlucoseReading>, nowMs: Long, firstEverMs: Long?): FeedStats {
            val dayAgo = nowMs - DAY_MS
            val start = maxOf(dayAgo, firstEverMs ?: nowMs)
            val inWindow = readings.filter { it.timeMs > start && it.timeMs <= nowMs }
            val expected = Math.round((nowMs - start).toDouble() / INTERVAL_MS).toInt().coerceAtMost(288)
            val times = listOf(start) + inWindow.map { it.timeMs } + nowMs
            val longestGap = times.zipWithNext { a, b -> b - a }.maxOrNull() ?: 0L
            return FeedStats(inWindow.size, expected, longestGap, start)
        }
    }
}
