package com.harmonichq.ui.now

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.harmonichq.bolus.Answer
import com.harmonichq.bolus.BolusRequests
import com.harmonichq.bolus.CurrentBolus
import com.harmonichq.bolus.Outcome
import com.harmonichq.bolus.Quote
import com.harmonichq.ui.pump.PumpLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** What a waiting panel says while the pump is asked. */
internal enum class Wait(val word: String) {
    Sending("Sending"),
    Checking("Checking"),
    Canceling("Canceling"),
    Logging("Logging"),
}

/** The panel up over Now, if any. */
internal sealed interface Step {
    /** Bolus, first step: carbs and blood sugar, and the dose they give. */
    data object Enter : Step
    /** Bolus, second step: the recap, the dose with − and +, and Deliver. */
    data object Recap : Step
    data object Log : Step
    /** A request is with the pump. [amount] is "6.70 U" or "20 g". */
    data class Working(val wait: Wait, val amount: String) : Step
    /** What came of it. [hundredths] and [carbs] are the bolus asked for, [amount] as in [Working]. */
    data class Answered(val answer: Answer, val amount: String, val hundredths: Int, val carbs: Int) : Step
}

/**
 * Bolus and Log carbs: which panel is up, what is typed in it, and the requests it sends.
 *
 * One per process for a link and pump ([of]), so turning the phone, or any activity made
 * again, finds the panel as it was, a request under way included. Every request runs to its end
 * on the process's main thread, never cut off with the screen; Now then shows it as the bolus in
 * progress. Deliver sends only from the recap, once; Deliver and Try again send only while Bolus
 * is still offered, read just before; otherwise the panel closes to Now.
 *
 * The blood sugar follows the reading while the panel is open, until he types one.
 */
