package com.harmonichq.glucose

/** How well the feed kept up over the last day: the answer to the one-day test. */
data class FeedStats(
    /** Readings stored from the last day. */
    val received: Int,
    /** Readings Dexcom takes in a day. */
    val expected: Int,
    /** The longest stretch in the last day with no reading, counting up to now. */
    val longestGapMs: Long,
    /** The middle of how long on-time readings took to reach the phone after the sensor took them. */
    val medianDelayMs: Long?,
    /** Readings that arrived more than [LATE_MS] after their time: missed, then fetched after a gap. */
    val filledLate: Int,
) {
    companion object {
        const val DAY_MS = 24 * 60 * 60_000L
        const val INTERVAL_MS = 5 * 60_000L
        const val LATE_MS = 10 * 60_000L
        const val PER_DAY = (DAY_MS / INTERVAL_MS).toInt()

        /**
         * [readings] are the stored readings from the last day, oldest first.
         * [firstArrivedMs] is when this phone received its first reading: the day
         * fetched at sign-in arrived then, so it says nothing about delays.
         */
        fun of(readings: List<GlucoseReading>, nowMs: Long, firstArrivedMs: Long?): FeedStats {
            val start = nowMs - DAY_MS
            val inWindow = readings.filter { it.timeMs > start && it.timeMs <= nowMs }
            val times = listOf(start) + inWindow.map { it.timeMs } + nowMs
            val longestGap = times.zipWithNext { a, b -> b - a }.maxOrNull() ?: 0L
            val since = (firstArrivedMs ?: nowMs) - LATE_MS
            val delays = inWindow.filter { it.timeMs >= since }.map { it.arrivedMs - it.timeMs }
            val onTime = delays.filter { it <= LATE_MS }.sorted()
            return FeedStats(
                received = inWindow.size,
                expected = PER_DAY,
                longestGapMs = longestGap,
                medianDelayMs = onTime.getOrNull(onTime.size / 2),
                filledLate = delays.count { it > LATE_MS },
            )
        }
    }
}
