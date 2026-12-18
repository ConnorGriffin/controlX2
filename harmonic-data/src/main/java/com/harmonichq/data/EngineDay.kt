package com.harmonichq.data

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.harmonichq.ui.day.DayAnswer
import com.harmonichq.ui.day.DayLink
import com.harmonichq.ui.day.DayState
import com.harmonichq.ui.day.Prompt
import com.harmonichq.ui.day.PromptAnswer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.LocalDate
import java.time.ZoneId
import java.time.YearMonth

/**
 * What Day reads from the engine and writes to the store ([engine] on the phone; a fake in tests).
 * [status], [day] and [navigator] answer as [Engine]'s do: `saved` reads what is kept at once,
 * otherwise the engine computes in its turn.
 */
internal interface DayEngine {
    suspend fun status(saved: Boolean): Engine.Answer
    suspend fun day(iso: String, saved: Boolean): Engine.Answer
    suspend fun navigator(month: String, saved: Boolean): Engine.Answer
    /** [day] with the phone's own marks: which boluses were suggestions and pre-boluses. */
    fun mark(day: DayAnswer): DayAnswer
    suspend fun answer(prompt: Prompt, answer: PromptAnswer)
}

/** The phone's [DayEngine]: [Engine] over the store, and the phone's own records. */
private class PhoneDayEngine(private val context: Context) : DayEngine {
    private val engine = Engine(context)
    override suspend fun status(saved: Boolean) = engine.status(saved)
    override suspend fun day(iso: String, saved: Boolean) = engine.day(iso, saved)
    override suspend fun navigator(month: String, saved: Boolean) = engine.navigator(month, saved)

    override fun mark(day: DayAnswer): DayAnswer {
        val zone = runCatching { ZoneId.of(HarmonicData.pumpZone()) }.getOrNull()
        val suggested = runCatching { SuggestionRecord.mark(day, SuggestionRecord.delivered(context), zone!!) }.getOrDefault(day)
        return runCatching { PreBolusRecord.mark(suggested, PreBolusRecord.read(context), zone!!) }.getOrDefault(suggested)
    }

    override suspend fun answer(prompt: Prompt, answer: PromptAnswer) {
        HarmonicData.answerPrompt(context, prompt.detector, EngineJson.time(prompt.anchorT), answer.wire, (answer as? PromptAnswer.Carbs)?.grams)
    }
}

/**
 * Day from the engine on the phone. A day or month Day asks for shows what is kept for it at
 * once, whatever the engine is computing, and is computed in its turn ([Turns]) only when what
 * is kept is not for the store as it is now: the engine keeps a day and a month by the rows they
 * read, so a new reading leaves older days and months current. Every answer stays on screen until
 * its new one lands.
 *
 * The frame (the first and latest days, the prompts) is computed at each ask. The day Day last
 * opened, or before it opens any the latest day, and the picker's month, or the latest day's, are
 * computed when asked and again after each write to the store while Harmonic is on screen; any
 * other is computed again when Day next asks for it. [updating] says while the frame, the open
 * day or the picker's month is older than the store. One per process ([of]).
 */
