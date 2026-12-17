package com.harmonichq.watch

import android.content.Context
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import com.harmonichq.bolus.ControlX2PumpLink
import com.harmonichq.bolus.ControlX2Quotes
import com.harmonichq.bolus.HarmonicBolus
import com.harmonichq.glucose.Glucose
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQIOBRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQIOBResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser.LOG_MESSAGE_CLASS_TO_ID
import kotlinx.coroutines.flow.first
import timber.log.Timber

/**
 * The watch link for as long as CommService runs: CommService starts it, hands
 * it every pump message, and stops it. It lives with the service, not an
 * activity, so the watch is answered with the phone's screens closed.
 *
 * ControlX2's calculator ([ControlX2Quotes]) reads a [DataStore]; MainActivity
 * fills ControlX2's own only while it is open, so the link keeps its own, fed
 * from the pump messages the calculator asks for.
 */
object HarmonicWatch {
    private class Running(val watch: ConnectIqWatch, val lifecycle: ServiceLifecycle, val pump: Pump)

    private var running: Running? = null

    /** Starts the link. Call it on the main thread. Nothing it does can stop the pump service starting. */
    fun start(context: Context, sendPumpMessages: (ByteArray) -> Unit, history: HistoryLogRepo) = try {
        stop()
        val app = context.applicationContext
        val lifecycle = ServiceLifecycle()
        val pump = Pump(sendPumpMessages, history)
        val quotes = ControlX2Quotes(lifecycle, pump.ds, { _, messages -> sendPumpMessages(PumpMessageSerializer.toBulkBytes(messages)) })
        val watch = ConnectIqWatch(SdkGarminConnect(app), { HarmonicBolus.requests(app) }, quotes, Glucose.feed(app), pump)
        running = Running(watch, lifecycle, pump)
        watch.start()
    } catch (e: Exception) {
        Timber.e(e, "HarmonicWatch: not started")
    }

    /** Every pump message, on the pump thread. */
    fun onPumpMessage(message: Message) {
        running?.pump?.onPumpMessage(message)
    }

    /** Stops the link. Call it on the main thread. */
    fun stop() {
        running?.let {
            it.watch.stop()
            it.lifecycle.end()
        }
        running = null
    }

    /** CommService's lifetime, as a [LifecycleOwner]. */
    private class ServiceLifecycle : LifecycleOwner {
        private val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
        fun end() {
            registry.currentState = Lifecycle.State.DESTROYED
        }
    }

    /** ControlX2's pump connection and bolus history, as the watch's state shows them. */
    private class Pump(private val sendPumpMessages: (ByteArray) -> Unit, private val history: HistoryLogRepo) : WatchPump {
        val ds = DataStore()
        @Volatile override var onBoardMilliunits: Long? = null
        @Volatile private var lastBolus: Pair<Int, PastBolus>? = null
        @Volatile private var askedMs = 0L

        override val connected get() = ControlX2PumpLink.connected

        fun onPumpMessage(message: Message) {
            when (message) {
                is BolusCalcDataSnapshotResponse -> ds.bolusCalcDataSnapshot.postValue(message)
                is LastBGResponse -> ds.bolusCalcLastBG.postValue(message)
                is ControlIQIOBResponse -> onBoardMilliunits = message.pumpDisplayedIOB
                is LastBolusStatusAbstractResponse -> if (message.timestamp > 0) {
                    lastBolus = message.bolusId to PastBolus(pumpTimeToLocalTz(message.timestampInstant).epochSecond, message.deliveredVolume)
                }
            }
        }

        /** The bolus history, with the pump's last bolus added when the history has not caught up with it. */
        override suspend fun boluses(sinceSec: Long): List<PastBolus> {
            val sid = ControlX2PumpLink.pumpSid
            val typeId = LOG_MESSAGE_CLASS_TO_ID[BolusDeliveryHistoryLog::class.java]
            val logged = if (sid == null || typeId == null) emptyList() else history.getLatestItemsForTypes(sid, listOf(typeId), BOLUSES).first()
                .mapNotNull { runCatching { it.parse() }.getOrNull() as? BolusDeliveryHistoryLog }
                .filter { it.deliveredTotal > 0 }
                .map { it.bolusID to PastBolus(pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(it.pumpTimeSec)).epochSecond, it.deliveredTotal.toLong()) }
            val last = lastBolus?.takeIf { (id, _) -> logged.none { it.first == id } }
            return (logged + listOfNotNull(last)).map { it.second }.filter { it.time >= sinceSec }.sortedBy { it.time }
        }

        /** Asks for insulin on board, the last bolus and new history, at most every [ASK_EVERY_MS]. */
        override fun ask() {
            val now = System.currentTimeMillis()
            if (!connected || now - askedMs < ASK_EVERY_MS) return
            askedMs = now
            sendPumpMessages(PumpMessageSerializer.toBulkBytes(listOf(
                ControlIQIOBRequest(),
                LastBolusStatusRequestBuilder.create(ControlX2PumpLink.apiVersion),
                HistoryLogStatusRequest(),
            )))
        }
    }

    /** Enough of the pump's bolus history for the watch's day, automatic boluses included. */
    private const val BOLUSES = 80
    private const val ASK_EVERY_MS = 30_000L
}
