package com.harmonichq.glucose

import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A stand-in for Dexcom Share on this machine, shaped like the requests and
 * answers in docs/dexcom-source.md. Every account and reading is made up.
 */
class FakeShareServer(private var port: Int = 0, var clock: () -> Long = System::currentTimeMillis) {
    data class Entry(val timeMs: Long, val value: Int, val trend: Any? = "Flat")

    val username = "made-up-user@example.com"
    val password = "made-up-password"
    val accountId = "11111111-2222-3333-4444-555555555555"

    /** Readings Share holds, any order. */
    val entries = mutableListOf<Entry>()
    val sessions = mutableSetOf<String>()

    var authenticateCalls = 0
    var loginByIdCalls = 0
    @Volatile var readCalls = 0
    val readMinutes = mutableListOf<Int>()

    /** Answer every request with HTTP 500 and no code. */
    var failAll = false
    /** Answer reads with text that is not JSON. */
    var garbleReads = false
    /** Refuse sign-ins as Dexcom does after too many tries. */
    var locked = false
    /** Answer both sign-in requests with this HTTP status and body instead. */
    var signInAnswer: Pair<Int, String>? = null
    /** Hold the next sign-in-by-id answer back this long, once, as a slow network does. */
    var delayNextLoginByIdMs = 0L
    /** While set, hold every read answer back until it is counted down, as a stuck network does. */
    @Volatile var holdReads: java.util.concurrent.CountDownLatch? = null
    /** Answer sign-ins with a redirect to a page that would let them in. */
    var redirectSignIns = false
    /** Put these into every read answer as they are, after the good readings. */
    val malformed = mutableListOf<Any>()

    private var server: NanoHTTPD? = null

    val baseUrl get() = "http://127.0.0.1:$port/ShareWebServices/Services"

    fun start(): FakeShareServer {
        if (port == 0) port = java.net.ServerSocket(0).use { it.localPort }
        val s = object : NanoHTTPD("127.0.0.1", port) {
            override fun serve(session: IHTTPSession): Response = handle(session)
        }
        s.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
        server = s
        return this
    }

    fun stop() {
        server?.stop()
        server = null
    }

    /** Ends every session, as Dexcom does when one expires. */
    fun expireSessions() = sessions.clear()

    private fun handle(ex: NanoHTTPD.IHTTPSession): NanoHTTPD.Response {
        val path = ex.uri.substringAfter("/ShareWebServices/Services/")
        val query = ex.parms
        val length = ex.headers["content-length"]?.toIntOrNull() ?: 0
        val body = String(ByteArray(length).also { buf ->
            var read = 0
            while (read < length) read += ex.inputStream.read(buf, read, length - read)
        })
        if (failAll) return reply(500, "<html>Server Error</html>")
        if (ex.uri.endsWith("/let-in")) return reply(200, "\"$accountId\"")
        if (redirectSignIns && path.startsWith("General/")) {
            if (path.endsWith("AuthenticatePublisherAccount")) authenticateCalls++ else loginByIdCalls++
            return reply(302, "").apply { addHeader("Location", "http://127.0.0.1:$port/let-in") }
        }
        if (path.startsWith("General/")) signInAnswer?.let { (status, text) ->
            if (path.endsWith("AuthenticatePublisherAccount")) authenticateCalls++ else loginByIdCalls++
            return reply(status, text)
        }
        return when (path) {
            "General/AuthenticatePublisherAccount" -> {
                authenticateCalls++
                val json = JSONObject(body)
                when {
                    locked -> error("SSO_AuthenticateMaxAttemptsExceeded")
                    json.getString("accountName") != username ->
                        error("SSO_InternalError", "Cannot Authenticate by AccountName")
                    json.getString("password") != password -> error("AccountPasswordInvalid")
                    else -> reply(200, "\"$accountId\"")
                }
            }
            "General/LoginPublisherAccountById" -> {
                loginByIdCalls++
                val delay = delayNextLoginByIdMs.also { delayNextLoginByIdMs = 0 }
                if (delay > 0) Thread.sleep(delay)
                val json = JSONObject(body)
                when {
                    locked -> error("SSO_AuthenticateMaxAttemptsExceeded")
                    json.getString("accountId") != accountId || json.getString("password") != password ->
                        error("AccountPasswordInvalid")
                    else -> {
                        val session = UUID.randomUUID().toString()
                        sessions += session
                        reply(200, "\"$session\"")
                    }
                }
            }
            "Publisher/ReadPublisherLatestGlucoseValues" -> {
                readCalls++
                holdReads?.await()
                if (query["sessionId"] !in sessions) return error("SessionIdNotFound")
                if (garbleReads) return reply(200, "Service Unavailable")
                val minutes = query.getValue("minutes").toInt()
                val maxCount = query.getValue("maxCount").toInt()
                readMinutes += minutes
                // Counts back from its own clock, as Dexcom's server does.
                val now = clock()
                val array = JSONArray()
                entries.filter { it.timeMs <= now && it.timeMs > now - minutes * 60_000L }
                    .sortedByDescending { it.timeMs }.take(maxCount)
                    .forEach { e ->
                        array.put(JSONObject()
                            .put("WT", "Date(${e.timeMs})")
                            .put("ST", "Date(${e.timeMs})")
                            .put("DT", "Date(${e.timeMs}-0700)")
                            .put("Value", e.value)
                            .put("Trend", e.trend ?: JSONObject.NULL))
                    }
                malformed.forEach { array.put(it) }
                reply(200, array.toString())
            }
            else -> reply(404, "")
        }
    }

    private fun error(code: String, message: String = "made-up message") =
        reply(500, JSONObject().put("Code", code).put("Message", message).put("TypeName", "FaultException").toString())

    private fun reply(status: Int, text: String): NanoHTTPD.Response =
        NanoHTTPD.newFixedLengthResponse(
            NanoHTTPD.Response.Status.lookup(status) ?: NanoHTTPD.Response.Status.INTERNAL_ERROR,
            "application/json", text,
        ).apply { addHeader("Date", HTTP_DATE.format(java.util.Date(clock()))) }

    private companion object {
        val HTTP_DATE = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss 'GMT'", java.util.Locale.US)
            .apply { timeZone = java.util.TimeZone.getTimeZone("GMT") }
    }
}
