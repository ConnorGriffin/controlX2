package com.jwoglom.controlx2.sync.tandemsource.upload

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * The Tandem Source web uploader's calls, in the order a session makes them. Shapes follow
 * tandem-upload-discovery `docs/uploader-request-shapes.md`. Two adapters: [HttpUploaderApi] talks
 * to Tandem; [DryRunUploaderApi] answers locally and keeps the request bodies.
 */
interface UploaderApi {
    suspend fun identification(serialNumber: String, modelNumber: String, pumpPartNumber: String): Identification
    suspend fun upload(request: UploadRequest): UploadResponse
    suspend fun liveness()
    suspend fun transceive(request: TransceiveRequest): TransceiveResponse
    suspend fun status(serialNumber: String, modelNumber: String, uploadId: String): UploadStatus
}

/** [problem] says, for the screens, which side the upload stopped on. */
class TandemSourceUploadException(
    message: String,
    val statusCode: Int? = null,
    val problem: UploadProblem = UploadProblem.OTHER,
) : Exception(message)

enum class UploadProblem {
    /** No answer from Tandem Source: no connection, or a timeout. */
    NO_ANSWER,
    /** Tandem Source answered with an error. */
    REFUSED,
    /** The pump, or its stored history, could not give what the upload needs. */
    PUMP,
    OTHER,
}

// Response fields are nullable: they come from the cloud and are checked where they are used.

class Identification(val device: Device?, val pumper: Pumper?, val lastUpload: LastUpload?) {
    class Device(val serialNumber: String?, val modelNumber: String?, val assignmentId: String?)
    class Pumper(val id: String?)
    class LastUpload(val lastUploadedEventIndex: Long?)
}

class UploadRequest(
    val uploadId: String,
    val assignmentId: String,
    val pumperId: String,
    val firstPumpEvent: Long,
    val lastPumpEvent: Long,
    val serialNumber: String,
    val modelNumber: String,
    val pumpVersionInfo: PumpVersionInfo,
)

class PumpVersionInfo(
    val armSwVersion: String,
    val mspSwVersion: String,
    val shouldBeBits: Long,
    val shouldNotBeBits: Long,
    val swMasksCRC: Long,
    val swFontsCRC: Long,
    val swRasterCRC: Long,
    val pumpSN: String,
    val pumpPartNumber: Long,
    val pumpRev: String,
    val pcbaSN: Long,
    val pcbaRev: String,
    val pumpSnCode: Long,
    val modelNumber: String,
    val timestamp: Long,
)

/** One script item. `sendCargo` is base64; `receiveCount` defaults to 1 when absent. */
class Exchange(
    val sendMessageType: Int?,
    val sendCargo: String? = null,
    val receiveMessageType: Int? = null,
    val receiveCount: Int? = null,
)

class UploadResponse(val exchanges: List<Exchange>?, val uploadActivity: JsonObject? = null)

class TransceiveRequest(
    val uploadId: String,
    val received: String,
    val usbPumpConnection: UsbPumpConnection,
    val clientOs: String,
    val clientOsVersion: String,
    val clientBrowser: String,
    val clientBrowserVersion: String,
    val browserTimeUtc: String,
    val pumpDateTime: String,
    val clientDateTimeWithOffSet: String,
)

class UsbPumpConnection(val productId: String, val vendorId: String, val serialNumber: String, val modelNumber: String)

class TransceiveResponse(val exchanges: List<Exchange>?)

class UploadStatus(val progress: Int?, val pollIntervalSeconds: Int?, val errorCode: String?)

object UploaderJson {
    // No HTML escaping, so base64 '=' and '+' go out as written.
    val gson: Gson = GsonBuilder().disableHtmlEscaping().create()
    val prettyGson: Gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()
}

/** [UploaderApi] over HTTPS to Tandem Source, `Authorization: Bearer` on every call. */
class HttpUploaderApi(
    private val baseUrl: String,
    private val bearerToken: suspend () -> String,
) : UploaderApi {
    private val gson = UploaderJson.gson

    override suspend fun identification(serialNumber: String, modelNumber: String, pumpPartNumber: String): Identification =
        parse(call("GET", "/api/uploader/identification/${seg(serialNumber)}/${seg(modelNumber)}/${seg(pumpPartNumber)}"))

    override suspend fun upload(request: UploadRequest): UploadResponse =
        // The web uploader sends `api-version: 2` on this call only; without it the cloud answers
        // 400 UnsupportedApiVersion.
        parse(call("POST", "/api/uploader/upload", gson.toJson(request), mapOf("api-version" to "2")))

    override suspend fun liveness() {
        call("HEAD", "/api/uploader/liveness")
    }

    override suspend fun transceive(request: TransceiveRequest): TransceiveResponse =
        parse(call("POST", "/api/uploader/upload/transceive", gson.toJson(request)))

    override suspend fun status(serialNumber: String, modelNumber: String, uploadId: String): UploadStatus =
        parse(call("GET", "/api/uploader/upload/status/${seg(serialNumber)}/${seg(modelNumber)}/${seg(uploadId)}"))

    private inline fun <reified T> parse(body: String): T =
        try {
            gson.fromJson(body, T::class.java) ?: throw TandemSourceUploadException("empty ${T::class.simpleName}")
        } catch (e: JsonParseException) {
            throw TandemSourceUploadException("unparseable ${T::class.simpleName}: ${e.message}")
        }

    private suspend fun call(method: String, path: String, body: String? = null, headers: Map<String, String> = emptyMap()): String {
        val token = bearerToken()
        return withContext(Dispatchers.IO) {
            val connection = URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection
            try {
                connection.requestMethod = method
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Accept", "application/json")
                headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
                if (body != null) {
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                if (code / 100 != 2) {
                    val detail = read(connection.errorStream).take(ERROR_BODY_CHARS)
                    throw TandemSourceUploadException("$method $path answered HTTP $code: $detail", code, UploadProblem.REFUSED)
                }
                if (method == "HEAD") "" else read(connection.inputStream)
            } catch (e: IOException) {
                throw TandemSourceUploadException("$method $path failed: ${e.message}", problem = UploadProblem.NO_ANSWER)
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun read(stream: InputStream?): String = stream?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()

    private fun seg(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private companion object {
        const val TIMEOUT_MS = 60_000
        /** Error bodies are logged; keep them short. */
        const val ERROR_BODY_CHARS = 600
    }
}
