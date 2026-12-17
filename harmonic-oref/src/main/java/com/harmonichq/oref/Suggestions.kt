package com.harmonichq.oref

import java.time.Instant
import java.util.UUID
import kotlin.math.roundToInt

/**
 * What the phone knows at a new reading, for [Suggestions.at]. [inputs] is null with no reading or
 * no pump profile to work from.
 */
data class Moment(
    val now: Instant,
    /** Suggestions is on in Settings. */
    val on: Boolean,
    /** Control-IQ's Sleep activity is on. */
    val sleep: Boolean,
    val pumpConnected: Boolean,
    /** A bolus is running, or one has no answer yet. */
    val bolusBusy: Boolean,
    val inputs: Oref0Inputs?,
)

/**
 * The live suggestion. [id] names this reading's amount, so Deliver sends only what is on screen;
 * [runId] names the run of back-to-back readings it belongs to. [forecast] is the next hour of
 * oref0's forecast as epoch milliseconds and mg/dL. [answer] is oref0's whole answer, kept with it.
 */
data class Live(
    val runId: String,
    val id: String,
    val hundredths: Int,
    val headingTo: Int?,
    val stillNeeded: Int?,
    val forecast: List<Pair<Long, Int>>,
    val dismissed: Boolean,
    val answer: Oref0Suggestion,
)

/** What a reading did to the live suggestion. */
sealed interface Change {
    /** A run began: the one moment that alerts. */
    data class Started(val live: Live) : Change
    /** The same run, with this reading's amount. */
    data class Updated(val live: Live) : Change
    /** The run ended: oref0 stopped suggesting, or something now stops a suggestion. */
    data class Ended(val live: Live) : Change
    data object Nothing : Change
}

/**
 * oref0's suggested boluses, one run at a time (docs/design/harmonic-app.md, "Suggested boluses").
 * At each reading [at] asks oref0, unless something stops a suggestion: Suggestions off,
 * Control-IQ's Sleep, the pump not connected, a bolus running or with no answer, or nothing to work
 * from. A suggestion starts when oref0 suggests 0.05 U or more; back-to-back readings with one are
 * one run whose amount updates in place; it ends when oref0 suggests nothing or returns an error.
 * Dismiss hides a run until it ends; Deliver takes it, which ends it.
 *
 * Not thread-safe: the caller asks one thing at a time.
 */
class Suggestions(
    private val ask: suspend (Oref0Inputs) -> Oref0Suggestion,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    var live: Live? = null
        private set

    suspend fun at(moment: Moment): Change {
        val inputs = moment.inputs
        val answer = if (moment.on && !moment.sleep && moment.pumpConnected && !moment.bolusBusy && inputs != null) ask(inputs) else null
        val hundredths = answer?.takeIf { it.error == null }?.let { (it.smbUnits * 100).roundToInt() } ?: 0
        val was = live
        if (hundredths < MIN_HUNDREDTHS) {
            live = null
            return if (was != null) Change.Ended(was) else Change.Nothing
        }
        val next = Live(
            runId = was?.runId ?: newId(),
            id = newId(),
            hundredths = hundredths,
            headingTo = answer!!.eventualBg?.roundToInt(),
            stillNeeded = answer.insulinReq?.let { (it * 100).roundToInt() },
            forecast = forecast(answer, moment.now),
            dismissed = was?.dismissed ?: false,
            answer = answer,
        )
        live = next
        return if (was == null) Change.Started(next) else Change.Updated(next)
    }

    /** Dismiss: hides the run [id] belongs to until it ends. False when [id] is not the live amount. */
    fun dismiss(id: String): Boolean {
        val l = live?.takeIf { it.id == id } ?: return false
        live = l.copy(dismissed = true)
        return true
    }

    /**
     * Deliver: the live suggestion if [id] still names it and it is not dismissed, which ends its
     * run; null, and nothing changes, when a new reading changed or ended it.
     */
    fun take(id: String): Live? {
        val l = live?.takeIf { it.id == id && !it.dismissed } ?: return null
        live = null
        return l
    }

    companion object {
        /** The pump's smallest bolus step: a suggestion is 0.05 U or more. */
        const val MIN_HUNDREDTHS = 5
        /** The chart draws an hour of forecast: 12 five-minute steps after the reading. */
        private const val STEPS = 12

        /**
         * The forecast Heading to comes from, for its next hour: oref0's eventual BG is the end of
         * its carbs or unannounced-meal forecast when one is the larger; otherwise its meal, carbs
         * or insulin forecast, in that order.
         */
        fun forecast(answer: Oref0Suggestion, now: Instant): List<Pair<Long, Int>> {
            val p = answer.predictions
            val ending = answer.eventualBg?.roundToInt()
            val curve = listOfNotNull(p.cob, p.uam).firstOrNull { it.lastOrNull()?.roundToInt() == ending }
                ?: p.uam ?: p.cob ?: p.iob ?: return emptyList()
            return curve.take(STEPS + 1).mapIndexed { i, g -> now.toEpochMilli() + i * 5 * 60_000L to g.roundToInt() }
        }
    }
}
