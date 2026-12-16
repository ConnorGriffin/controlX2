package com.jwoglom.controlx2.sync.tandemsource

import com.jwoglom.controlx2.pump.PumpSession
import com.jwoglom.controlx2.sync.tandemsource.upload.PumpReadException
import com.jwoglom.controlx2.sync.tandemsource.upload.PumpReadTransport
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout

/**
 * Sends one pump request at a time over the live [PumpSession] and waits for its response, which
 * CommService hands over through [onPumpMessage] / [onPumpError]. Only reached through
 * [com.jwoglom.controlx2.sync.tandemsource.upload.UploadPumpReads], which allowlists the requests.
 */
class TandemSourcePumpTransport(
    private val pumpSession: () -> PumpSession?,
    private val timeoutMs: Long = 15_000,
    private val reconnectWaitMs: Long = 60_000,
) : PumpReadTransport {
    private class Pending(val request: Message, val response: CompletableDeferred<Message>)

    private val mutex = Mutex()

    @Volatile
    private var pending: Pending? = null

    /** Waits up to [reconnectWaitMs] for a live pump session, for a read after the link dropped. */
    private suspend fun awaitSession(): PumpSession? {
        val deadline = System.currentTimeMillis() + reconnectWaitMs
        while (true) {
            pumpSession()?.takeIf { it.isActive }?.let { return it }
            if (System.currentTimeMillis() >= deadline) return null
            delay(500)
        }
    }

    override suspend fun send(request: Message): Message = mutex.withLock {
        val session = awaitSession() ?: throw PumpReadException("pump not connected")
        val p = Pending(request, CompletableDeferred())
        pending = p
        try {
            if (!session.sendCommand(request)) throw PumpReadException("pump session closed before ${request.javaClass.simpleName}")
            withTimeout(timeoutMs) { p.response.await() }
        } catch (e: TimeoutCancellationException) {
            throw PumpReadException("no ${request.responseClass.simpleName} within ${timeoutMs}ms")
        } finally {
            pending = null
        }
    }

    fun onPumpMessage(message: Message) {
        val p = pending ?: return
        if (message.javaClass == p.request.responseClass && answers(p.request, message)) p.response.complete(message)
    }

    fun onPumpError(error: TandemError) {
        val p = pending ?: return
        val errorResponse = error.errorResponse ?: return
        if (errorResponse.requestCodeId.toByte() == p.request.opCode()) {
            p.response.completeExceptionally(
                PumpReadException("pump answered ${p.request.javaClass.simpleName} with ${errorResponse.errorCode}")
            )
        }
    }

    /** Profile reads share a response opcode across profiles and segments; match the one asked for. */
    private fun answers(request: Message, response: Message): Boolean = when (request) {
        is IDPSettingsRequest -> (response as IDPSettingsResponse).idpId == request.idpId
        is IDPSegmentRequest -> (response as IDPSegmentResponse).let {
            it.idpId == request.idpId && it.segmentIndex == request.segmentIndex
        }
        else -> true
    }
}
