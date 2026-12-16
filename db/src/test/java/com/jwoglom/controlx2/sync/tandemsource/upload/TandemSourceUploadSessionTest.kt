package com.jwoglom.controlx2.sync.tandemsource.upload

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BasalLimitSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMGlucoseAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMOORAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMRateAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQInfoV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LocalizationRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.RemindersRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMGlucoseAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMOORAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMRateAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LocalizationResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.RemindersResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.RemindersResponse.Reminder
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GlobalMaxBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpGlobalsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpVersionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.request.control.FillCannulaRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpVersionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.Inflater

/**
 * Drives [TandemSourceUploadSession] against an in-process fake of the Tandem Source uploader API,
 * a recording fake pump and in-memory history. Every id, serial, record and setting is manufactured.
 */
class TandemSourceUploadSessionTest {

    private val gson = Gson()

    // --- fake Tandem Source -------------------------------------------------------------------

    class Call(val method: String, val uri: String, val body: String?, val authorization: String?, val apiVersion: String? = null) {
        fun json(): JsonObject = JsonParser.parseString(body).asJsonObject
        override fun toString() = "$method $uri"
    }

    inner class FakeSource : NanoHTTPD("127.0.0.1", 0) {
        val calls = CopyOnWriteArrayList<Call>()
        var uploadExchanges: List<Exchange> = emptyList()
        val transceiveExchanges = ArrayDeque<List<Exchange>>()
        val statuses = ArrayDeque(listOf(UploadStatus(40, 0, ""), UploadStatus(100, 0, "")))

        val base get() = "http://127.0.0.1:$listeningPort"

        override fun serve(session: IHTTPSession): Response {
            val files = HashMap<String, String>()
            if (session.method == Method.POST) session.parseBody(files)
            calls.add(Call(session.method.name, session.uri, files["postData"], session.headers["authorization"], session.headers["api-version"]))
            val uri = session.uri
            return when {
                session.method == Method.GET && uri.startsWith("/api/uploader/identification/") -> json(
                    """{"device":{"serialNumber":"$SERIAL","modelNumber":"$MODEL","softwareType":"x",
                       "brandedSoftwareVersion":"x","assignmentId":"$ASSIGNMENT_ID"},
                       "pumper":{"id":"$PUMPER_ID","firstName":"Fixture","lastName":"Person","dateOfBirth":"2000-01-01",
                                 "caregiver":null,"isGuest":null,"belongsToClinic":false},
                       "lastUpload":{"lastUploadedAt":"2030-01-01T00:00:00Z","resetHandledAt":null,"lastUploadedEventIndex":1089}}"""
                )
                session.method == Method.POST && uri == "/api/uploader/upload" -> json(
                    gson.toJson(UploadResponse(uploadExchanges, JsonObject()))
                )
                session.method == Method.HEAD && uri == "/api/uploader/liveness" ->
                    newFixedLengthResponse(Response.Status.OK, "text/plain", "")
                session.method == Method.POST && uri == "/api/uploader/upload/transceive" -> json(
                    gson.toJson(TransceiveResponse(transceiveExchanges.removeFirstOrNull() ?: emptyList()))
                )
                session.method == Method.GET && uri.startsWith("/api/uploader/upload/status/") -> json(
                    gson.toJson(statuses.removeFirstOrNull() ?: UploadStatus(100, 0, ""))
                )
                else -> newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "not found")
            }
        }

        private fun json(body: String) = newFixedLengthResponse(Response.Status.OK, "application/json", body)

