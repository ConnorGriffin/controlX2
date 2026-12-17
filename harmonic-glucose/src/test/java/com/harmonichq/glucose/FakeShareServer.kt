package com.harmonichq.glucose

import fi.iki.elonen.NanoHTTPD
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A stand-in for Dexcom Share on this machine, shaped like the requests and
 * answers in docs/dexcom-source.md. Every account and reading is made up.
 */
class FakeShareServer(private var port: Int = 0) {
    data class Entry(val timeMs: Long, val value: Int, val trend: Any? = "Flat")

    val username = "made-up-user@example.com"
    val password = "made-up-password"
    val accountId = "11111111-2222-3333-4444-555555555555"

    /** Readings Share holds, any order. */
    val entries = mutableListOf<Entry>()
    val sessions = mutableSetOf<String>()

    var authenticateCalls = 0
    var loginByIdCalls = 0
    var readCalls = 0
    val readMinutes = mutableListOf<Int>()

    /** Answer every request with HTTP 500 and no code. */
    var failAll = false
    /** Answer reads with text that is not JSON. */
    var garbleReads = false
    /** Refuse sign-ins as Dexcom does after too many tries. */
    var locked = false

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
                if (query["sessionId"] !in sessions) return error("SessionIdNotFound")
                if (garbleReads) return reply(200, "Service Unavailable")
                val minutes = query.getValue("minutes").toInt()
                val maxCount = query.getValue("maxCount").toInt()
                readMinutes += minutes
                val newest = entries.maxOfOrNull { it.timeMs } ?: 0
                val array = JSONArray()
                entries.filter { it.timeMs > newest - minutes * 60_000L }
                    .sortedByDescending { it.timeMs }.take(maxCount)
                    .forEach { e ->
                        array.put(JSONObject()
                            .put("WT", "Date(${e.timeMs})")
                            .put("ST", "Date(${e.timeMs})")
                            .put("DT", "Date(${e.timeMs}-0700)")
                            .put("Value", e.value)
                            .put("Trend", e.trend ?: JSONObject.NULL))
                    }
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
        )
}