@Stable
internal class NowPanels(
    private val link: NowLink,
    private val pump: PumpLink,
    private val scope: CoroutineScope,
) {
    var step by mutableStateOf<Step?>(null)
        private set

    var carbs by mutableStateOf("")
    /** Blood sugar he typed; null while the reading fills it in. */
    private var typed by mutableStateOf<String?>(null)
    /** The last quote worked out; while the next is worked out, it stays on show. */
    var quote by mutableStateOf<Quote?>(null)
        private set
    /** The quote the recap shows, as it stood at Next, and its blood sugar as the box showed it. */
    var recap by mutableStateOf<Quote?>(null)
        private set
    var recapBloodSugar by mutableStateOf<String?>(null)
        private set
    /** The dose on the recap, in hundredths: the quote's, stepped by − and +, never under the pump's smallest. */
    var dose by mutableIntStateOf(0)
        private set
    var grams by mutableStateOf("")

    /** Next was tapped before the quote for what is typed came: it goes on when that quote does. */
    private var nextWaits = false

    /** The bolus this panel sent or names: what Check again and Cancel bolus ask about. */
    private var bolusId: String? = null

    /** The suggestion the last Deliver was for: Try again delivers it again, still only while current. */
    private var suggested: Suggestion? = null

    /** Now as it stands. */
    val model get() = NowModel(link.state, pump.status)

    val bloodSugarTyped get() = typed != null

    /** The blood sugar in its box: what he typed, or the reading's, "<40" and ">400" included. */
    val bloodSugar get() = typed ?: model.bloodSugarText.orEmpty()

    fun openBolus() {
        carbs = ""
        typed = null
        quote = null
        show(Step.Enter)
    }

    fun openLog() {
        grams = ""
        show(Step.Log)
    }

    fun typeBloodSugar(text: String) {
        typed = text
    }

    /** The carbs and blood sugar the quote is asked for: the reading's, at 40 or 400 for Dexcom's bounds, until he types one. */
    val asked get() = (carbs.toIntOrNull() ?: 0) to (typed?.toIntOrNull() ?: model.bloodSugar.takeIf { typed == null })

    /** The quote, when it is for what is asked now. */
    val currentQuote get() = quote?.takeIf { (it.carbs to it.bloodSugar) == asked }

    /**
     * Whether Next can be tapped: as the last quote has it, so a digit typed does not darken
     * Next for the moment its quote takes. A dose under the pump's smallest has no Next.
     */
    val offersNext get() = (quote?.hundredths ?: 0) >= BolusRequests.MIN_HUNDREDTHS

    /** A quote worked out for what was asked; a Next that waited for it goes on. */
    fun quoted(q: Quote?) {
        quote = q
        if (nextWaits) next()
    }

    fun next() {
        val q = currentQuote
        nextWaits = q == null && offersNext
        if (q == null) return
        if (q.hundredths < BolusRequests.MIN_HUNDREDTHS) return
        recap = q
        recapBloodSugar = bloodSugar.takeIf { q.bloodSugar != null }
        dose = q.hundredths
        show(Step.Recap)
    }

    fun back() = show(Step.Enter)

    /** Whether − can take a hundredth off. */
    val offersLess get() = dose > BolusRequests.MIN_HUNDREDTHS

    fun less() {
        if (offersLess) dose--
    }

    fun more() {
        dose++
    }

    fun deliver() {
        if (step !== Step.Recap) return
        val q = recap ?: return
        send(dose, q.carbs)
    }

    /**
     * Deliver on a suggestion, sent only while Bolus is offered. When a new reading changed or
     * ended the suggestion, nothing is sent and the panel closes to Now, which shows the new one.
     */
    fun deliver(suggestion: Suggestion) {
        if (!model.deliverable) return close()
        suggested = suggestion
        val amount = units(suggestion.hundredths)
        val working = Step.Working(Wait.Sending, amount)
        show(working)
        scope.launch {
            val answer = link.deliver(suggestion)
            if (step !== working) return@launch
            if (answer == null) show(null) else {
                bolusId = answer.id
                show(Step.Answered(answer, amount, suggestion.hundredths, 0))
            }
        }
    }

    fun log() {
        val g = grams.toIntOrNull() ?: return
        if (g <= 0) return
        run(Wait.Logging, "$g g", 0, g) { link.logCarbs(g) }
    }

    /** Check again, from Now or a result: asks the pump about [bolus]; it never sends one. */
    fun check(bolus: CurrentBolus) {
        bolusId = bolus.id
        run(Wait.Checking, units(bolus.hundredths), bolus.hundredths, bolus.carbs) { link.check(bolus.id) }
    }

    /** Cancel bolus, from Now. */
    fun cancel(bolus: CurrentBolus) {
        bolusId = bolus.id
        run(Wait.Canceling, units(bolus.hundredths), bolus.hundredths, bolus.carbs) { link.cancel(bolus.id) }
    }

    /** The result's own button: Try again or Check again. */
    fun again() {
        val done = step as? Step.Answered ?: return
        val id = bolusId
        when (done.answer.outcome) {
            Outcome.NOT_SENT -> suggested?.let(::deliver) ?: send(done.hundredths, done.carbs)
            Outcome.NOT_LOGGED -> log()
            Outcome.CANCEL_NO_ANSWER, Outcome.CANCELING ->
                if (id != null) run(Wait.Canceling, done.amount, done.hundredths, done.carbs) { link.cancel(id) }
            else -> if (id != null) run(Wait.Checking, done.amount, done.hundredths, done.carbs) { link.check(id) }
        }
    }

    fun close() = show(null)

    /** A result that closes by itself (Sent to pump, Bolus canceled, Logged), once it has been seen. */
    fun closeAnswered(done: Step.Answered) {
        if (step === done) show(null)
    }

    private fun send(hundredths: Int, carbs: Int) {
        suggested = null
        val now = model
        if (now.offer != Offer.Bolus || !now.pump.connected || !now.state.bolusAllowed) return close()
        run(Wait.Sending, units(hundredths), hundredths, carbs) { link.bolus(hundredths, carbs).also { bolusId = it.id } }
    }

    private fun run(wait: Wait, amount: String, hundredths: Int, carbs: Int, request: suspend () -> Answer) {
        val working = Step.Working(wait, amount)
        show(working)
        scope.launch {
            val answer = request()
            if (step === working) show(Step.Answered(answer, amount, hundredths, carbs))
        }
    }

    private fun show(next: Step?) {
        nextWaits = false
        step = next
    }

    private fun units(hundredths: Int) = "${NowModel.hundredths(hundredths)} U"

    companion object {
        /** Results that close by themselves, after [CLOSE_AFTER_MS]; the others wait for him. */
        val CLOSES = setOf(Outcome.SENT, Outcome.CANCELED, Outcome.LOGGED)
        const val CLOSE_AFTER_MS = 2_500L

        private var instance: NowPanels? = null

        /** The process's panels for [link] and [pump]: an activity made again gets the same ones. Main thread only. */
        fun of(link: NowLink, pump: PumpLink): NowPanels =
            instance?.takeIf { it.link === link && it.pump === pump }
                ?: NowPanels(link, pump, CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)).also { instance = it }
    }
}
