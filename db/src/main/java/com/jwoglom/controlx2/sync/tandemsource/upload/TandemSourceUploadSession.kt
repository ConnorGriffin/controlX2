package com.jwoglom.controlx2.sync.tandemsource.upload

import com.jwoglom.controlx2.sync.tandemsource.upload.records.UsbFrame
import com.jwoglom.controlx2.sync.tandemsource.upload.records.UsbHistoryRecords
import com.jwoglom.controlx2.sync.tandemsource.upload.settings.UsbSettingsReplies
import com.jwoglom.controlx2.sync.tandemsource.upload.settings.UsbSettingsReply
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BasalLimitSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMGlucoseAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMOORAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMRateAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQInfoV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GlobalMaxBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LocalizationRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpGlobalsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpVersionRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.RemindersRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.TimeSinceResetRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpVersionResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.TimeSinceResetResponse
import kotlinx.coroutines.delay
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Base64
import java.util.UUID

/** The phone and app doing the upload, for the transceive call's free-text client fields. */
/**
 * @param pumpSnCode `pumpVersionInfo.pumpSnCode`. No Bluetooth read gives it; it is taken once from
 * the owner's own recorded web upload (theory: fixed per pump). 0 when unset.
 */
class UploadClient(val osVersion: String, val appVersion: String, val zone: ZoneId, val pumpSnCode: Long = 0)

class UploadOutcome(val uploadId: String, val rounds: Int, val historyRecords: Int)

/**
 * One Tandem Source upload of the pump's history and settings, in the web USB uploader's shape
 * (tandem-upload-discovery `docs/uploader-request-shapes.md`, ledger U8 and U9):
 *  1. identification, from [PumpVersionResponse]
 *  2. upload: the metadata; the cloud answers with a script of USB exchanges
 *  3. liveness
 *  4. transceive with the replies, again while the cloud sends more exchanges
 *  5. status, polled until progress 100 or an error code
 *
 * Every script item is answered here, never relayed to the pump: its USB opcodes are not pumpX2
 * Bluetooth opcodes (USB 152 is Bluetooth FillCannulaRequest). History comes from ControlX2's
 * stored records, settings from [UsbSettingsReplies] built on read-only pump reads, and anything
 * else gets the opcode-123 "not supported" reply. The pump is reached only through [pump].
 *
 * [run] throws [TandemSourceUploadException] when the cloud answers unexpectedly or the history
 * it asks for is not stored and cannot be fetched, and [PumpReadException] when a pump read fails.
 */
