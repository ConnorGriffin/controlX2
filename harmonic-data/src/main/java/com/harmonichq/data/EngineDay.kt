package com.harmonichq.data

import android.content.Context
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
 * Day from the engine on the phone. Each answer opens on what the last computation saved, then
 * is computed again in the background; every answer stays on screen until its new one lands.
 *
 * Each ask reads the saved answers it lacks at once, then computes in its turn ([Turns]). The
 * frame (the first and latest days, the prompts) is computed at each ask. A day or a month
 * of the date picker is computed when Day asks for it, and again after each write to the store
 * while Harmonic is on screen if it is the one Day last opened or the picker last showed; any
 * other is computed again when Day next asks for it. [updating] says while the frame, the open day
 * or the picker's month is older than the store. One per process ([of]).
 */
class EngineDay internal constructor(
    private val context: Context,
    private val today: () -> LocalDate = LocalDate::now,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : DayLink {
    private val engine = Engine(context)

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
        val day = opened?.takeIf { dayAt[it] != writes }
        val wanted = (months + listOfNotNull(month)).filter { monthAt[it] != writes }
        months.clear()
        // Saved answers first, at once; then each computation in its turn.
        if (!framed) {
            framed = true
            showFrame(engine.status(saved = true))
        }
        if (day != null && day !in state.days) showDay(day, engine.day(day.toString(), saved = true))
        wanted.filter { it !in state.navigator }.forEach { showMonth(it, engine.navigator(it.toString(), saved = true)) }
        showFrame(engine.status(saved = false))
        if (day != null) {
            showDay(day, engine.day(day.toString(), saved = false))
            dayAt[day] = writes
        }
        wanted.forEach {
            showMonth(it, engine.navigator(it.toString(), saved = false))
            monthAt[it] = writes
        }
    }

    override val updating: Boolean by derivedStateOf {
        !frameCurrent || opened?.let { dayCurrent[it] != true } == true || month?.let { monthCurrent[it] != true } == true
    }

    override fun open(date: LocalDate) {
        opened = date
        if (dayAt[date] != writes) asks.ask()
    }

    override fun month(month: YearMonth) {
        this.month = month
        if (monthAt[month] != writes) {
            months += month
            asks.ask()
        }
    }

    override fun answer(prompt: Prompt, answer: PromptAnswer) {
        scope.launch {
            try {
                HarmonicData.answerPrompt(context, prompt.detector, EngineJson.time(prompt.anchorT), answer.wire, (answer as? PromptAnswer.Carbs)?.grams)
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
            val zone = runCatching { ZoneId.of(HarmonicData.pumpZone()) }.getOrNull()
            val suggested = runCatching { SuggestionRecord.mark(served, SuggestionRecord.delivered(context), zone!!) }.getOrDefault(served)
            val it = runCatching { PreBolusRecord.mark(suggested, PreBolusRecord.read(context), zone!!) }.getOrDefault(suggested)
            state = state.copy(days = state.days + (date to it))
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
        fun of(context: Context): EngineDay = instance ?: EngineDay(context.applicationContext).also { instance = it }
    }
}
