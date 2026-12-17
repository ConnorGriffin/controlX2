package com.harmonichq.bolus

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.CancelBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CurrentBolusStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBolusStatusV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteCarbEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope

/**
 * A pump that answers PumpX2 messages the way a t:slim X2 does, with made-up
 * numbers. It hands out increasing bolus ids, delivers what it is asked for,
 * stops a running bolus on cancel, and remembers its last bolus. A test can
 * make it drop the link, keep quiet, answer late, refuse, or lose a message.
 */
class FakePump(private val scope: TestScope) : PumpLink {
    class Bolus(val id: Int, val requested: Long, var delivered: Long)

    lateinit var phone: BolusRequests

    override var connected = true
    override var bolusAllowed = true
    override var controlX2Pending = false
    override var pumpSid: Int? = 1001
    override val apiVersion: ApiVersion = KnownApiVersion.API_V2_5.get()

    /** Every message that reached the pump, in order. */
    val received = mutableListOf<Message>()
    val boluses get() = received.filterIsInstance<InitiateBolusRequest>()
    /** Messages that ask the pump to do something, not just read. */
    val actions get() = received.filter {
        it is BolusPermissionRequest || it is InitiateBolusRequest ||
            it is CancelBolusRequest || it is RemoteCarbEntryRequest
    }

    /** Messages the pump acts on but never answers. */
    val quietTo = mutableSetOf<Class<out Message>>()
    /** Milliseconds before each answer. */
    var answerAfterMs = 0L
    var grantsPermission = true
    /** A bolus message that is lost on the way: the pump never sees it. */
    var losesBolus = false
    /** Messages whose sending throws, as a broken link might. */
    val throwsOn = mutableSetOf<Class<out Message>>()
    /** Every reply the phone got, and whether it said the reply was its own. */
    val replies = mutableListOf<Pair<Message, Boolean>>()
    /** Runs when a bolus arrives, before the pump answers. */
    var onBolus: () -> Unit = {}

    /** The bolus being delivered, if any. */
    var running: Bolus? = null
    /** The last bolus that stopped. */
    var last = Bolus(id = 199, requested = 1000, delivered = 1000)
    private var nextBolusId = 200

    /** Milliseconds after a bolus stops before the pump's last-bolus report shows it. */
    var lastCatchesUpAfterMs = 0L

    /** The running bolus finishes, all of it delivered. */
    fun finish() = stop(running!!.also { it.delivered = it.requested })

    /** A bolus started on the pump itself, or by another app. */
    fun outsideBolus(requested: Long) {
        running = Bolus(nextBolusId++, requested, 0)
    }

    private fun stop(bolus: Bolus) {
        running = null
        if (lastCatchesUpAfterMs == 0L) {
            last = bolus
        } else {
            scope.launch {
                delay(lastCatchesUpAfterMs)
                last = bolus
            }
        }
    }

    override fun send(message: Message) = receive(message)
    override fun sendBolus(request: InitiateBolusRequest) = receive(request)

    /** The pump's current bolus, as ControlX2's own status read gets it. */
    fun currentStatus(): CurrentBolusStatusResponse = running
        ?.let { CurrentBolusStatusResponse(1, it.id, 0, it.requested, 0, 0) }
        ?: CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0)

    /** A reply to someone else's read reaches the phone, as every pump message does. */
    fun replyToControlX2(message: Message) = answer(message)

    private fun answer(message: Message) {
        replies += message to phone.onPumpMessage(message)
    }

    private fun receive(message: Message) {
        if (message.javaClass in throwsOn) throw IllegalStateException("link failed sending ${message.javaClass.simpleName}")
        if (!connected) return
        if (message is InitiateBolusRequest && losesBolus) return
        received += message
        val answer: Message? = when (message) {
            is BolusPermissionRequest ->
                if (grantsPermission) BolusPermissionResponse(0, nextBolusId++, 0)
                else BolusPermissionResponse(1, 0, 1)
            is TimeSinceResetRequest -> TimeSinceResetResponse(500_000_000L, 1_000_000L)
            is RemoteCarbEntryRequest -> RemoteCarbEntryResponse(0)
            is InitiateBolusRequest -> {
                running = Bolus(message.bolusID, message.totalVolume, 0)
                onBolus()
                InitiateBolusResponse(0, message.bolusID, 0)
            }
            is CancelBolusRequest -> {
                val r = running
                if (r != null && r.id == message.bolusId) {
                    stop(r)
                    CancelBolusResponse(0, message.bolusId, 0)
                } else {
                    CancelBolusResponse(1, message.bolusId, 2)
                }
            }
            is CurrentBolusStatusRequest -> currentStatus()
            is LastBolusStatusV2Request ->
                LastBolusStatusV2Response(0, last.id, 0, last.delivered, 3, 0, 0, 0, last.requested)
            else -> null
        }
        if (answer == null || message.javaClass in quietTo || !connected) return
        if (answerAfterMs == 0L) {
            answer(answer)
        } else {
            scope.launch {
                delay(answerAfterMs)
                if (connected) answer(answer)
            }
        }
    }
}
