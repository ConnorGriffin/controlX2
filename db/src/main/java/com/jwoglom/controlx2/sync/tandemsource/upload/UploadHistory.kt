package com.jwoglom.controlx2.sync.tandemsource.upload

import com.jwoglom.controlx2.db.historylog.HistoryLogItem

/** ControlX2's stored pump history for one pump, as the upload session needs it. */
interface UploadHistory {
    /** Stored records with sequence numbers in [range], ascending. May have gaps. */
    suspend fun stored(range: LongRange): List<HistoryLogItem>

    /**
     * Fetch [range] from the pump with ControlX2's history fetcher and store it. Returns when the
     * fetcher is done or gives up; the caller checks [stored] again.
     */
    suspend fun fetch(range: LongRange)

    /** The newest stored sequence number, or null with nothing stored. */
    suspend fun newestSeq(): Long?

    /** Sequence number of the latest stored record of one of [typeIds] before [seq], or null. */
    suspend fun latestOfTypesBefore(typeIds: List<Int>, seq: Long): Long?
}
