package com.harmonichq.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LiveData
import com.harmonichq.bolus.Answer
import com.harmonichq.bolus.BolusQuotes
import com.harmonichq.bolus.BolusRequests
import com.harmonichq.bolus.ControlX2Quotes
import com.harmonichq.bolus.HarmonicBolus
import com.harmonichq.bolus.Outcome
import com.harmonichq.data.HarmonicData
import com.harmonichq.data.PreBolusRecord
import com.harmonichq.glucose.Glucose
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.ui.now.NowLink
import com.harmonichq.ui.now.NowState
import com.harmonichq.ui.now.PreBolus
import com.harmonichq.ui.now.CarbsNeeded
import com.harmonichq.ui.now.Suggestion
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.DataStore
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.UUID

/**
 * Now, from Dexcom Share and Harmonic's bolus layer. One per process ([of]): rotation and a
 * recreated activity keep the readings and the requests under way.
 *
 * What the pump reports, and its connection, are the Pump tab's link's
 * ([ControlX2PumpLink]); Now reads them there. The chart's bolus dots are the pump's bolus
 * history ([boluses]), automatic ones included. Glucose is Dexcom Share's ([feed]); every
 * bolus, check and cancel goes through [BolusRequests]; carbs logged without a bolus go in
 * Harmonic's carb log ([carbLog], the engine's store on the phone); and quotes are
 * ControlX2's calculator's ([ControlX2Quotes]). A pre-bolus and its Finish are kept in
 * [PreBolusRecord] once the pump takes them; its target is [PreBolusTarget]'s.
 *
 * Build it on the main thread.
 */
