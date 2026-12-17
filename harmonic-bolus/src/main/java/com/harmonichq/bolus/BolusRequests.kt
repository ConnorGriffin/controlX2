package com.harmonichq.bolus

import com.harmonichq.bolus.Outcome.CANCELED
import com.harmonichq.bolus.Outcome.CANCELING
import com.harmonichq.bolus.Outcome.CANCEL_NO_ANSWER
import com.harmonichq.bolus.Outcome.LOGGED
import com.harmonichq.bolus.Outcome.NOT_LOGGED
import com.harmonichq.bolus.Outcome.NOT_SENT
import com.harmonichq.bolus.Outcome.NO_ANSWER
import com.harmonichq.bolus.Outcome.SENDING
import com.harmonichq.bolus.Outcome.SENT
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.LastBolusStatusRequestBuilder
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteCarbEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse.CurrentBolusStatus
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusAbstractResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog.BolusType
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.io.File

/**
 * Send, check and cancel a bolus, and log carbs, without ever sending a bolus
 * twice. Every Harmonic bolus path goes through here: the Bolus panel, the
 * watch's messages and the notification. The rules are the system spec's,
 * "Phone and watch messages"; docs/adr/adr-7-bolus-requests.md says what each one means
 * here.
 *
 * Every request carries the caller's `id` and the time it was sent, `sentAt`,
 * in Unix seconds by the sender's clock. The same id again returns what is
 * stored for it and does nothing else. Units are tenths of a unit and reach
 * the pump exactly as asked. Carbs are grams.
 *
 * [dir] holds the request log; [now] is the phone's clock, in Unix seconds.
 */
