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
class BolusRequests internal constructor(
    dir: File,
    private val pump: PumpLink,
    private val now: () -> Long = { System.currentTimeMillis() / 1000 },
    private val owner: BolusOwner = BolusOwner.process,
    syncDir: (File) -> Unit = {},
) {
    private val log = RequestLog(dir, syncDir)
    private val exchange = PumpExchange(pump)
    /** Held for every decision and every write, never while waiting on the pump. */
    private val state = Mutex()

    /** False once the request log could not be written: Harmonic boluses are off until a restart. */
    val available get() = !log.broken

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
        if (log.all().any { it.inProgress() }) owner.harmonicTakes()
    }

    /** Sends a bolus of [tenths] tenths of a unit, with [carbs] grams, once. */
    suspend fun bolus(id: String, sentAt: Long, tenths: Int, carbs: Int): Answer {
        if (!REQUEST_ID.matches(id)) return Answer(id, NOT_SENT)
        return guarded({ Answer(id, if (log[id]?.asked == true) NO_ANSWER else NOT_SENT) }) {
            val record = state.withLock {
                log[id]?.let { return answer(it) }
                val refusal = when {
                    log.broken -> "the request log cannot be written"
                    tenths <= 0 || carbs < 0 -> "nothing to send"
                    late(sentAt) -> "late"
                    !pump.connected -> "pump not connected"
                    !pump.bolusAllowed -> "insulin delivery actions are off"
                    log.all().any { it.outcome == SENDING || it.outcome == CANCELING } -> "another bolus is being sent or cancelled"
                    !owner.harmonicTakes() -> "ControlX2 has a bolus in flight"
                    else -> null
                }
                refusal?.let { Timber.i("BolusRequests: $id not sent: $it") }
                log.write(Record(id, Kind.BOLUS, sentAt, if (refusal == null) SENDING else NOT_SENT, tenths, carbs))
            }
            if (record.outcome == SENDING) deliver(record)
            state.withLock {
                releaseOwner()
                answer(log[id]!!)
            }
        }
    }

    /** Reads the pump for the bolus [bolusId] names. It never sends a bolus. */
    suspend fun check(id: String, sentAt: Long, bolusId: String): Answer {
        if (!REQUEST_ID.matches(id)) return Answer(id, NO_ANSWER)
        // No bolus is ever sent under an id the log cannot hold.
        if (!REQUEST_ID.matches(bolusId)) return Answer(id, NOT_SENT)
        return guarded({ Answer(id, NO_ANSWER) }) {
            val target = state.withLock {
                log[id]?.let { return answer(it) }
                val bolus = bolusFor(bolusId, sentAt)
                if (bolus == null || bolus.outcome !in setOf(SENT, NO_ANSWER, CANCEL_NO_ANSWER)) {
                    return answer(log.write(report(id, Kind.CHECK, sentAt, bolusId, bolus)))
                }
                log.write(report(id, Kind.CHECK, sentAt, bolusId, bolus))
                bolus
            }
            val seen = exchange.session { read() }
            state.withLock {
                settleAll(seen)
                releaseOwner()
                answer(log.write(report(id, Kind.CHECK, sentAt, bolusId, log[target.id]!!)))
            }
        }
    }

    /** Stops the bolus [bolusId] names and reports what the pump delivered. */
    suspend fun cancel(id: String, sentAt: Long, bolusId: String): Answer {
        if (!REQUEST_ID.matches(id) || !REQUEST_ID.matches(bolusId)) return Answer(id, CANCEL_NO_ANSWER)
        return guarded({ Answer(id, CANCEL_NO_ANSWER) }) {
            val target = state.withLock {
                log[id]?.let { return answer(it) }
                if (late(sentAt)) {
                    Timber.i("BolusRequests: cancel $id late")
                    return answer(log.write(Record(id, Kind.CANCEL, sentAt, CANCEL_NO_ANSWER, target = bolusId)))
                }
                val bolus = bolusFor(bolusId, sentAt)
                when {
                    // Nothing was asked of the pump. Nothing was delivered, but only the pump reports a number.
                    bolus == null || bolus.outcome == NOT_SENT -> return answer(
                        log.write(Record(id, Kind.CANCEL, sentAt, CANCELED, grams = bolus?.grams ?: 0, target = bolusId)),
                    )
                    bolus.outcome == CANCELED ->
                        return answer(log.write(report(id, Kind.CANCEL, sentAt, bolusId, bolus)))
                    bolus.outcome == SENDING && !bolus.asked -> {
                        // Still before the bolus message: the sender sees this and never sends it.
                        val stopped = log.write(bolus.copy(outcome = NOT_SENT))
                        releaseOwner()
                        return answer(log.write(report(id, Kind.CANCEL, sentAt, bolusId, stopped).copy(outcome = CANCELED)))
                    }
                }
                val canceling = log.write(bolus!!.copy(outcome = CANCELING))
                log.write(report(id, Kind.CANCEL, sentAt, bolusId, canceling))
                canceling
            }
            val x = target.pumpBolusId!!
            val (reply, seen) = exchange.session {
                val reply = ask(CancelBolusRequest(x), CancelBolusResponse::class.java) { it.bolusId == x }
                var seen = read()
                // The pump's last-bolus report can lag a stopped bolus: wait for it rather than guess.
                var waited = 0L
                while (seen.current != null && !seen.runs(x) && !seen.stopped(x) && waited < LAST_CATCHES_UP_MS) {
                    delay(REREAD_MS)
                    waited += REREAD_MS
                    seen = read()
                }
                reply to seen
            }
            state.withLock {
                val (outcome, delivered) = when {
                    seen.stopped(x) -> CANCELED to seen.last!!.deliveredVolume
                    seen.current == null || seen.runs(x) -> CANCEL_NO_ANSWER to null
                    // The pump shows it stopped but has not said how much went in.
                    else -> CANCELED to null
                }
                Timber.i("BolusRequests: cancel $id of ${target.id}: $outcome, delivered $delivered, pump said $reply")
                var bolus = log[target.id]!!
                if (bolus.outcome == CANCELING) {
                    bolus = log.write(bolus.copy(outcome = outcome, delivered = delivered, running = outcome == CANCEL_NO_ANSWER))
                }
                settleAll(seen)
                releaseOwner()
                answer(log.write(report(id, Kind.CANCEL, sentAt, bolusId, bolus).copy(outcome = outcome, delivered = delivered)))
            }
        }
    }

    /** Logs [grams] of carbs eaten without a bolus, at [sentAt]. */
    suspend fun logCarbs(id: String, sentAt: Long, grams: Int): Answer {
        if (!REQUEST_ID.matches(id)) return Answer(id, NOT_LOGGED)
        return guarded({ Answer(id, NOT_LOGGED) }) {
            state.withLock {
                log[id]?.let { return answer(it) }
                val outcome = if (grams <= 0 || late(sentAt)) NOT_LOGGED else LOGGED
                answer(log.write(Record(id, Kind.CARBS, sentAt, outcome, grams = grams)))
            }
        }
    }

    /** Every carbs entry logged, oldest first. */
    fun loggedCarbs(): List<LoggedCarbs> = log.all()
        .filter { it.kind == Kind.CARBS && it.outcome == LOGGED }
        .map { LoggedCarbs(it.id, it.sentAt, it.grams) }

    /** Every message the pump sends, from any asker; the ones this layer waits for are taken. */
    fun onPumpMessage(message: Message) = exchange.receive(message)

    /** Runs [block]; if the request log cannot be written, answers [fail] and takes no more boluses. */
    private inline fun guarded(fail: () -> Answer, block: () -> Answer): Answer = try {
        block()
    } catch (e: RequestLogBroken) {
        Timber.e(e, "BolusRequests: the request log cannot be written; Harmonic boluses are off")
        releaseOwner()
        fail()
    }

    private suspend fun deliver(record: Record) = exchange.session {
        // One bolus at a time on the pump, whoever started it.
        val seen = read()
        val busy = state.withLock {
            settleAll(seen)
            when {
                log[record.id]!!.outcome != SENDING -> "stopped"
                seen.current == null -> "the pump did not say whether a bolus is running"
                seen.running -> "the pump is running a bolus"
                log.all().any { it.id != record.id && it.inProgress() } -> "an earlier bolus is unresolved"
                else -> null
            }
        }
        if (busy != null) {
            Timber.i("BolusRequests: ${record.id} not sent: $busy")
            return@session finish(record.id, NOT_SENT)
        }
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

    /** Cancels a permission the bolus will not use, so the pump does not hold it open. */
    private suspend fun PumpExchange.Session.giveBack(x: Int, id: String) {
        ask(CancelBolusRequest(x), CancelBolusResponse::class.java) { it.bolusId == x }
        finish(id, NOT_SENT)
    }

    private suspend fun finish(id: String, outcome: Outcome) = state.withLock {
        val r = log[id]!!
        // A cancel may have moved the bolus on while the pump was asked.
        if (r.outcome == SENDING) log.write(r.copy(outcome = outcome, running = outcome == SENT))
    }

    /** What the pump says about its current and last bolus; null where it did not answer. */
    private class Seen(val current: CurrentBolusStatusResponse?, val last: LastBolusStatusAbstractResponse?) {
        /** The pump is delivering some bolus, or about to. */
        val running get() = current != null && current.status != CurrentBolusStatus.ALREADY_DELIVERED_OR_INVALID
        fun runs(x: Int) = running && current!!.bolusId == x
        /** The pump's last finished bolus is this one. */
        fun stopped(x: Int) = last != null && last.bolusId == x
    }

    private suspend fun PumpExchange.Session.read() = Seen(
        ask(CurrentBolusStatusRequest(), CurrentBolusStatusResponse::class.java),
        ask(LastBolusStatusRequestBuilder.create(pump.apiVersion), LastBolusStatusAbstractResponse::class.java),
    ).also { Timber.i("BolusRequests: on the pump: current ${it.current}, last ${it.last}") }

    /**
     * Moves every Harmonic bolus the pump has news of on by what it said.
     * A bolus becomes sent or canceled only when the pump shows its id running
     * or as its last bolus; it is never inferred unsent, since the last-bolus
     * report can lag a finished bolus. An unresolved one stops counting as in
     * progress once the pump reads idle twice, [IDLE_RELEASE_S] seconds apart.
     */
    private fun settleAll(seen: Seen) {
        if (seen.current == null) return
        for (r in log.all()) {
            val x = r.pumpBolusId ?: continue
            if (r.kind != Kind.BOLUS) continue
            val delivered = if (seen.stopped(x)) seen.last!!.deliveredVolume else r.delivered
            var next = when (r.outcome) {
                SENT -> r.copy(running = seen.runs(x), delivered = delivered)
                NO_ANSWER -> when {
                    seen.runs(x) -> r.copy(outcome = SENT, running = true)
                    seen.stopped(x) -> r.copy(outcome = SENT, running = false, delivered = delivered)
                    else -> r
                }
                CANCEL_NO_ANSWER -> if (seen.stopped(x)) r.copy(outcome = CANCELED, running = false, delivered = delivered) else r
                else -> r
            }
            if (next.unresolved() && !next.released) {
                val since = next.idleSince
                next = when {
                    seen.running -> next.copy(idleSince = null)
                    since == null -> next.copy(idleSince = now())
                    now() - since >= IDLE_RELEASE_S -> next.copy(released = true).also {
                        Timber.i("BolusRequests: ${r.id} stays ${r.outcome} but no longer holds the pump")
                    }
                    else -> next
                }
            }
            if (next != r) log.write(next)
        }
    }

    /** Hands the bolus in flight back once no Harmonic bolus is in progress. */
    private fun releaseOwner() {
        if (log.all().none { it.inProgress() }) owner.harmonicDone()
    }

    /**
     * The bolus [bolusId] names. One the phone never got is recorded as not
     * sent now, so that if it arrives later it is never sent.
     */
    private fun bolusFor(bolusId: String, sentAt: Long): Record? {
        val known = log[bolusId] ?: return log.write(Record(bolusId, Kind.BOLUS, sentAt, NOT_SENT))
        return known.takeIf { it.kind == Kind.BOLUS }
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

    private fun Record.unresolved() = outcome == NO_ANSWER || outcome == CANCEL_NO_ANSWER

    /** A Harmonic bolus that may still be on its way or running. */
    private fun Record.inProgress() = kind == Kind.BOLUS && (
        outcome == SENDING || outcome == CANCELING || (unresolved() && !released) || (outcome == SENT && running)
    )

    companion object {
        const val LATE_AFTER_S = 60L
        const val AHEAD_UP_TO_S = 10L
        /** How far apart two idle reads must be before an unresolved bolus stops holding the pump. */
        const val IDLE_RELEASE_S = 10L
        /** How long a cancel waits for the pump's last-bolus report to show the stopped bolus. */
        private const val LAST_CATCHES_UP_MS = 10_000L
        private const val REREAD_MS = 1_000L

        private val opened = HashMap<String, Result<BolusRequests>>()

        /**
         * The one instance for [dir] in this process, so a recreated service
         * reuses it. If its log cannot be read, it throws, now and on every
         * later call: Harmonic boluses stay off until the process restarts.
         */
        @Synchronized
        fun open(dir: File, pump: PumpLink): BolusRequests = opened.getOrPut(dir.canonicalPath) {
            runCatching { BolusRequests(dir, pump, syncDir = ::syncFolder) }
                .onFailure { Timber.e(it, "BolusRequests: off, the request log cannot be read") }
        }.getOrThrow()
    }
}
