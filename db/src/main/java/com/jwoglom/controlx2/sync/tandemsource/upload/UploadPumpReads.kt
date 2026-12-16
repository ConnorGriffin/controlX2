package com.jwoglom.controlx2.sync.tandemsource.upload

import kotlinx.coroutines.delay
import com.jwoglom.controlx2.sync.tandemsource.upload.settings.SETTINGS_PUMP_READS
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpVersionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest

/**
 * Every pumpX2 request the Tandem Source upload may send: read-only `currentStatus` reads.
 *
 * The cloud's script speaks USB opcodes, which are not pumpX2 Bluetooth opcodes; several collide
 * with pump control commands (USB 152 is Bluetooth FillCannulaRequest, which delivers insulin).
 * The upload answers the script locally and only ever reads from the pump through
 * [UploadPumpReads], which refuses any class not listed here.
 */
val UPLOAD_PUMP_READS: List<Class<out Message>> = SETTINGS_PUMP_READS + listOf(
    PumpVersionRequest::class.java,      // identification and pumpVersionInfo
    TimeSinceResetRequest::class.java,   // pump clock and the hourly counter's origin
    HistoryLogStatusRequest::class.java, // firstPumpEvent
    HistoryLogRequest::class.java,       // ControlX2's history fetcher, for records not yet stored
)

/** Sends one pumpX2 request to the pump and returns its response. */
fun interface PumpReadTransport {
    /** @throws PumpReadException when the pump is unreachable, errors, or does not answer */
    suspend fun send(request: Message): Message
}

class PumpReadException(message: String) : Exception(message)

/**
 * The one path from the Tandem Source upload to the pump. Every read is read-only, so a read that
 * fails (the Bluetooth link drops mid-read, as seen on the owner's first live upload) is sent once
 * more before the upload gives up.
 */
class UploadPumpReads(
    private val transport: PumpReadTransport,
    private val attempts: Int = 2,
    private val retryDelayMs: Long = 1_000,
) {
    suspend fun <T : Message> read(request: Message, responseClass: Class<T>): T {
        // Exact class match: a subclass of an allowed read is not on the list.
        if (request.javaClass !in UPLOAD_PUMP_READS) {
            throw IllegalArgumentException("${request.javaClass.name} is not an allowed Tandem Source upload read")
        }
        var lastError: PumpReadException? = null
        var response: Message? = null
        for (attempt in 1..attempts) {
            try {
                response = transport.send(request)
                break
            } catch (e: PumpReadException) {
                lastError = e
                if (attempt < attempts) delay(retryDelayMs)
            }
        }
        if (response == null) throw lastError ?: PumpReadException("no response to ${request.javaClass.simpleName}")
        if (!responseClass.isInstance(response)) {
            throw PumpReadException("expected ${responseClass.simpleName} for ${request.javaClass.simpleName}, got ${response.javaClass.simpleName}")
        }
        return responseClass.cast(response)!!
    }

    suspend inline fun <reified T : Message> read(request: Message): T = read(request, T::class.java)
}