        fun only(method: String, prefix: String) = calls.filter { it.method == method && it.uri.startsWith(prefix) }
    }

    // --- fake pump: records every request it is handed ----------------------------------------

    private val version = PumpVersionResponse(105L, 106L, 7L, 8L, SERIAL.toLong(), PART.toLong(), "B", 2222L, "C", MODEL.toLong())

    inner class FakePump : PumpReadTransport {
        val requests = CopyOnWriteArrayList<Message>()

        override suspend fun send(request: Message): Message {
            requests += request
            return when (request) {
                is PumpVersionRequest -> version
                is TimeSinceResetRequest -> TimeSinceResetResponse(PUMP_TIME, PUMP_TIME - RESET_TIME)
                is HistoryLogStatusRequest -> HistoryLogStatusResponse(100, FIRST_SEQ, 1100)
                is PumpGlobalsRequest -> PumpGlobalsResponse(1, 1500, 7000, 0, 2, 0, 1, 2, 3, 0, 1, 2)
                is GlobalMaxBolusSettingsRequest -> GlobalMaxBolusSettingsResponse(15000, 10000)
                is ProfileStatusRequest -> ProfileStatusResponse(1, 3, -1, -1, -1, -1, -1, 0)
                is IDPSettingsRequest -> IDPSettingsResponse(3, "Weekday", 1, 300, 12000, true)
                is IDPSegmentRequest -> IDPSegmentResponse(3, 0, 0, 750, 8000L, 110, 40, 0x1F)
                is LocalizationRequest -> LocalizationResponse(1, 4, 2, 0xABCDL)
                is PumpSettingsRequest -> PumpSettingsResponse(25, 30, 1, 14, 1, 20, 0x0105)
                is RemindersRequest -> Reminder(60L, 480, 1200, 0x7F, 0, 0).let {
                    RemindersResponse(it, it, it, it, it, it, it, it, it, 70, 250, 3, 0)
                }
                is CGMGlucoseAlertSettingsRequest -> CGMGlucoseAlertSettingsResponse(220, 1, 60, 1, 75, 1, 30, 2)
                is CGMRateAlertSettingsRequest -> CGMRateAlertSettingsResponse(3, 1, 1, 2, 0, 2)
                is CGMOORAlertSettingsRequest -> CGMOORAlertSettingsResponse(25, 1, 1)
                is ControlIQInfoV2Request -> ControlIQInfoV2Response(true, 165, 1, 42, 0, 0, 0, 0, 0, 0, 0L, 0L)
                is ControlIQSleepScheduleRequest -> SleepSchedule(0, 0, 0, 0).let { ControlIQSleepScheduleResponse(it, it, it, it) }
                is BasalLimitSettingsRequest -> BasalLimitSettingsResponse(3500L, 3000L)
                else -> throw AssertionError("fake pump has no answer for ${request.javaClass.simpleName}")
            }
        }

        fun requestNames() = requests.map { it.javaClass.simpleName }
    }

    // --- fake stored history ------------------------------------------------------------------

    inner class FakeHistory(seqs: LongRange) : UploadHistory {
        val stored = sortedMapOf<Long, HistoryLogItem>().apply { seqs.forEach { put(it, record(it)) } }
        /** What the pump would deliver to ControlX2's fetcher. */
        var onPump: LongRange = LongRange.EMPTY
        val fetched = mutableListOf<LongRange>()

        override suspend fun stored(range: LongRange) = stored.subMap(range.first, range.last + 1).values.toList()

        override suspend fun fetch(range: LongRange) {
            fetched += range
            range.filter { it in onPump }.forEach { stored[it] = record(it) }
        }

        override suspend fun newestSeq() = stored.lastKey()

        override suspend fun latestOfTypesBefore(typeIds: List<Int>, seq: Long) =
            stored.headMap(seq).values.lastOrNull { it.typeId in typeIds }?.seqId
    }

    /** Even sequence numbers are basal deliveries (279), odd ones type 16. */
    private fun record(seq: Long): HistoryLogItem {
        val typeId = if (seq % 2 == 0L) 279 else 16
        val pumpTimeSec = PUMP_TIME - 10_000 + seq
        val raw = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN)
            .putShort(typeId.toShort()).putInt(pumpTimeSec.toInt()).putInt(seq.toInt()).array()
        return HistoryLogItem(seqId = seq, typeId = typeId, cargo = raw, pumpTimeSec = pumpTimeSec, pumpTime = LocalDateTime.of(2023, 1, 1, 0, 0))
    }

    // --- harness ------------------------------------------------------------------------------

    private lateinit var server: FakeSource
    private val pump = FakePump()
    private var elapsed = 0L

    @Before
    fun setUp() {
        server = FakeSource()
        server.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
    }

    @After
    fun tearDown() {
        server.stop()
    }

    private fun session(history: UploadHistory, api: UploaderApi = HttpUploaderApi(server.base) { BEARER }) =
        TandemSourceUploadSession(
            api = api,
            pump = UploadPumpReads(pump),
            history = history,
            client = UploadClient(osVersion = "99", appVersion = "0.0.0-fixture", zone = ZoneId.of("America/Denver"), pumpSnCode = 4321),
            wallClock = { Instant.parse("2030-01-02T03:04:05.678Z") },
            // The pump clock advances 2 s each time it is read.
            elapsedMillis = { elapsed.also { elapsed += 2_000 } },
            sleep = {},
            newUploadId = { UPLOAD_ID },
        )

    private fun historyRequest(start: Long, count: Int) = Exchange(
        152,
        Base64.getEncoder().encodeToString(
            ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putInt(start.toInt()).putInt(count).array()
        ),
        125,
        count,
    )

    private fun read(send: Int, receive: Int, cargo: ByteArray? = null) =
        Exchange(send, cargo?.let { Base64.getEncoder().encodeToString(it) }, receive, 1)

    private class Frame(val opcode: Int, val cargo: ByteArray, val timeSec: Long)

    /** Inflates `received` and splits it into frames, checking sync and checksum. */
    private fun frames(received: String): List<Frame> {
        val inflater = Inflater(true).apply { setInput(Base64.getDecoder().decode(received)) }
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (!inflater.finished()) out.write(buf, 0, inflater.inflate(buf))
        val bytes = out.toByteArray()
        val frames = mutableListOf<Frame>()
        var i = 0
        while (i < bytes.size) {
            assertEquals(0x55, bytes[i].toInt() and 0xFF)
            val n = bytes[i + 2].toInt() and 0xFF
            val t = i + 3 + n
            val time = (0 until 4).fold(0L) { acc, k -> (acc shl 8) or (bytes[t + k].toLong() and 0xFF) }
            val sum = (i + 1 until t + 4).sumOf { bytes[it].toInt() and 0xFF } and 0xFFFF
            assertEquals(sum, ((bytes[t + 4].toInt() and 0xFF) shl 8) or (bytes[t + 5].toInt() and 0xFF))
            frames += Frame(bytes[i + 1].toInt() and 0xFF, bytes.copyOfRange(i + 3, t), time)
            i = t + 6
        }
        return frames
    }

    private fun u32(b: ByteArray, at: Int) = (0 until 4).fold(0L) { acc, k -> acc or ((b[at + k].toLong() and 0xFF) shl (8 * k)) }

    private fun assertUploadFails(history: UploadHistory, messagePart: String): TandemSourceUploadException {
        try {
            runBlocking { session(history).run() }
        } catch (e: TandemSourceUploadException) {
            assertTrue("'${e.message}' should mention '$messagePart'", e.message!!.contains(messagePart))
            return e
        }
        fail("upload should have failed")
        throw AssertionError()
    }

    private val sessionStartReads = listOf("PumpVersionRequest", "TimeSinceResetRequest", "HistoryLogStatusRequest")

    // --- tests --------------------------------------------------------------------------------

    @Test
    fun happyPath_identificationUploadTransceiveStatus() = runBlocking {
        val history = FakeHistory(1050L..1100L)
        server.uploadExchanges = listOf(
            read(178, 179),
            read(175, 176, byteArrayOf(3)),
            read(175, 176, byteArrayOf(4)), // no profile at idp 4: rejected, as the pump does
            read(198, 199),
            historyRequest(1090, 11),
        )

        val outcome = session(history).run()

        assertEquals(UPLOAD_ID, outcome.uploadId)
        assertEquals(1, outcome.rounds)
        assertEquals(11, outcome.historyRecords)
        assertEquals(
            listOf(
                "GET /api/uploader/identification/$SERIAL/$MODEL/$PART",
                "POST /api/uploader/upload",
                "HEAD /api/uploader/liveness",
                "POST /api/uploader/upload/transceive",
                "GET /api/uploader/upload/status/$SERIAL/$MODEL/$UPLOAD_ID",
                "GET /api/uploader/upload/status/$SERIAL/$MODEL/$UPLOAD_ID",
            ),
            server.calls.map { it.toString() },
        )
        assertTrue(server.calls.all { it.authorization == "Bearer $BEARER" })
        assertEquals(listOf("2"), server.calls.mapNotNull { it.apiVersion })
        assertEquals("2", server.calls.single { it.method == "POST" && it.uri == "/api/uploader/upload" }.apiVersion)

        val upload = server.calls.single { it.method == "POST" && it.uri == "/api/uploader/upload" }.json()
        assertEquals(UPLOAD_ID, upload["uploadId"].asString)
        assertEquals(ASSIGNMENT_ID, upload["assignmentId"].asString)
        assertEquals(PUMPER_ID, upload["pumperId"].asString)
        assertEquals(FIRST_SEQ, upload["firstPumpEvent"].asLong)
        assertEquals(1100L, upload["lastPumpEvent"].asLong)
        assertEquals(SERIAL, upload["serialNumber"].asString)
        assertEquals(MODEL, upload["modelNumber"].asString)
        val info = upload["pumpVersionInfo"].asJsonObject
        assertEquals(version.armSwVer.toString().padEnd(16, '\u0000'), info["armSwVersion"].asString)
        assertEquals(version.mspSwVer.toString().padEnd(16, '\u0000'), info["mspSwVersion"].asString)
        assertEquals(version.configABits, info["shouldBeBits"].asLong)
        assertEquals(version.configBBits, info["shouldNotBeBits"].asLong)
        assertEquals(SERIAL, info["pumpSN"].asString)
        assertEquals(PART.toLong(), info["pumpPartNumber"].asLong)
        assertEquals(version.pumpRev.padEnd(8, '\u0000'), info["pumpRev"].asString)
        assertEquals(version.pcbaSN, info["pcbaSN"].asLong)
        assertEquals(version.pcbaRev.padEnd(8, '\u0000'), info["pcbaRev"].asString)
        assertEquals(4321L, info["pumpSnCode"].asLong)
        assertEquals(PUMP_TIME, info["timestamp"].asLong)
        assertEquals(MODEL, info["modelNumber"].asString)
        TandemSourceUploadSession.PUMP_VERSION_INFO_NO_SOURCE.forEach { assertEquals(it, 0L, info[it].asLong) }
        assertEquals(15, info.size())

        val transceive = server.only("POST", "/api/uploader/upload/transceive").single().json()
        assertEquals(UPLOAD_ID, transceive["uploadId"].asString)
        assertEquals("Android", transceive["clientOs"].asString)
        assertEquals("99", transceive["clientOsVersion"].asString)
        assertEquals("ControlX2", transceive["clientBrowser"].asString)
        assertEquals("0.0.0-fixture", transceive["clientBrowserVersion"].asString)
        assertEquals("2030-01-02T03:04:05.678Z", transceive["browserTimeUtc"].asString)
        assertEquals("2030-01-01T20:04:05-07:00", transceive["clientDateTimeWithOffSet"].asString)
        val usb = transceive["usbPumpConnection"].asJsonObject
        assertEquals(SERIAL, usb["serialNumber"].asString)
        assertEquals(MODEL, usb["modelNumber"].asString)
        assertEquals("22336", usb["productId"].asString)
        assertEquals("1155", usb["vendorId"].asString)
        val pumpDateTime = LocalDateTime.parse(transceive["pumpDateTime"].asString)
        val pumpSeconds = ChronoUnit.SECONDS.between(LocalDateTime.of(2008, 1, 1, 0, 0), pumpDateTime)
        assertTrue("pump clock $pumpSeconds runs from $PUMP_TIME", pumpSeconds in PUMP_TIME + 1..PUMP_TIME + 120)

        val frames = frames(transceive["received"].asString)
        assertEquals(listOf(179, 176, 123, 123) + List(11) { 125 }, frames.map { it.opcode })
        assertEquals(13, frames[0].cargo.size)
        assertEquals(PUMP_TIME + 2, frames[0].timeSec) // pump time plus the elapsed 2 s
        assertTrue(frames.zipWithNext().all { (a, b) -> b.timeSec > a.timeSec })
        assertEquals(233, frames[1].cargo.size)
        assertEquals(3, frames[1].cargo[0].toInt())
        assertEquals(listOf(175, 0), frames[2].cargo.map { it.toInt() and 0xFF })
        assertEquals(listOf(198, 0), frames[3].cargo.map { it.toInt() and 0xFF })
        val records = frames.drop(4)
        assertEquals((1090L..1100L).toList(), records.map { u32(it.cargo, 12) })
        assertEquals((1090L..1100L).map { it - FIRST_SEQ }, records.map { u32(it.cargo, 0) })
        // The first record's earlier-sequence pointer is the latest stored 279 before the batch.
        assertEquals(1088L, u32(records[0].cargo, 16))

        assertEquals(
            sessionStartReads + listOf("PumpGlobalsRequest", "ProfileStatusRequest", "IDPSettingsRequest", "IDPSegmentRequest"),
            pump.requestNames(),
        )
        assertTrue(history.fetched.isEmpty())
    }

    @Test
    fun unknownOpcode_getsNotSupported_andNoPumpRequest() = runBlocking {
        // 200 is no uploader opcode; 124 is Bluetooth FactoryResetBRequest's number (R2).
        server.uploadExchanges = listOf(read(200, 201), read(124, 125, byteArrayOf(1, 2)))

        session(FakeHistory(1050L..1100L)).run()

        val transceive = server.only("POST", "/api/uploader/upload/transceive").single().json()
        val frames = frames(transceive["received"].asString)
        assertEquals(listOf(123, 123), frames.map { it.opcode })
        assertEquals(listOf(200, 0), frames[0].cargo.map { it.toInt() and 0xFF })
        assertEquals(listOf(124, 0), frames[1].cargo.map { it.toInt() and 0xFF })
        assertEquals(sessionStartReads, pump.requestNames())
    }

    @Test
    fun historyRequest_isAnsweredFromStorage_neverSentToThePump() = runBlocking {
        server.uploadExchanges = listOf(historyRequest(1095, 3))

        session(FakeHistory(1050L..1100L)).run()

        assertEquals(sessionStartReads, pump.requestNames())
    }

    @Test
    fun pumpReads_refuseAnythingOffTheAllowlist() = runBlocking {
        try {
            UploadPumpReads(pump).read<Message>(FillCannulaRequest(100))
            fail("FillCannulaRequest must be refused")
        } catch (e: IllegalArgumentException) {
        }
        assertTrue(pump.requests.isEmpty())
    }

    @Test
    fun pumpReads_retryOnceAfterAFailedRead() = runBlocking {
        var calls = 0
        val flaky = PumpReadTransport {
            calls++
            if (calls == 1) throw PumpReadException("link dropped")
            TimeSinceResetResponse(PUMP_TIME, 1_000L)
        }
        val response = UploadPumpReads(flaky, retryDelayMs = 0).read<TimeSinceResetResponse>(TimeSinceResetRequest())
        assertEquals(PUMP_TIME, response.currentTime)
        assertEquals(2, calls)
    }

    @Test
    fun pumpReads_giveUpAfterTheRetry() = runBlocking {
        var calls = 0
        val dead = PumpReadTransport { calls++; throw PumpReadException("link dropped") }
        try {
            UploadPumpReads(dead, retryDelayMs = 0).read<TimeSinceResetResponse>(TimeSinceResetRequest())
            fail("a read that fails twice must fail the upload")
        } catch (e: PumpReadException) {
        }
        assertEquals(2, calls)
    }

    @Test
    fun missingHistory_isFetchedThenSent() = runBlocking {
        val history = FakeHistory(1050L..1092L).apply { onPump = 1001L..1100L }
        server.uploadExchanges = listOf(historyRequest(1090, 11))

        val outcome = session(history).run()

        assertEquals(listOf(1090L..1100L), history.fetched)
        assertEquals(11, outcome.historyRecords)
    }

    @Test
    fun missingHistory_thatCannotBeFetched_failsBeforeSending() {
        // 1095 is not stored and the fetcher cannot get it either.
        val history = FakeHistory(1050L..1100L).apply { stored.remove(1095L) }
        server.uploadExchanges = listOf(historyRequest(1090, 11))

        assertUploadFails(history, "incomplete")

        assertEquals(listOf(1090L..1100L), history.fetched)
        assertTrue(server.only("POST", "/api/uploader/upload/transceive").isEmpty())
        assertTrue(server.only("GET", "/api/uploader/upload/status").isEmpty())
    }

    @Test
    fun multiRoundTransceive_loopsUntilExchangesAreEmpty() = runBlocking {
        server.uploadExchanges = listOf(read(178, 179))
        server.transceiveExchanges.add(listOf(read(245, 246)))
        server.transceiveExchanges.add(emptyList())

        val outcome = session(FakeHistory(1050L..1100L)).run()

        assertEquals(2, outcome.rounds)
        val rounds = server.only("POST", "/api/uploader/upload/transceive").map { frames(it.json()["received"].asString) }
        assertEquals(listOf(listOf(179), listOf(246)), rounds.map { r -> r.map { it.opcode } })
        assertEquals(1, server.only("HEAD", "/api/uploader/liveness").size)
    }

    @Test
    fun statusErrorCode_surfacesAsAnError() {
        server.uploadExchanges = listOf(read(178, 179))
        server.statuses.clear()
        server.statuses.add(UploadStatus(60, 0, "FIXTURE_ERROR"))

        assertUploadFails(FakeHistory(1050L..1100L), "FIXTURE_ERROR")
    }

    @Test
    fun dryRun_answersTheTwentyExchangeScript_withNoServer() = runBlocking {
        val history = FakeHistory(1001L..1100L)
        val api = DryRunUploaderApi(historyRecords = 10)

        session(history, api).run()

        assertTrue(server.calls.isEmpty())
        val upload = JsonParser.parseString(api.uploadBody).asJsonObject
        assertEquals(UPLOAD_ID, upload["uploadId"].asString)
        val transceive = JsonParser.parseString(api.transceiveBodies.single()).asJsonObject
        val frames = frames(transceive["received"].asString)
        // probe (1 record) + 18 settings replies + the newest 10 records
        assertEquals(1 + 18 + 10, frames.size)
        assertEquals(FIRST_SEQ + 1, u32(frames[0].cargo, 12)) // log index 1, as in the recorded script
        assertEquals((1091L..1100L).toList(), frames.takeLast(10).map { u32(it.cargo, 12) })
        assertFalse(pump.requests.any { it.javaClass !in UPLOAD_PUMP_READS })
    }

    private companion object {
        const val SERIAL = "11111111"
        const val MODEL = "4"
        const val PART = "1000001"
        const val BEARER = "fixture-bearer-token"
        const val UPLOAD_ID = "00000000-0000-4000-8000-0000000000aa"
        const val ASSIGNMENT_ID = "00000000-0000-4000-8000-0000000000bb"
        const val PUMPER_ID = "00000000-0000-4000-8000-0000000000cc"
        const val PUMP_TIME = 500_000_000L
        const val RESET_TIME = 490_000_000L
        const val FIRST_SEQ = 1001L
    }
}