class EngineDay internal constructor(
    private val engine: DayEngine,
    private val today: () -> LocalDate = LocalDate::now,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : DayLink {
    override var state by mutableStateOf(DayState(today = today()))
        private set

    /** The store write each held answer was computed after; a later write makes it out of date. */
    private var writes = -1L
    private val dayAt = mutableMapOf<LocalDate, Long>()
    private val monthAt = mutableMapOf<YearMonth, Long>()
    private var framed = false
    private var opened by mutableStateOf<LocalDate?>(null)
    private var month by mutableStateOf<YearMonth?>(null)
    /** Months the picker reached that are not answered for the latest write. */
    private val months = linkedSetOf<YearMonth>()

    /** Whether each held answer is for the store as it is now. */
    private var frameCurrent by mutableStateOf(false)
    private val dayCurrent = mutableStateMapOf<LocalDate, Boolean>()
    private val monthCurrent = mutableStateMapOf<YearMonth, Boolean>()

    private val asks = Asks(scope) {
        if (HarmonicData.writes.value != writes) {
            writes = HarmonicData.writes.value
            frameCurrent = false
            dayCurrent.clear()
            monthCurrent.clear()
        }
        val at = writes
        if (!framed) {
            framed = true
            showFrame(engine.status(saved = true))
        }
        // Before Day opens a day, the latest day and its month are worked out ahead of it.
        val day = (opened ?: state.latest)?.takeIf { dayAt[it] != at }
        val wanted = (months + listOfNotNull(month ?: state.latest?.let(YearMonth::from))).filter { monthAt[it] != at }
        months.clear()
        // What is kept first, at once; what is kept for the store as it is now is not computed again.
        if (day != null && dayCurrent[day] != true) showDay(day, engine.day(day.toString(), saved = true))
        wanted.filter { monthCurrent[it] != true }.forEach { showMonth(it, engine.navigator(it.toString(), saved = true)) }
        if (day != null) {
            if (dayCurrent[day] != true) showDay(day, engine.day(day.toString(), saved = false))
            dayAt[day] = at
        }
        showFrame(engine.status(saved = false))
        wanted.forEach {
            if (monthCurrent[it] != true) showMonth(it, engine.navigator(it.toString(), saved = false))
            monthAt[it] = at
        }
    }

    override val updating: Boolean by derivedStateOf {
        !frameCurrent || opened?.let { dayCurrent[it] != true } == true || month?.let { monthCurrent[it] != true } == true
    }

    override fun open(date: LocalDate) {
        opened = date
        if (date !in state.days) scope.launch { kept(date) }
        if (dayAt[date] != writes) asks.ask()
    }

    /** Shows what is kept for [date] at once, unless an answer lands first. */
    private suspend fun kept(date: LocalDate) {
        val answer = runCatching { engine.day(date.toString(), saved = true) }.getOrNull() ?: return
        if (date !in state.days) showDay(date, answer)
    }

    override fun month(month: YearMonth) {
        this.month = month
        if (month !in state.navigator) scope.launch {
            val answer = runCatching { engine.navigator(month.toString(), saved = true) }.getOrNull() ?: return@launch
            if (month !in state.navigator) showMonth(month, answer)
        }
        if (monthAt[month] != writes) {
            months += month
            asks.ask()
        }
    }

    override fun answer(prompt: Prompt, answer: PromptAnswer) {
        scope.launch {
            try {
                engine.answer(prompt, answer)
            } catch (e: Exception) {
                Timber.e(e, "Harmonic engine: the prompt's answer was not recorded")
            }
            asks.ask()
        }
    }

    private fun showFrame(answer: Engine.Answer) {
        val frame = EngineJson.frame(answer.json)
        state = state.copy(
            today = today(), first = frame.first, latest = frame.latest, targetRange = frame.targetRange,
            prompts = frame.prompts ?: state.prompts,
        )
        if (frame.prompts != null) frameCurrent = answer.current
    }

    private fun showDay(date: LocalDate, answer: Engine.Answer) {
        EngineJson.day(date, answer.json)?.let { served ->
            state = state.copy(days = state.days + (date to engine.mark(served)))
            dayCurrent[date] = answer.current
        }
    }

    private fun showMonth(month: YearMonth, answer: Engine.Answer) {
        EngineJson.navigator(answer.json)?.let {
            state = state.copy(navigator = state.navigator + (month to it))
            monthCurrent[month] = answer.current
        }
    }

    companion object {
        private var instance: EngineDay? = null

        /** The process's one Day: an activity created again gets the same answers. Call on the main thread. */
        fun of(context: Context): EngineDay = instance ?: EngineDay(PhoneDayEngine(context.applicationContext)).also { instance = it }
    }
}