class ControlX2Now(
    private val context: Context,
    boluses: LiveData<List<HistoryLogItem>>,
    quotes: BolusQuotes,
    private val feed: GlucoseFeed = Glucose.feed(context),
    private val requests: () -> BolusRequests? = { HarmonicBolus.requests(context) },
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val carbLog: suspend (timeMs: Long, grams: Int) -> Unit = { timeMs, grams -> HarmonicData.logCarbs(context, timeMs, grams.toDouble()) },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : NowLink, BolusQuotes by quotes {
    override var state by mutableStateOf(NowState(nowMs = clockMs()))
        private set

    init {
        boluses.observeForever { items -> state = state.copy(bolusTimesMs = items.orEmpty().mapNotNull(::bolusTimeMs)) }
        scope.launch {
            feed.changes.collect {
                val readings = withContext(Dispatchers.IO) { feed.since(clockMs() - DAY_MS) }
                state = state.copy(readings = readings)
            }
        }
    }

    override fun refresh() {
        val requests = requests()
        state = state.copy(
            nowMs = clockMs(),
            bolusAllowed = requests != null && Prefs(context).insulinDeliveryActions(),
            bolus = requests?.current(),
            suggestion = HarmonicSuggestions.shown,
            carbsNeeded = HarmonicSuggestions.shownCarbs,
            preBolus = runCatching { PreBolusRecord.pending(context, clockMs()) }.getOrNull(),
            preBolusTarget = PreBolusTarget.of(context).target,
        )
    }

    override suspend fun bolus(hundredths: Int, carbs: Int) = send(Outcome.NOT_SENT) { r, id, at -> r.bolus(id, at, hundredths, carbs) }
    override suspend fun check(bolusId: String) = send(Outcome.NO_ANSWER) { r, id, at -> r.check(id, at, bolusId) }.also { taken(bolusId, it) }

    override suspend fun preBolus(hundredths: Int, target: Int, belowTarget: Int): Answer =
        sendKept(hundredths, 0) { id, t -> PreBolusRecord.start(context, id, t, hundredths, target, belowTarget); HarmonicSuggestions.preBolusSent(context) }

    override suspend fun finish(preBolus: PreBolus, hundredths: Int, carbs: Int, preBolusLine: Int): Answer =
        sendKept(hundredths, carbs) { _, t -> PreBolusRecord.finish(context, preBolus, t, hundredths, carbs, preBolusLine) }

    override fun endPreBolus(preBolus: PreBolus) = keep { PreBolusRecord.end(context, preBolus, clockMs()) }
    override fun undoEndPreBolus(preBolus: PreBolus) = keep { PreBolusRecord.undo(context, preBolus, clockMs()) }
    override suspend fun cancel(bolusId: String) = send(Outcome.CANCEL_NO_ANSWER) { r, id, at -> r.cancel(id, at, bolusId) }
    /** Logs [grams] eaten now in Harmonic's carb log; nothing is logged for none. */
    override suspend fun logCarbs(grams: Int): Answer {
        val id = UUID.randomUUID().toString()
        if (grams <= 0) return Answer(id, Outcome.NOT_LOGGED)
        return try {
            carbLog(clockMs(), grams)
            Answer(id, Outcome.LOGGED)
        } catch (e: Exception) {
            Timber.e(e, "Harmonic: the carbs were not logged")
            Answer(id, Outcome.NOT_LOGGED)
        }
    }

    /** Deliver on Now's card: [HarmonicSuggestions] sends it only while it is still the live amount. */
    override suspend fun deliver(suggestion: Suggestion): Answer? =
        HarmonicSuggestions.deliver(context, suggestion, from = "phone").also { refresh() }

    override fun dismiss(suggestion: Suggestion) {
        scope.launch { HarmonicSuggestions.dismiss(context, suggestion.id); refresh() }
    }

    override fun dismiss(carbs: CarbsNeeded) {
        scope.launch { HarmonicSuggestions.dismissCarbs(context, carbs.id); refresh() }
    }

    /**
     * Sends one new request, [cannot] when the bolus layer's log cannot be read, then reads the
     * bolus in progress again so Now shows what it became.
     */
    private suspend fun send(cannot: Outcome, request: suspend (BolusRequests, String, Long) -> Answer): Answer {
        val id = UUID.randomUUID().toString()
        val requests = requests() ?: return Answer(id, cannot)
        return withContext(Dispatchers.IO) { request(requests, id, clockMs() / 1000) }.also { refresh() }
    }

    /** A bolus whose start or Finish is written down once the pump takes it: now, or at a later check. */
    private var awaiting: Pair<String, (String, Long) -> Unit>? = null

    private suspend fun sendKept(hundredths: Int, carbs: Int, kept: (String, Long) -> Unit): Answer {
        val answer = bolus(hundredths, carbs)
        awaiting = answer.id to kept
        taken(answer.id, answer)
        return answer
    }

    /** Writes down what waited on [bolusId] when [answer] says the pump took it. */
    private fun taken(bolusId: String, answer: Answer) {
        val (id, kept) = awaiting?.takeIf { it.first == bolusId } ?: return
        if (answer.outcome == Outcome.NOT_SENT) awaiting = null
        if (answer.outcome != Outcome.SENT) return
        awaiting = null
        keep { kept(id, clockMs()) }
    }

    private fun keep(write: () -> Unit) {
        runCatching(write).onFailure { Timber.e(it, "Harmonic: the pre-bolus was not recorded") }
        refresh()
    }

    private fun bolusTimeMs(item: HistoryLogItem): Long? {
        val log = runCatching { item.parse() }.getOrNull() as? BolusDeliveryHistoryLog ?: return null
        if (log.deliveredTotal <= 0) return null
        return HarmonicData.pumpClock(context).instant(log.pumpTimeSec).toEpochMilli()
    }

    companion object {
        private var instance: ControlX2Now? = null

        /** The process's one Now: an activity created again, on rotation, gets the same one. */
        fun of(make: () -> ControlX2Now): ControlX2Now = instance ?: make().also { instance = it }

        /** The process's one Now, with quotes from ControlX2's calculator over [ds] and ControlX2's message bus. */
        fun of(context: Context, ds: DataStore, boluses: LiveData<List<HistoryLogItem>>) = of {
            val app = context.applicationContext
            ControlX2Now(app, boluses, ControlX2Quotes(ds, pumpCommands(app)))
        }

        const val DAY_MS = 24 * 60 * 60_000L
        /** Enough of the pump's bolus history for a day's chart, automatic boluses included. */
        const val BOLUSES = 80
    }
}