class BolusRequests(
    dir: File,
    private val pump: PumpLink,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
) {
    private val log = RequestLog(dir)
    private val exchange = PumpExchange(pump)
    /** Held for every decision and every write, never while waiting on the pump. */
    private val state = Mutex()

    init {
        // A restart mid-request: what was asked of the pump is unknown, what was not is not sent.
        for (r in log.all()) {
            val settled = when {
                r.kind == Kind.BOLUS && r.outcome == SENDING -> if (r.asked) NO_ANSWER else NOT_SENT
                r.kind != Kind.CHECK && r.outcome == CANCELING -> CANCEL_NO_ANSWER
                else -> null
            }
            if (settled != null) {
                Timber.w("BolusRequests: ${r.id} was ${r.outcome} at restart, now $settled")
                log.write(r.copy(outcome = settled))
            }
        }
    }

    /** Sends a bolus of [tenths] tenths of a unit, with [carbs] grams, once. */
    suspend fun bolus(id: String, sentAt: Long, tenths: Int, carbs: Int): Answer {
        if (!ID.matches(id)) return Answer(id, NOT_SENT)
        state.withLock { log[id]?.let { return answer(it) } }
        refreshRunning()
        val record = state.withLock {
            log[id]?.let { return answer(it) }
            val refusal = when {
                tenths <= 0 || carbs < 0 -> "nothing to send"
                late(sentAt) -> "late"
                !pump.connected -> "pump not connected"
                !pump.bolusAllowed -> "insulin delivery actions are off"
                log.all().any { it.kind == Kind.BOLUS && it.inProgress() } -> "another bolus is in progress"
                else -> null
            }
            refusal?.let { Timber.i("BolusRequests: $id not sent: $it") }
            log.write(Record(id, Kind.BOLUS, sentAt, if (refusal == null) SENDING else NOT_SENT, tenths, carbs))
        }
        if (record.outcome == SENDING) deliver(record)
        return state.withLock { answer(log[id]!!) }
    }

    /** Reads the pump for the bolus [bolusId] names. It never sends a bolus. */
    suspend fun check(id: String, sentAt: Long, bolusId: String): Answer {
        if (!ID.matches(id)) return Answer(id, NO_ANSWER)
        val target = state.withLock {
            log[id]?.let { return answer(it) }
            val bolus = bolusFor(bolusId, sentAt)
            if (bolus == null || bolus.outcome !in setOf(SENT, NO_ANSWER, CANCEL_NO_ANSWER)) {
                return answer(log.write(report(id, Kind.CHECK, sentAt, bolusId, bolus)))
            }
            log.write(report(id, Kind.CHECK, sentAt, bolusId, bolus))
            bolus
        }
        val seen = exchange.session { read(target.pumpBolusId!!) }
        return state.withLock {
            val bolus = settle(log[target.id]!!, target.outcome, seen)
            answer(log.write(report(id, Kind.CHECK, sentAt, bolusId, bolus)))
        }
    }

    /** Stops the bolus [bolusId] names and reports what the pump delivered. */
    suspend fun cancel(id: String, sentAt: Long, bolusId: String): Answer {
        if (!ID.matches(id)) return Answer(id, CANCEL_NO_ANSWER)
        val target = state.withLock {
            log[id]?.let { return answer(it) }
            if (late(sentAt)) {
                Timber.i("BolusRequests: cancel $id late")
                return answer(log.write(Record(id, Kind.CANCEL, sentAt, CANCEL_NO_ANSWER, target = bolusId)))
            }
            val bolus = bolusFor(bolusId, sentAt)
            when {
                // Nothing was asked of the pump, so nothing was delivered.
                bolus == null || bolus.outcome == NOT_SENT -> return answer(
                    log.write(Record(id, Kind.CANCEL, sentAt, CANCELED, grams = bolus?.grams ?: 0, target = bolusId, delivered = 0)),
                )
                bolus.outcome == CANCELED ->
                    return answer(log.write(report(id, Kind.CANCEL, sentAt, bolusId, bolus)))
                bolus.outcome == SENDING && !bolus.asked -> {
                    // Still before the bolus message: the sender sees this and never sends it.
                    val stopped = log.write(bolus.copy(outcome = NOT_SENT))
                    return answer(log.write(report(id, Kind.CANCEL, sentAt, bolusId, stopped).copy(outcome = CANCELED, delivered = 0)))
                }
            }
            val canceling = log.write(bolus!!.copy(outcome = CANCELING))
            log.write(report(id, Kind.CANCEL, sentAt, bolusId, canceling))
            canceling
        }
        val x = target.pumpBolusId!!
        val (reply, seen) = exchange.session {
            val reply = ask(CancelBolusRequest(x), CancelBolusResponse::class.java) { it.bolusId == x }
            var seen = read(x)
            // The pump can report a stopped bolus a moment after it says it stopped it.
            repeat(3) {
                if (reply?.wasCancelled() != true || seen.current == null || seen.runs(x) || seen.stopped(x)) return@repeat
                delay(500)
                seen = read(x)
            }
            reply to seen
        }
        return state.withLock {
            val (outcome, delivered) = when {
                seen.stopped(x) -> CANCELED to seen.last!!.deliveredVolume
                seen.current == null || seen.runs(x) -> CANCEL_NO_ANSWER to null
                seen.never(x) -> CANCELED to 0L
                reply?.wasCancelled() == true -> CANCELED to null
                else -> CANCEL_NO_ANSWER to null
            }
            Timber.i("BolusRequests: cancel $id of ${target.id}: $outcome, delivered $delivered, pump said $reply")
            var bolus = log[target.id]!!
            if (bolus.outcome == CANCELING) {
                bolus = log.write(bolus.copy(outcome = outcome, delivered = delivered, running = outcome == CANCEL_NO_ANSWER))
            }
            answer(log.write(report(id, Kind.CANCEL, sentAt, bolusId, bolus).copy(outcome = outcome, delivered = delivered)))
        }
    }

    /** Logs [grams] of carbs eaten without a bolus, at [sentAt]. */
    suspend fun logCarbs(id: String, sentAt: Long, grams: Int): Answer {
        if (!ID.matches(id)) return Answer(id, NOT_LOGGED)
        return state.withLock {
            log[id]?.let { return answer(it) }
            val outcome = if (grams <= 0 || late(sentAt)) NOT_LOGGED else LOGGED
            answer(log.write(Record(id, Kind.CARBS, sentAt, outcome, grams = grams)))
        }
    }

    /** Every carbs entry logged, oldest first. */
    fun loggedCarbs(): List<LoggedCarbs> = log.all()
        .filter { it.kind == Kind.CARBS && it.outcome == LOGGED }
        .map { LoggedCarbs(it.id, it.sentAt, it.grams) }

    /** Every message the pump sends, from any asker; the ones this layer waits for are taken. */
    fun onPumpMessage(message: Message) = exchange.receive(message)

    private suspend fun deliver(record: Record) = exchange.session {
        val permission = ask(BolusPermissionRequest(), BolusPermissionResponse::class.java)
        if (permission == null || !permission.isPermissionGranted) {
            Timber.i("BolusRequests: ${record.id} not sent: no permission ($permission)")
            return@session finish(record.id, NOT_SENT)
        }
        val x = permission.bolusId
        if (record.grams > 0 && !carbsOnPump(x, record.grams)) {
            Timber.i("BolusRequests: ${record.id} not sent: the pump did not take the carbs")
            return@session giveBack(x, record.id)
        }
        val request = InitiateBolusRequest(
            record.tenths * 100L,
            x,
            if (record.grams > 0) BolusType.toBitmask(BolusType.FOOD2, BolusType.FOOD1) else BolusType.toBitmask(BolusType.FOOD2),
            if (record.grams > 0) record.tenths * 100L else 0L,
            0L,
            record.grams,
            0,
            0L,
        )
        // The last moment before insulin: record that the pump may get it, or stop here.
        val go = state.withLock {
            val r = log[record.id]!!
            val ok = r.outcome == SENDING && !late(r.sentAt) && pump.connected && pump.bolusAllowed
            if (ok) log.write(r.copy(pumpBolusId = x, asked = true))
            ok
        }
        if (!go) {
            Timber.i("BolusRequests: ${record.id} not sent: stopped, late or disconnected before the bolus message")
            return@session giveBack(x, record.id)
        }
        Timber.i("BolusRequests: ${record.id} sending $request")
        val reply = ask(request, InitiateBolusResponse::class.java, send = { pump.sendBolus(request) }) { it.bolusId == x }
        Timber.i("BolusRequests: ${record.id} pump answered $reply")
        finish(record.id, if (reply == null) NO_ANSWER else if (reply.wasBolusInitiated()) SENT else NOT_SENT)
    }

    /** The carbs entry ControlX2's Bolus window sends before a bolus with carbs. */
    private suspend fun PumpExchange.Session.carbsOnPump(x: Int, grams: Int): Boolean {
        val time = ask(TimeSinceResetRequest(), TimeSinceResetResponse::class.java) ?: return false
        if (time.pumpTimeSecondsSinceReset <= 0) return false
        val entry = RemoteCarbEntryRequest(grams, time.pumpTimeSecondsSinceReset, x)
        return ask(entry, RemoteCarbEntryResponse::class.java)?.status == 0
    }

    /** Hands back a permission the bolus will not use, the way ControlX2's Bolus window does. */
    private suspend fun PumpExchange.Session.giveBack(x: Int, id: String) {
        ask(CancelBolusRequest(x), CancelBolusResponse::class.java) { it.bolusId == x }
        finish(id, NOT_SENT)
    }

    private suspend fun finish(id: String, outcome: Outcome) = state.withLock {
        val r = log[id]!!
        // A cancel may have moved the bolus on while the pump was asked.
        if (r.outcome == SENDING) log.write(r.copy(outcome = outcome, running = outcome == SENT))
    }

    /** Before a new bolus: has the last sent one finished? */
    private suspend fun refreshRunning() {
        val runner = state.withLock { log.all().lastOrNull { it.kind == Kind.BOLUS && it.outcome == SENT && it.running } } ?: return
        val seen = exchange.session { read(runner.pumpBolusId!!) }
        state.withLock { settle(log[runner.id]!!, SENT, seen) }
    }

    /** What the pump says about its current and last bolus. */
    private class Seen(val current: CurrentBolusStatusResponse?, val last: LastBolusStatusAbstractResponse?) {
        fun runs(x: Int) = current != null && current.bolusId == x &&
            current.status != CurrentBolusStatus.ALREADY_DELIVERED_OR_INVALID
        /** The pump's last finished bolus is this one. */
        fun stopped(x: Int) = last != null && last.bolusId == x
        /**
         * The pump never delivered it: it is not running, and the pump's last
         * bolus is older. The pump numbers boluses in order, so this one
         * would be the last if it had run.
         */
        fun never(x: Int) = current != null && !runs(x) && last != null && last.bolusId < x
    }

    private suspend fun PumpExchange.Session.read(x: Int) = Seen(
        ask(CurrentBolusStatusRequest(), CurrentBolusStatusResponse::class.java),
        ask(LastBolusStatusRequestBuilder.create(pump.apiVersion), LastBolusStatusAbstractResponse::class.java),
    ).also { Timber.i("BolusRequests: bolus $x on the pump: current ${it.current}, last ${it.last}") }

    /** Moves a bolus on by what the pump said, unless something else moved it while the pump was read. */
    private fun settle(bolus: Record, was: Outcome, seen: Seen): Record {
        if (bolus.outcome != was) return bolus
        val x = bolus.pumpBolusId!!
        val delivered = if (seen.stopped(x)) seen.last!!.deliveredVolume else bolus.delivered
        val next = when (bolus.outcome) {
            SENT -> bolus.copy(running = seen.runs(x) || seen.current == null, delivered = delivered)
            NO_ANSWER -> when {
                seen.runs(x) -> bolus.copy(outcome = SENT, running = true)
                seen.stopped(x) -> bolus.copy(outcome = SENT, running = false, delivered = delivered)
                seen.never(x) -> bolus.copy(outcome = NOT_SENT)
                else -> bolus
            }
            CANCEL_NO_ANSWER -> when {
                seen.stopped(x) -> bolus.copy(outcome = CANCELED, running = false, delivered = delivered)
                seen.never(x) -> bolus.copy(outcome = NOT_SENT, running = false)
                else -> bolus
            }
            else -> bolus
        }
        return if (next == bolus) bolus else log.write(next)
    }

    /**
     * The bolus [bolusId] names. One the phone never got is recorded as not
     * sent now, so that if it arrives later it is never sent.
     */
    private fun bolusFor(bolusId: String, sentAt: Long): Record? {
        val known = log[bolusId]
        return when {
            known != null -> known.takeIf { it.kind == Kind.BOLUS }
            ID.matches(bolusId) -> log.write(Record(bolusId, Kind.BOLUS, sentAt, NOT_SENT))
            else -> null
        }
    }

    /** A check's or cancel's record, reporting the bolus it names. */
    private fun report(id: String, kind: Kind, sentAt: Long, bolusId: String, bolus: Record?) = Record(
        id, kind, sentAt, bolus?.outcome ?: NOT_SENT, grams = bolus?.grams ?: 0, target = bolusId,
        delivered = bolus?.delivered, running = bolus?.running ?: false,
    )

    private fun answer(r: Record) = Answer(
        r.id, r.outcome,
        carbs = if (r.kind == Kind.CARBS) null else r.grams,
        deliveredMilliunits = r.delivered,
        running = r.running,
    )

    /**
     * More than [LATE_AFTER_S] seconds after it was sent, or stamped more than
     * [AHEAD_UP_TO_S] seconds ahead of the phone's clock. See
     * docs/adr/adr-7-bolus-requests.md, decision 1.
     */
    private fun late(sentAt: Long): Boolean {
        val age = now() - sentAt
        return age > LATE_AFTER_S || age < -AHEAD_UP_TO_S
    }

    private fun Record.inProgress() = outcome in setOf(SENDING, NO_ANSWER, CANCELING, CANCEL_NO_ANSWER) ||
        (outcome == SENT && running)

    companion object {
        const val LATE_AFTER_S = 60L
        const val AHEAD_UP_TO_S = 10L
        /** An id the log can hold: printable, no spaces, at most 64 characters. */
        private val ID = Regex("[\\x21-\\x7E]{1,64}")

        /** The app's one instance while the pump service runs; null before and after. */
        @Volatile
        var current: BolusRequests? = null
    }
}
