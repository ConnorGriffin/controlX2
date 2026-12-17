package com.harmonichq.ui.now

import com.harmonichq.bolus.Answer
import com.harmonichq.bolus.BolusQuotes
import com.harmonichq.bolus.CurrentBolus
import com.harmonichq.bolus.Quote
import com.harmonichq.glucose.GlucoseReading
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Now as its screens see it: glucose, and the bolus and carbs requests. What the pump last
 * reported comes from the app's [com.harmonichq.ui.pump.PumpLink]. The app's implementation reads
 * glucose from Dexcom Share and sends every request through the bolus layer; the screens know
 * none of that.
 *
 * [state] is read during composition, so an implementation backs it with Compose state.
 * Each request makes its own id and is sent once: Try again is a new request.
 */
interface NowLink : BolusQuotes {
    val state: NowState

    /**
     * Now is on screen. Called when it comes to the front and every second it stays there: reads
     * again what changes without a message, the clock, the bolus in progress and whether a
     * bolus is allowed.
     */
    fun refresh()

    suspend fun bolus(hundredths: Int, carbs: Int): Answer
    suspend fun check(bolusId: String): Answer
    suspend fun cancel(bolusId: String): Answer
    suspend fun logCarbs(grams: Int): Answer

    /** Nothing: no reading, no pump, and a clock that stands still, so a picture of it never changes. */
    object None : NowLink {
        override val state = NowState(nowMs = 0, zone = ZoneOffset.UTC)
        override fun refresh() {}
        override suspend fun quote(carbs: Int, bloodSugar: Int?): Quote? = null
        override suspend fun bolus(hundredths: Int, carbs: Int) = error("no pump")
        override suspend fun check(bolusId: String) = error("no pump")
        override suspend fun cancel(bolusId: String) = error("no pump")
        override suspend fun logCarbs(grams: Int) = error("no pump")
    }
}

/**
 * What Now shows, as of [nowMs] (epoch milliseconds) in [zone].
 *
 * [readings] are the day's Dexcom readings, oldest first. [bolusAllowed] is ControlX2's "actions
 * affecting insulin delivery": without it Bolus cannot be tapped. [bolus] is the Harmonic bolus
 * in progress. [bolusTimesMs] are the pump's boluses, for the chart's dots.
 */
data class NowState(
    val nowMs: Long = System.currentTimeMillis(),
    val zone: ZoneId = ZoneId.systemDefault(),
    val readings: List<GlucoseReading> = emptyList(),
    val bolusAllowed: Boolean = false,
    val bolus: CurrentBolus? = null,
    val bolusTimesMs: List<Long> = emptyList(),
)
