package com.harmonichq.data

import android.content.Context
import androidx.compose.runtime.getValue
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
import java.time.YearMonth

/**
 * Day from the engine on the phone. Each answer opens on what the last computation saved, then
 * is computed again in the background; every answer stays on screen until its new one lands.
 *
 * The frame (the first and latest days, the prompts) is computed at each ask. A day or a month
 * of the date picker is computed when Day asks for it, and again after each write to the store
 * while Harmonic is on screen if it is the one Day last opened or the picker last showed; any
 * other is computed again when Day next asks for it. One per process ([of]).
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
    private var opened: LocalDate? = null
    private var month: YearMonth? = null
    /** Months the picker reached that are not answered for the latest write. */
    private val months = linkedSetOf<YearMonth>()

    private val asks = Asks(scope) {
        writes = HarmonicData.writes.value
        frame()
        opened?.let { answerDay(it) }
        val wanted = months + listOfNotNull(month)
        months.clear()
        wanted.forEach { answerMonth(it) }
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

    private suspend fun frame() {
        if (!framed) {
            framed = true
            show(EngineJson.frame(engine.status(saved = true)))
        }
        show(EngineJson.frame(engine.status(saved = false)))
    }

    private fun show(frame: EngineJson.Frame) {
        state = state.copy(
            today = today(), first = frame.first, latest = frame.latest, targetRange = frame.targetRange,
            prompts = frame.prompts ?: state.prompts,
        )
    }

    private suspend fun answerDay(date: LocalDate) {
        if (dayAt[date] == writes) return
        val iso = date.toString()
        if (date !in state.days) EngineJson.day(date, engine.day(iso, saved = true))?.let { state = state.copy(days = state.days + (date to it)) }
        EngineJson.day(date, engine.day(iso, saved = false))?.let { state = state.copy(days = state.days + (date to it)) }
        dayAt[date] = writes
    }

    private suspend fun answerMonth(month: YearMonth) {
        if (monthAt[month] == writes) return
        val key = month.toString()
        if (month !in state.navigator) EngineJson.navigator(engine.navigator(key, saved = true))?.let { state = state.copy(navigator = state.navigator + (month to it)) }
        EngineJson.navigator(engine.navigator(key, saved = false))?.let { state = state.copy(navigator = state.navigator + (month to it)) }
        monthAt[month] = writes
    }

    companion object {
        private var instance: EngineDay? = null

        /** The process's one Day: an activity created again gets the same answers. Call on the main thread. */
        fun of(context: Context): EngineDay = instance ?: EngineDay(context.applicationContext).also { instance = it }
    }
}
