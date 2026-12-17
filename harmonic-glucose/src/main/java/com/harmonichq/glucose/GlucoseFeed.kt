package com.harmonichq.glucose

import kotlinx.coroutines.flow.StateFlow

/**
 * The current glucose reading and the ones before it, from whichever Dexcom
 * source feeds it. Today that is the Dexcom app's notification on this phone.
 *
 * Dexcom's cloud (Share) would be a second source behind this same interface:
 * a poller that turns each cloud entry into a [GlucoseReading] with
 * [Source.CLOUD] and stores it in [ReadingStore]. A cloud entry carries the
 * sensor's own time and trend, while a notification reading carries its arrival
 * time and a worked-out trend, so the two land within [ReadingStore.MIN_SPACING_MS]
 * of each other and the store keeps one. The cloud can also fill gaps after the
 * fact, which needs one addition to the store: accepting a reading older than
 * the newest when no stored reading sits within [ReadingStore.MIN_SPACING_MS] of
 * it. Callers of this interface never learn which source supplied a reading.
 */
interface GlucoseFeed {
    /** The newest reading, or null when none has arrived. */
    fun latest(): GlucoseReading?

    /** Readings at or after [sinceMs] (epoch milliseconds), oldest first. */
    fun since(sinceMs: Long): List<GlucoseReading>

    /** The newest reading, updated as readings arrive. */
    val changes: StateFlow<GlucoseReading?>
}

data class GlucoseReading(
    /** When Dexcom took the reading, epoch milliseconds. */
    val timeMs: Long,
    /**
     * mg/dL. For [Bound.BELOW] and [Bound.ABOVE] this is the sensor's limit
     * (40 or 400) and the true value is past it.
     */
    val mgdl: Int,
    /** Null when the trend cannot be known. */
    val trend: Trend?,
    val bound: Bound = Bound.NONE,
    val source: Source = Source.NOTIFICATION,
)

/** Dexcom's seven trend arrows. */
enum class Trend(val arrow: String) {
    DOUBLE_UP("⇈"),
    SINGLE_UP("↑"),
    FORTY_FIVE_UP("↗"),
    FLAT("→"),
    FORTY_FIVE_DOWN("↘"),
    SINGLE_DOWN("↓"),
    DOUBLE_DOWN("⇊"),
}

/** Dexcom shows LOW under 40 mg/dL and HIGH over 400. */
enum class Bound { NONE, BELOW, ABOVE }

enum class Source { NOTIFICATION, CLOUD }