class TandemSourceUploadSession(
    private val api: UploaderApi,
    private val pump: UploadPumpReads,
    private val history: UploadHistory,
    private val client: UploadClient,
    private val wallClock: () -> Instant = Instant::now,
    private val elapsedMillis: () -> Long = { System.nanoTime() / 1_000_000 },
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val newUploadId: () -> String = { UUID.randomUUID().toString() },
) {
    suspend fun run(): UploadOutcome {
        val version = pump.read<PumpVersionResponse>(PumpVersionRequest())
        val reset = pump.read<TimeSinceResetResponse>(TimeSinceResetRequest())
        val clock = PumpClock(reset.currentTime, elapsedMillis())
        val logStatus = pump.read<HistoryLogStatusResponse>(HistoryLogStatusRequest())

        val serial = version.serialNum.toString()
        val model = version.modelNum.toString()
        val identification = api.identification(serial, model, version.partNum.toString())
        val assignmentId = identification.device?.assignmentId
            ?: throw TandemSourceUploadException("identification has no device.assignmentId")
        val pumperId = identification.pumper?.id
            ?: throw TandemSourceUploadException("identification has no pumper.id")
        Timber.i("TandemSourceUpload: cloud has events through ${identification.lastUpload?.lastUploadedEventIndex}")

        val lastPumpEvent = history.newestSeq()
            ?: throw TandemSourceUploadException("no stored pump history to upload", problem = UploadProblem.PUMP)
        val firstPumpEvent = firstPumpEvent(logStatus)
        val uploadId = newUploadId()
        val upload = api.upload(
            UploadRequest(
                uploadId = uploadId,
                assignmentId = assignmentId,
                pumperId = pumperId,
                firstPumpEvent = firstPumpEvent,
                lastPumpEvent = lastPumpEvent,
                serialNumber = serial,
                modelNumber = model,
                pumpVersionInfo = pumpVersionInfo(version, versionReadAt = reset.currentTime, pumpSnCode = client.pumpSnCode),
            )
        )

        val answers = ScriptAnswers(firstPumpEvent, reset.currentTime - reset.pumpTimeSecondsSinceReset, clock)
        var exchanges = upload.exchanges.orEmpty()
        var rounds = 0
        if (exchanges.isNotEmpty()) api.liveness()
        while (exchanges.isNotEmpty()) {
            if (++rounds > MAX_ROUNDS) throw TandemSourceUploadException("script still running after $MAX_ROUNDS rounds")
            val frames = exchanges.flatMap { answers.answer(it) }
            Timber.i("TandemSourceUpload: round $rounds, ${exchanges.size} exchanges, ${frames.size} reply frames")
            exchanges = api.transceive(transceiveRequest(uploadId, UsbFrame.received(frames), serial, model, clock))
                .exchanges.orEmpty()
        }

        awaitProcessed(serial, model, uploadId)
        return UploadOutcome(uploadId, rounds, answers.historyRecords)
    }

    private fun transceiveRequest(uploadId: String, received: String, serial: String, model: String, clock: PumpClock): TransceiveRequest {
        val now = wallClock()
        return TransceiveRequest(
            uploadId = uploadId,
            received = received,
            usbPumpConnection = UsbPumpConnection(USB_PRODUCT_ID, USB_VENDOR_ID, serial, model),
            clientOs = CLIENT_OS,
            clientOsVersion = client.osVersion,
            clientBrowser = CLIENT_BROWSER,
            clientBrowserVersion = client.appVersion,
            browserTimeUtc = UTC_FORMAT.format(now),
            pumpDateTime = PUMP_LOCAL_FORMAT.format(PUMP_EPOCH.plus(clock.nowMillis(), ChronoUnit.MILLIS)),
            clientDateTimeWithOffSet = OFFSET_FORMAT.format(now.atZone(client.zone)),
        )
    }

    private suspend fun awaitProcessed(serial: String, model: String, uploadId: String) {
        repeat(MAX_STATUS_POLLS) {
            val status = api.status(serial, model, uploadId)
            status.errorCode?.takeIf { it.isNotEmpty() }?.let {
                throw TandemSourceUploadException("Tandem Source reported error $it for upload $uploadId", problem = UploadProblem.REFUSED)
            }
            if ((status.progress ?: 0) >= 100) return
            sleep((status.pollIntervalSeconds ?: DEFAULT_POLL_SECONDS).coerceIn(1, MAX_POLL_SECONDS) * 1000L)
        }
        throw TandemSourceUploadException("upload $uploadId not processed after $MAX_STATUS_POLLS status checks")
    }

    /** The pump's clock: its time at [atElapsedMillis], advanced by elapsed time since. */
    private inner class PumpClock(private val pumpTimeSec: Long, private val atElapsedMillis: Long) {
        fun nowMillis(): Long = pumpTimeSec * 1000 + (elapsedMillis() - atElapsedMillis)
        fun nowSec(): Long = nowMillis() / 1000
    }

    /** Answers script items for one upload, reading each pump setting at most once. */
    private inner class ScriptAnswers(
        private val firstPumpEvent: Long,
        private val pumpResetTimeSec: Long,
        private val clock: PumpClock,
    ) {
        var historyRecords = 0
            private set
        private val reads = HashMap<String, Message>()

        suspend fun answer(item: Exchange): List<ByteArray> {
            val opcode = item.sendMessageType ?: throw TandemSourceUploadException("script item has no sendMessageType")
            if (opcode !in 0..0xFF) throw TandemSourceUploadException("script opcode $opcode does not fit a USB frame")
            val cargo = try {
                item.sendCargo?.let { Base64.getDecoder().decode(it) } ?: ByteArray(0)
            } catch (e: IllegalArgumentException) {
                throw TandemSourceUploadException("script cargo for opcode $opcode is not base64")
            }
            if (opcode == HISTORY_REQUEST) return historyFrames(cargo, item.receiveCount)

            if ((item.receiveCount ?: 1) != 1) {
                throw TandemSourceUploadException("script expects ${item.receiveCount} replies to opcode $opcode")
            }
            val reply = settingsReply(opcode, cargo)
            return listOf(UsbFrame.encode(reply.opcode, reply.cargo, clock.nowSec()))
        }

        /** 152: cargo is start sequence (u32 LE) and count (u32 LE); one opcode-125 frame per record. */
        private suspend fun historyFrames(cargo: ByteArray, receiveCount: Int?): List<ByteArray> {
            if (cargo.size != 8) throw TandemSourceUploadException("history request cargo is ${cargo.size} bytes, not 8")
            val start = u32(cargo, 0)
            val count = u32(cargo, 4)
            if (receiveCount != null && receiveCount.toLong() != count) {
                throw TandemSourceUploadException("history request for $count records expects $receiveCount replies")
            }
            if (count > MAX_HISTORY_RECORDS) throw TandemSourceUploadException("history request for $count records")
            if (count == 0L) return emptyList()

            val range = start until start + count
            var records = history.stored(range)
            if (records.map { it.seqId } != range.toList()) {
                Timber.i("TandemSourceUpload: fetching history ${range.first}..${range.last} (${records.size} of $count stored)")
                history.fetch(range)
                records = history.stored(range)
            }
            if (records.map { it.seqId } != range.toList()) {
                // Sending a gap would leave the cloud's history permanently missing those records.
                throw TandemSourceUploadException(
                    "pump history ${range.first}..${range.last} incomplete: ${records.size} of $count records stored",
                    problem = UploadProblem.PUMP,
                )
            }
            // Unverified: with no stored 279/81 record before the batch, point at the record before it.
            val earlier = history.latestOfTypesBefore(UsbHistoryRecords.EARLIER_SEQUENCE_TYPE_IDS, start) ?: (start - 1)
            historyRecords += records.size
            return UsbHistoryRecords.encode(records, firstPumpEvent, pumpResetTimeSec, earlier, clock::nowSec).frames
        }

        private suspend fun settingsReply(opcode: Int, cargo: ByteArray): UsbSettingsReply = when (opcode) {
            178 -> UsbSettingsReplies.pumpGlobals(read(PumpGlobalsRequest()))
            247 -> UsbSettingsReplies.localization(read(LocalizationRequest()))
            181 -> UsbSettingsReplies.pumpSettings(read(PumpSettingsRequest()))
            170 -> profileStatus().let { UsbSettingsReplies.activeProfile(it, activeSegment(it)) }
            184 -> UsbSettingsReplies.reminders(read(RemindersRequest()))
            198 -> UsbSettingsReplies.reply199()
            212 -> UsbSettingsReplies.cgmSettings(
                read(CGMGlucoseAlertSettingsRequest()),
                read(CGMRateAlertSettingsRequest()),
                read(CGMOORAlertSettingsRequest()),
            )
            230 -> UsbSettingsReplies.controlIq(read(ControlIQInfoV2Request()), read(ControlIQSleepScheduleRequest()))
            173 -> UsbSettingsReplies.profileSlots(profileStatus())
            175 -> profile(cargo)
            227 -> UsbSettingsReplies.reply228()
            243 -> UsbSettingsReplies.basalLimit(read(BasalLimitSettingsRequest()))
            245 -> UsbSettingsReplies.maxBolus(read(GlobalMaxBolusSettingsRequest()))
            else -> UsbSettingsReplies.notSupported(opcode)
        }

        private suspend fun profileStatus(): ProfileStatusResponse = read(ProfileStatusRequest())

        /** The active profile is in slot 0, as [UsbSettingsReplies.activeProfile] reads it. */
        private suspend fun activeSegment(status: ProfileStatusResponse): IDPSegmentResponse? =
            if (status.numberOfProfiles == 0) null
            else read(IDPSegmentRequest(status.idpSlot0Id, status.activeSegmentIndex))

        /** 175 [idp] → 176. An idp the pump holds no profile for is rejected, as the pump does. */
        private suspend fun profile(cargo: ByteArray): UsbSettingsReply {
            if (cargo.size != 1) return UsbSettingsReplies.notSupported(175)
            val idp = cargo[0].toInt() and 0xFF
            if (idp !in profileStatus().idpSlotIds.filter { it in 0 until EMPTY_SLOT }) return UsbSettingsReplies.notSupported(175)
            val settings = read<IDPSettingsResponse>(IDPSettingsRequest(idp))
            val count = settings.numberOfProfileSegments
            val segments = if (count in 0..MAX_PROFILE_SEGMENTS) {
                (0 until count).map { read<IDPSegmentResponse>(IDPSegmentRequest(idp, it)) }
            } else {
                emptyList() // UsbSettingsReplies.profile rejects the count
            }
            return UsbSettingsReplies.profile(idp, settings, segments)
        }

        private suspend inline fun <reified T : Message> read(request: Message): T {
            val key = request.javaClass.name + request.cargo.joinToString("") { "%02x".format(it) }
            return reads.getOrPut(key) { pump.read<T>(request) } as T
        }

        private fun u32(b: ByteArray, at: Int): Long =
            (0 until 4).fold(0L) { acc, i -> acc or ((b[at + i].toLong() and 0xFF) shl (8 * i)) }
    }

    companion object {
        /** The USB uploader's history request opcode. Answered from stored records, never sent to the pump. */
        const val HISTORY_REQUEST = 152

        const val CLIENT_OS = "Android"
        const val CLIENT_BROWSER = "ControlX2"

        /**
         * `usbPumpConnection.productId` / `vendorId`: the decimal USB ids the web uploader reports for
         * the pump (0x5740 / 0x0483, STMicroelectronics' virtual COM port), sent as recorded so the
         * upload matches the first-party uploader. Whether the cloud checks them is open.
         */
        const val USB_PRODUCT_ID = "22336"
        const val USB_VENDOR_ID = "1155"

        /**
         * `pumpVersionInfo` fields with no source in [PumpVersionResponse]; each is sent as 0. Which
         * ones the cloud checks is open (uploader-request-shapes.md).
         */
        val PUMP_VERSION_INFO_NO_SOURCE = listOf("swMasksCRC", "swFontsCRC", "swRasterCRC")
        private const val NO_SOURCE = 0L

        private const val MAX_ROUNDS = 20
        private const val MAX_STATUS_POLLS = 120
        private const val DEFAULT_POLL_SECONDS = 5
        private const val MAX_POLL_SECONDS = 60
        private const val MAX_HISTORY_RECORDS = 100_000L
        private const val MAX_PROFILE_SEGMENTS = 16
        private const val EMPTY_SLOT = 0xFF

        private val PUMP_EPOCH: LocalDateTime = LocalDateTime.of(2008, 1, 1, 0, 0)
        private val UTC_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)
        private val PUMP_LOCAL_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS")
        private val OFFSET_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxxx")

        /**
         * `firstPumpEvent` is the pump's first retained sequence number: a dry run against the owner's
         * recorded web upload matched every record's log index only with this value, not one below.
         */
        fun firstPumpEvent(status: HistoryLogStatusResponse): Long = status.firstSequenceNum

        /**
         * Fields map one to one (uploader-request-shapes.md, section 2), checked against the owner's
         * recorded web upload. The web uploader NUL-pads the version strings to 16 characters and the
         * revisions to 8, and `timestamp` is the pump clock when the version was read.
         */
        fun pumpVersionInfo(version: PumpVersionResponse, versionReadAt: Long, pumpSnCode: Long) = PumpVersionInfo(
            armSwVersion = nulPad(version.armSwVer.toString(), 16),
            mspSwVersion = nulPad(version.mspSwVer.toString(), 16),
            shouldBeBits = version.configABits,
            shouldNotBeBits = version.configBBits,
            swMasksCRC = NO_SOURCE,
            swFontsCRC = NO_SOURCE,
            swRasterCRC = NO_SOURCE,
            pumpSN = version.serialNum.toString(),
            pumpPartNumber = version.partNum,
            pumpRev = nulPad(version.pumpRev, 8),
            pcbaSN = version.pcbaSN,
            pcbaRev = nulPad(version.pcbaRev, 8),
            pumpSnCode = pumpSnCode,
            modelNumber = version.modelNum.toString(),
            timestamp = versionReadAt,
        )

        private fun nulPad(s: String, length: Int) = s.trimEnd('\u0000').padEnd(length, '\u0000')
    }
}
