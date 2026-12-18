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

    /**
     * Deliver on a suggestion: sends a bolus of its units only if [suggestion] is still the live
     * one with that amount. Null, with nothing sent, when a new reading changed or ended it.
     */
    suspend fun deliver(suggestion: Suggestion): Answer?

    /** Dismiss: hides [suggestion] until oref0 stops suggesting. */
    fun dismiss(suggestion: Suggestion)

    /** Dismiss on Carbs needed: hides [carbs] until oref0 stops asking for carbs. */
    fun dismiss(carbs: CarbsNeeded)

    /**
     * A pre-bolus (#54): a bolus of [hundredths] with no carbs, worked out down to [target] mg/dL,
     * [belowTarget] hundredths of it below the pump's target. Once the pump has it (Sent to pump,
     * also after Check again) it is [NowState.preBolus] until finished, ended or lapsed.
     */
    suspend fun preBolus(hundredths: Int, target: Int, belowTarget: Int): Answer

    /**
     * Finish of [preBolus]: a bolus of [hundredths] for [carbs], [preBolusLine] hundredths taken off
     * for it. Sent to pump ends the pre-bolus.
     */
    suspend fun finish(preBolus: PreBolus, hundredths: Int, carbs: Int, preBolusLine: Int): Answer

    /** X: ends [preBolus] at once. */
    fun endPreBolus(preBolus: PreBolus)

    /** Undo, on the bar X leaves: [preBolus] is pending again, still lapsing from when it was sent. */
    fun undoEndPreBolus(preBolus: PreBolus)

    /** Nothing: no reading, no pump, and a clock that stands still, so a picture of it never changes. */
    object None : NowLink {
        override val state = NowState(nowMs = 0, zone = ZoneOffset.UTC)
        override fun refresh() {}
        override suspend fun quote(carbs: Int, bloodSugar: Int?): Quote? = null
        override suspend fun bolus(hundredths: Int, carbs: Int) = error("no pump")
        override suspend fun check(bolusId: String) = error("no pump")
        override suspend fun cancel(bolusId: String) = error("no pump")
        override suspend fun logCarbs(grams: Int) = error("no pump")
        override suspend fun deliver(suggestion: Suggestion): Answer? = null
        override fun dismiss(suggestion: Suggestion) {}
        override fun dismiss(carbs: CarbsNeeded) {}
        override suspend fun preBolus(hundredths: Int, target: Int, belowTarget: Int) = error("no pump")
        override suspend fun finish(preBolus: PreBolus, hundredths: Int, carbs: Int, preBolusLine: Int) = error("no pump")
        override fun endPreBolus(preBolus: PreBolus) {}
        override fun undoEndPreBolus(preBolus: PreBolus) {}
    }
}

/**
 * What Now shows, as of [nowMs] (epoch milliseconds) in [zone].
 *
 * [readings] are the day's Dexcom readings, oldest first. [bolusAllowed] is ControlX2's "actions
 * affecting insulin delivery": without it Bolus cannot be tapped. [bolus] is the Harmonic bolus
 * in progress. [bolusTimesMs] are the pump's boluses, for the chart's dots. [suggestion] is
 * oref0's suggested bolus while one is live and not dismissed, [carbsNeeded] its carbs needed
 * likewise. [preBolus] is the pre-bolus
 * pending; [preBolusTarget] is Settings' Pre-bolus target, mg/dL.
 */
data class NowState(
    val nowMs: Long = System.currentTimeMillis(),
    val zone: ZoneId = ZoneId.systemDefault(),
    val readings: List<GlucoseReading> = emptyList(),
    val bolusAllowed: Boolean = false,
    val bolus: CurrentBolus? = null,
    val bolusTimesMs: List<Long> = emptyList(),
    val suggestion: Suggestion? = null,
    val carbsNeeded: CarbsNeeded? = null,
    val preBolus: PreBolus? = null,
    val preBolusTarget: Int = PreBolus.DEFAULT_TARGET,
)

/**
 * A pre-bolus the pump took and that is not yet finished, ended or lapsed (#54): [hundredths] sent
 * at [sentMs] (epoch ms, its Sent to pump), worked out down to [target] mg/dL, [belowTarget]
 * hundredths of it below the pump's target.
 */
data class PreBolus(val id: String, val sentMs: Long, val hundredths: Int, val target: Int, val belowTarget: Int) {
    companion object {
        /** Settings' Pre-bolus target until he changes it. */
        const val DEFAULT_TARGET = 80
        /** A pre-bolus with no tap this long after Sent to pump lapses. */
        const val LAPSES_AFTER_MS = 30 * 60_000L
    }
}

/**
 * oref0's suggested bolus (docs/oref0.md), good until the next reading. [hundredths] is the amount
 * on show; [headingTo] is oref0's eventual BG in mg/dL and [stillNeeded] its insulin still needed,
 * in hundredths.
 */
data class Suggestion(
    val id: String,
    val hundredths: Int,
    val headingTo: Int?,
    val stillNeeded: Int?,
)

/**
 * Carbs needed: the carbs oref0 asks for (docs/oref0.md) while its forecast goes low even with the
 * basal cut to zero, good until the next reading. [grams] is the amount on show; [headingTo] is
 * oref0's eventual BG in mg/dL and [lowInMinutes] how soon oref0 says they are needed.
 */
data class CarbsNeeded(
    val id: String,
    val grams: Int,
    val headingTo: Int?,
    val lowInMinutes: Int?,
)
