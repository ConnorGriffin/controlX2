package com.harmonichq.oref

import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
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
    /** A bolus has been requested and is not delivered yet: being sent, running, or with no answer. */
    val bolusBusy: Boolean,
    /** The pump's own last bolus, asked at this reading, on the phone's clock. */
    val lastBolus: LastBolus,
    val inputs: Oref0Inputs?,
    /** A pre-bolus is pending: sent, and not yet finished, ended or lapsed (#54). */
    val preBolus: Boolean = false,
)

/** The pump's answer, at this reading, about its last bolus. */
sealed interface LastBolus {
    /** The pump did not answer: a bolus it just delivered may be missing, so nothing is suggested. */
    data object Unknown : LastBolus
    /** The pump answered, with no bolus that delivered insulin. */
    data object None : LastBolus
    data class Delivered(val bolus: Bolus) : LastBolus
}

/**
 * The live suggestion. [id] names this reading's amount, so Deliver sends only what is on screen;
 * [runId] names the run of back-to-back readings it belongs to. [answer] is oref0's whole answer,
 * kept with it.
 */
data class Live(
    val runId: String,
    val id: String,
    val hundredths: Int,
    val headingTo: Int?,
    val stillNeeded: Int?,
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
 * Control-IQ's Sleep, the pump not connected, a bolus requested and not yet delivered, a pre-bolus pending, no answer from
 * the pump about its last bolus, or nothing to work from. The pump's last bolus is always counted in
 * oref0's insulin on board, also before the store's history has it (issue #85). A bolus starting
 * ([bolusStarted]) withdraws the live suggestion at once. A suggestion starts when oref0 suggests 0.05 U or more; back-to-back readings with one are
 * one run whose amount updates in place; it ends when oref0 suggests nothing or returns an error.
 * Dismiss hides a run until it ends; Deliver takes it, which ends it.
 *
 * The caller asks one thing at a time, except [bolusStarted], which may come from another thread
 * while [at] waits on oref0.
 */
class Suggestions(
    private val ask: suspend (Oref0Inputs) -> Oref0Suggestion,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    @Volatile var live: Live? = null
        private set

    /** Counts boluses started, so an answer worked out while one started is thrown away. */
    private val bolusStarts = AtomicInteger()

    suspend fun at(moment: Moment): Change {
        val inputs = moment.inputs
        val clear = moment.on && !moment.sleep && moment.pumpConnected && !moment.bolusBusy && !moment.preBolus && moment.lastBolus != LastBolus.Unknown
        val started = bolusStarts.get()
        val answer = if (clear && inputs != null) ask(inputs.counting(moment.lastBolus)) else null
        return synchronized(this) { if (bolusStarts.get() != started) Change.Nothing else settle(answer) }
    }

    /**
     * A bolus started, from the phone, the watch or the pump: the live suggestion is withdrawn, and
     * an answer oref0 is working out now is thrown away.
     */
    fun bolusStarted(): Change = synchronized(this) {
        bolusStarts.incrementAndGet()
        val was = live ?: return Change.Nothing
        live = null
        Change.Ended(was)
    }

    private fun settle(answer: Oref0Suggestion?): Change {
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
            dismissed = was?.dismissed ?: false,
            answer = answer,
        )
        live = next
        return if (was == null) Change.Started(next) else Change.Updated(next)
    }

    /** Dismiss: hides the run [id] belongs to until it ends. False when [id] is not the live amount. */
    fun dismiss(id: String): Boolean = synchronized(this) {
        val l = live?.takeIf { it.id == id } ?: return false
        live = l.copy(dismissed = true)
        true
    }

    /**
     * Deliver: the live suggestion if [id] still names it and it is not dismissed, which ends its
     * run; null, and nothing changes, when a new reading changed or ended it.
     */
    fun take(id: String): Live? = synchronized(this) {
        val l = live?.takeIf { it.id == id && !it.dismissed } ?: return null
        live = null
        l
    }

    /** These inputs with the pump's last bolus, unless the store's history already has it. */
    private fun Oref0Inputs.counting(last: LastBolus): Oref0Inputs {
        val b = (last as? LastBolus.Delivered)?.bolus?.takeIf { it.time <= now } ?: return this
        if (boluses.any { Duration.between(it.time, b.time).abs() <= SAME_BOLUS }) return this
        return copy(boluses = (boluses + b).sortedBy { it.time })
    }

    companion object {
        /** The pump's smallest bolus step: a suggestion is 0.05 U or more. */
        const val MIN_HUNDREDTHS = 5

        /** The pump's last bolus and a history row this close together are the same bolus. */
        private val SAME_BOLUS: Duration = Duration.ofSeconds(120)
    }
}
