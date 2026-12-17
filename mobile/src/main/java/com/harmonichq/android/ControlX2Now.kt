package com.harmonichq.android

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.lifecycleScope
import com.harmonichq.bolus.Answer
import com.harmonichq.bolus.BolusQuotes
import com.harmonichq.bolus.BolusRequests
import com.harmonichq.bolus.ControlX2Quotes
import com.harmonichq.bolus.HarmonicBolus
import com.harmonichq.bolus.Outcome
import com.harmonichq.glucose.Glucose
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.ui.now.LastBolus
import com.harmonichq.ui.now.NowLink
import com.harmonichq.ui.now.NowState
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Now, from ControlX2 and Harmonic's own layers, for as long as [owner] lives.
 *
 * The pump's values are read the way ControlX2's Pump tab reads them: from the [DataStore]
 * that MainActivity fills from the pump's answers, asked for with the Pump tab's own
 * `dashboardCommands`, at most once a minute while Now is open and the pump is connected.
 * The chart's bolus dots are the pump's bolus history ([boluses]), automatic ones included.
 * Glucose is Dexcom Share's ([feed]); every bolus, check, cancel and carbs entry goes through
 * [BolusRequests]; and quotes are ControlX2's calculator's ([ControlX2Quotes]).
 *
 * Build it on the main thread.
 */
class ControlX2Now(
    private val context: Context,
    owner: LifecycleOwner,
    private val ds: DataStore,
    private val sendPumpCommands: (SendType, List<Message>) -> Unit,
    boluses: LiveData<List<HistoryLogItem>>,
    private val feed: GlucoseFeed = Glucose.feed(context),
    private val requests: () -> BolusRequests? = { HarmonicBolus.requests(context) },
    quotes: BolusQuotes = ControlX2Quotes(owner, ds, sendPumpCommands),
    private val clockMs: () -> Long = System::currentTimeMillis,
) : NowLink, BolusQuotes by quotes {
    override var state by mutableStateOf(NowState(nowMs = clockMs()))
        private set

    /** When the pump was last asked for its values, on [clockMs]. */
    private var askedMs: Long? = null

    init {
        ds.pumpConnected.observe(owner) { connected -> state = state.copy(pumpConnected = connected == true) }
        ds.iobUnits.observe(owner) { units -> state = state.copy(onBoard = units) }
        ds.lastBolusStatusResponse.observe(owner) { r ->
            state = state.copy(lastBolus = r?.takeIf { it.timestamp > 0 }?.let { LastBolus(it.deliveredVolume, pumpTimeToLocalTz(it.timestampInstant).toEpochMilli()) })
        }
        // ControlX2 keeps the basal rate only as it shows it, "0.85u".
        ds.basalRate.observe(owner) { rate -> state = state.copy(basal = rate?.removeSuffix("u")?.replace(',', '.')?.toDoubleOrNull()) }
        boluses.observe(owner) { items -> state = state.copy(bolusTimesMs = items.orEmpty().mapNotNull(::bolusTimeMs)) }
        owner.lifecycleScope.launch {
            feed.changes.collect {
                val readings = withContext(Dispatchers.IO) { feed.since(clockMs() - DAY_MS) }
                state = state.copy(readings = readings)
            }
        }
    }

    override fun refresh() {
        val now = clockMs()
        val requests = requests()
        state = state.copy(
            nowMs = now,
            bolusAllowed = requests != null && Prefs(context).insulinDeliveryActions(),
            bolus = requests?.current(),
        )
        if (state.pumpConnected && askedMs.let { it == null || now - it >= ASK_EVERY_MS }) {
            askedMs = now
            sendPumpCommands(SendType.STANDARD, dashboardCommands)
        }
    }

    override suspend fun bolus(tenths: Int, carbs: Int) = send(Outcome.NOT_SENT) { r, id, at -> r.bolus(id, at, tenths, carbs) }
    override suspend fun check(bolusId: String) = send(Outcome.NO_ANSWER) { r, id, at -> r.check(id, at, bolusId) }
    override suspend fun cancel(bolusId: String) = send(Outcome.CANCEL_NO_ANSWER) { r, id, at -> r.cancel(id, at, bolusId) }
    override suspend fun logCarbs(grams: Int) = send(Outcome.NOT_LOGGED) { r, id, at -> r.logCarbs(id, at, grams) }

    /**
     * Sends one new request, [cannot] when the bolus layer's log cannot be read, then reads the
     * bolus in progress again so Now shows what it became.
     */
    private suspend fun send(cannot: Outcome, request: suspend (BolusRequests, String, Long) -> Answer): Answer {
        val id = UUID.randomUUID().toString()
        val requests = requests() ?: return Answer(id, cannot)
        return withContext(Dispatchers.IO) { request(requests, id, clockMs() / 1000) }.also { refresh() }
    }

    private fun bolusTimeMs(item: HistoryLogItem): Long? {
        val log = runCatching { item.parse() }.getOrNull() as? BolusDeliveryHistoryLog ?: return null
        if (log.deliveredTotal <= 0) return null
        return pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(log.pumpTimeSec)).toEpochMilli()
    }

    companion object {
        const val DAY_MS = 24 * 60 * 60_000L
        /** How often Now asks the pump for its values while it is open. */
        const val ASK_EVERY_MS = 60_000L
        /** Enough of the pump's bolus history for a day's chart, automatic boluses included. */
        const val BOLUSES = 80
    }
}
