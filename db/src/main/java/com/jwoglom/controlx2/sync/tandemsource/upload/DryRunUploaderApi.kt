package com.jwoglom.controlx2.sync.tandemsource.upload

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64

/**
 * [UploaderApi] that makes no network call. It answers with a script of the same 20 exchanges as
 * the owner's recorded upload (tandem-upload-discovery ledger U8): a one-record probe at log
 * index 1, the 18 settings reads, then a history request for the newest [historyRecords] records.
 * Each upload and transceive request body is kept as pretty JSON.
 */
class DryRunUploaderApi(private val historyRecords: Int) : UploaderApi {
    var uploadBody: String? = null
        private set
    val transceiveBodies = mutableListOf<String>()

    override suspend fun identification(serialNumber: String, modelNumber: String, pumpPartNumber: String) =
        Identification(
            Identification.Device(serialNumber, modelNumber, DRY_RUN_ASSIGNMENT_ID),
            Identification.Pumper(DRY_RUN_PUMPER_ID),
            Identification.LastUpload(null),
        )

    override suspend fun upload(request: UploadRequest): UploadResponse {
        uploadBody = UploaderJson.prettyGson.toJson(request)
        return UploadResponse(script(request.firstPumpEvent, request.lastPumpEvent))
    }

    override suspend fun liveness() {}

    override suspend fun transceive(request: TransceiveRequest): TransceiveResponse {
        transceiveBodies += UploaderJson.prettyGson.toJson(request)
        return TransceiveResponse(emptyList())
    }

    override suspend fun status(serialNumber: String, modelNumber: String, uploadId: String) =
        UploadStatus(progress = 100, pollIntervalSeconds = 1, errorCode = "")

    private fun script(firstPumpEvent: Long, lastPumpEvent: Long): List<Exchange> {
        val start = maxOf(lastPumpEvent - historyRecords + 1, firstPumpEvent + 1)
        val count = (lastPumpEvent - start + 1).toInt()
        return listOf(history(firstPumpEvent + 1, 1)) +
            SETTINGS_READS.flatMap { (send, receive) ->
                if (send == 175) (0..5).map { Exchange(175, b64(byteArrayOf(it.toByte())), 176, 1) }
                else listOf(Exchange(send, null, receive, 1))
            } +
            history(start, count)
    }

    private fun history(start: Long, count: Int) = Exchange(
        TandemSourceUploadSession.HISTORY_REQUEST,
        b64(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(start.toInt()).putInt(count).array()),
        125,
        count,
    )

    private fun b64(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

    private companion object {
        const val DRY_RUN_ASSIGNMENT_ID = "00000000-0000-4000-8000-00000000d1a1"
        const val DRY_RUN_PUMPER_ID = "00000000-0000-4000-8000-00000000d1a2"

        /** U8's settings reads in script order, send → expected reply. */
        val SETTINGS_READS = listOf(
            178 to 179, 247 to 248, 181 to 182, 170 to 171, 184 to 185, 198 to 199, 212 to 213,
            230 to 231, 173 to 174, 175 to 176, 227 to 228, 243 to 244, 245 to 246,
        )
    }
}
