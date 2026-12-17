package com.harmonichq.glucose

import kotlinx.coroutines.flow.StateFlow

/**
 * The current glucose reading and the ones before it, read from Dexcom Share,
 * and whether the feed is working.
 */
interface GlucoseFeed {
    /** The newest reading not after the phone's clock, or null when there is none. */
    fun latest(): GlucoseReading?

    /** Readings from [sinceMs] (epoch milliseconds) up to the phone's clock, oldest first. */
    fun since(sinceMs: Long): List<GlucoseReading>

    /** The newest reading, updated as readings arrive. */
    val changes: StateFlow<GlucoseReading?>

    /** Whether readings are coming in, and if not, why. */
    val state: StateFlow<FeedState>
}

data class GlucoseReading(
    /** When the sensor took the reading, by Dexcom's clock, epoch milliseconds. */
    val timeMs: Long,
    /** mg/dL, or null when Dexcom reports LOW or HIGH ([bound]) and has no number. */
    val mgdl: Int?,
    /** Dexcom's own trend arrow; null when Dexcom gives none. */
    val trend: Trend?,
    val bound: Bound = Bound.NONE,
    /** When this phone first received the reading, epoch milliseconds. */
    val arrivedMs: Long = timeMs,
) {
    init {
        require((mgdl == null) == (bound != Bound.NONE)) { "A reading has a number exactly when it is not LOW or HIGH" }
    }
}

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

/**
 * What the screens say about the feed. A [stopped] state asks Dexcom nothing
 * until the next sign-in, so nothing needs to keep running for it.
 */
enum class FeedState(val stopped: Boolean = false) {
    /** No Dexcom account is signed in. */
    SIGNED_OUT(stopped = true),
    /** Readings are coming in. */
    WORKING,
    /** The phone cannot reach the internet. */
    NO_INTERNET,
    /** Dexcom's server errs or does not answer. */
    DEXCOM_NOT_ANSWERING,
    /** Dexcom refused the username or password. */
    WRONG_PASSWORD(stopped = true),
    /** Dexcom refused the sign-in after too many attempts. */
    ACCOUNT_LOCKED(stopped = true),
    /** Dexcom answered the sign-in some other way than success. */
    SIGN_IN_REFUSED(stopped = true),
    /** Signed in, but Share has no recent readings: Share is off, or the sensor is not sending. */
    NO_READINGS,
}
