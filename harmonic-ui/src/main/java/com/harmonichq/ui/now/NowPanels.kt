package com.harmonichq.ui.now

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.harmonichq.bolus.Answer
import com.harmonichq.bolus.CurrentBolus
import com.harmonichq.bolus.Outcome
import com.harmonichq.bolus.Quote
import com.harmonichq.ui.pump.PumpLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    /** A request is with the pump. [amount] is "6.7 U" or "20 g". */
    data class Working(val wait: Wait, val amount: String) : Step
    /** What came of it. [tenths] and [carbs] are the bolus asked for, [amount] as in [Working]. */
    data class Answered(val answer: Answer, val amount: String, val tenths: Int, val carbs: Int) : Step
}

/**
 * Bolus and Log carbs: which panel is up, what is typed in it, and the requests it sends.
 *
 * Every request runs to its end even if the screen goes away, so a bolus is never cut off
 * half sent; Now then shows it as the bolus in progress. A result that closes by itself (Sent
 * to pump, Bolus canceled, Logged) stays for [closeAfterMs]; one with a button stays until he
 * acts or closes it. Deliver and Try again send only while Bolus is still offered, read
 * from [link] just before; otherwise the panel closes to Now.
 */
@Stable
internal class NowPanels(
    private val link: NowLink,
    private val pump: PumpLink,
    private val scope: CoroutineScope,
    private val closeAfterMs: Long = 2_500,
) {
    var step by mutableStateOf<Step?>(null)
        private set

    var carbs by mutableStateOf("")
    var bloodSugar by mutableStateOf("")
    /** Blood sugar he typed, rather than the reading filled in. */
    var bloodSugarTyped by mutableStateOf(false)
        private set
    /** The reading filled in, as of when the panel opened. */
    var reading by mutableStateOf<NowModel?>(null)
        private set
    var quote by mutableStateOf<Quote?>(null)
    /** The dose on the recap, in tenths: the quote's, stepped by − and +. */
    var dose by mutableIntStateOf(0)
        private set
    var grams by mutableStateOf("")

    /** The bolus this panel sent or names: what Check again and Cancel bolus ask about. */
    private var bolusId: String? = null
    private var closing: Job? = null

    fun openBolus(model: NowModel) {
        carbs = ""
        bloodSugar = model.bloodSugar?.toString().orEmpty()
        bloodSugarTyped = false
        reading = model
        quote = null
        show(Step.Enter)
    }

    fun openLog() {
        grams = ""
        show(Step.Log)
    }

    fun typeBloodSugar(text: String) {
        bloodSugar = text
        bloodSugarTyped = true
    }

    /** The carbs and blood sugar the quote is asked for. */
    val asked get() = (carbs.toIntOrNull() ?: 0) to bloodSugar.toIntOrNull()

    /** The quote, when it is for what is typed now. */
    val currentQuote get() = quote?.takeIf { (it.carbs to it.bloodSugar) == asked }

    fun next() {
        val q = currentQuote ?: return
        if (q.tenths <= 0) return
        dose = q.tenths
        show(Step.Recap)
    }

    fun back() = show(Step.Enter)

    fun less() {
        if (dose > 1) dose--
    }

    fun more() {
        dose++
    }

    fun deliver() {
        val q = currentQuote ?: return
        send(dose, q.carbs)
    }

    fun log() {
        val g = grams.toIntOrNull() ?: return
        if (g <= 0) return
        run(Wait.Logging, "$g g", 0, g) { link.logCarbs(g) }
    }

    /** Check again, from Now or a result: asks the pump about [bolus]; it never sends one. */
    fun check(bolus: CurrentBolus) {
        bolusId = bolus.id
        run(Wait.Checking, units(bolus.tenths), bolus.tenths, bolus.carbs) { link.check(bolus.id) }
    }

    /** Cancel bolus, from Now. */
    fun cancel(bolus: CurrentBolus) {
        bolusId = bolus.id
        run(Wait.Canceling, units(bolus.tenths), bolus.tenths, bolus.carbs) { link.cancel(bolus.id) }
    }

    /** The result's own button: Try again or Check again. */
    fun again() {
        val done = step as? Step.Answered ?: return
        val id = bolusId
        when (done.answer.outcome) {
            Outcome.NOT_SENT -> send(done.tenths, done.carbs)
            Outcome.NOT_LOGGED -> log()
            Outcome.CANCEL_NO_ANSWER, Outcome.CANCELING ->
                if (id != null) run(Wait.Canceling, done.amount, done.tenths, done.carbs) { link.cancel(id) }
            else -> if (id != null) run(Wait.Checking, done.amount, done.tenths, done.carbs) { link.check(id) }
        }
    }

    fun close() = show(null)

    private fun send(tenths: Int, carbs: Int) {
        val model = NowModel(link.state, pump.status)
        if (model.offer != Offer.Bolus || !pump.status.connected || !link.state.bolusAllowed) return close()
        run(Wait.Sending, units(tenths), tenths, carbs) { link.bolus(tenths, carbs).also { bolusId = it.id } }
    }

    private fun run(wait: Wait, amount: String, tenths: Int, carbs: Int, request: suspend () -> Answer) {
        val working = Step.Working(wait, amount)
        show(working)
        scope.launch {
            val answer = withContext(NonCancellable) { request() }
            if (step !== working) return@launch
            val done = Step.Answered(answer, amount, tenths, carbs)
            show(done)
            if (answer.outcome in CLOSES) {
                closing = scope.launch {
                    delay(closeAfterMs)
                    if (step === done) show(null)
                }
            }
        }
    }

    private fun show(next: Step?) {
        closing?.cancel()
        step = next
    }

    private fun units(tenths: Int) = "${NowModel.tenths(tenths)} U"

    companion object {
        private val CLOSES = setOf(Outcome.SENT, Outcome.CANCELED, Outcome.LOGGED)
    }
}
