package com.jwoglom.controlx2.sync.tandemsource

import android.os.Build
import com.jwoglom.controlx2.BuildConfig
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.db.historylog.HistoryLogRepo
import com.jwoglom.controlx2.pump.PumpSession
import com.jwoglom.controlx2.sync.tandemsource.upload.TandemSourceUploadException
import com.jwoglom.controlx2.sync.tandemsource.upload.TandemSourceUploadSession
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadClient
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadHistory
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadProblem
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadPumpReads
import com.jwoglom.controlx2.sync.tandemsource.upload.UploaderApi
import com.jwoglom.controlx2.sync.tandemsource.upload.settings.PumpSettingsDetails
import com.jwoglom.controlx2.util.HistoryLogFetcher
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.HistoryLogRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.HistoryLogResponse
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.firstOrNull
import java.time.ZoneId

/**
 * CommService's side of the Tandem Source upload: the pump transport fed by CommService's
 * pump callbacks, and a factory for upload sessions against the connected pump and stored history.
 *
 * Every pump request the upload makes, its history fetches included, goes through one
 * [UploadPumpReads] and so through its allowlist.
 */
class TandemSourceUploadRuntime(
    private val historyLogRepo: HistoryLogRepo,
    private val pumpSession: () -> PumpSession?,
    private val pumpSid: () -> Int?,
    private val pumpSnCode: () -> Long = { 0L },
) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val transport = TandemSourcePumpTransport(pumpSession)
    private val reads = UploadPumpReads(transport)

    fun onPumpMessage(message: Message) = transport.onPumpMessage(message)

    fun onPumpError(error: TandemError) = transport.onPumpError(error)

    /** The pump's profiles and sleep schedules, read through the same read-only allowlist. */
    suspend fun readSettings(): String = PumpSettingsDetails.read(reads)

    fun newSession(api: UploaderApi): TandemSourceUploadSession {
        val sid = pumpSid() ?: throw TandemSourceUploadException("no pump paired", problem = UploadProblem.PUMP)
        val fetcher = HistoryLogFetcher(
            historyLogRepo = historyLogRepo,
            pumpSid = sid,
            commandSender = { start, count -> reads.read<HistoryLogResponse>(HistoryLogRequest(start, count)) },
            canRequest = { pumpSession()?.isActive == true },
        )
        return TandemSourceUploadSession(
            api = api,
            pump = reads,
            history = StoredHistory(historyLogRepo, sid, fetcher),
            client = UploadClient(Build.VERSION.RELEASE, BuildConfig.VERSION_NAME, ZoneId.systemDefault(), pumpSnCode()),
        )
    }

    fun close() {
        scope.cancel()
    }

    private class StoredHistory(
        private val repo: HistoryLogRepo,
        private val pumpSid: Int,
        private val fetcher: HistoryLogFetcher,
    ) : UploadHistory {
        override suspend fun stored(range: LongRange): List<HistoryLogItem> =
            repo.getRange(pumpSid, range.first, range.last).firstOrNull().orEmpty()

        override suspend fun fetch(range: LongRange) = fetcher.fetchRange(range.first, range.last)

        override suspend fun newestSeq(): Long? = repo.getLatest(pumpSid).firstOrNull()?.seqId

        override suspend fun latestOfTypesBefore(typeIds: List<Int>, seq: Long): Long? =
            repo.getLatestForTypesBefore(pumpSid, typeIds, seq).firstOrNull()?.seqId
    }

    companion object {
        /** The running CommService's runtime, for the debug-build dry-run trigger. */
        @Volatile
        var current: TandemSourceUploadRuntime? = null
    }
}
