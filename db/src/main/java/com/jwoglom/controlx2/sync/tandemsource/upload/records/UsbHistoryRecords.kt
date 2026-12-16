package com.jwoglom.controlx2.sync.tandemsource.upload.records

import com.jwoglom.controlx2.db.historylog.HistoryLogItem

/** The opcode-125 frames for a batch of history records and the `received` string that carries them. */
class UsbHistoryUpload(val frames: List<ByteArray>, val received: String)

/**
 * Rebuilds the USB uploader's opcode-125 history replies from stored Bluetooth history records.
 *
 * The 36-byte USB cargo is the 26-byte Bluetooth record with a 6-byte prefix and a 4-byte field
 * inserted before the body, all little-endian:
 *  - 0: u32 log index, sequence number − firstPumpEvent
 *  - 4: u16 whole hours since the pump's last reset
 *  - 6: record bytes 0–9 (u16 type id, u32 pump time, u32 sequence number)
 *  - 16: u32 sequence number of an earlier record, see [latestBasalOr81Before]
 *  - 20: record bytes 10–25 (the 16-byte body)
 */
object UsbHistoryRecords {
    const val HISTORY_OPCODE = 125
    const val RECORD_SIZE = 26
    const val CARGO_SIZE = 36

    /** Record types the earlier-sequence field @16 points at: basal delivery (279) and type 81. */
    val EARLIER_SEQUENCE_TYPE_IDS = listOf(279, 81)

    /**
     * @param records stored records in strictly ascending sequence order
     * @param firstPumpEvent the base of the pump's retained log; log index = sequence − this
     * @param pumpResetTimeSec pump time of the last reset, TimeSinceResetResponse.currentTime −
     *   pumpTimeSinceReset, seconds since 2008-01-01
     * @param earlierSequenceBeforeBatch sequence number of the latest 279 or 81 record before this
     *   batch, used until the batch holds one of its own
     * @param frameTimeSec pump time each frame is stamped with, called once per frame in order
     */
    fun encode(
        records: List<HistoryLogItem>,
        firstPumpEvent: Long,
        pumpResetTimeSec: Long,
        earlierSequenceBeforeBatch: Long,
        frameTimeSec: () -> Long,
    ): UsbHistoryUpload {
        records.zipWithNext().forEach { (a, b) ->
            require(b.seqId > a.seqId) { "records out of order: ${a.seqId} then ${b.seqId}" }
        }
        val earlier = latestBasalOr81Before(records, earlierSequenceBeforeBatch)
        val frames = records.mapIndexed { i, record ->
            UsbFrame.encode(
                HISTORY_OPCODE,
                cargo(record, firstPumpEvent, pumpResetTimeSec, earlier[i]),
                frameTimeSec(),
            )
        }
        return UsbHistoryUpload(frames, UsbFrame.received(frames))
    }

    private fun cargo(
        record: HistoryLogItem,
        firstPumpEvent: Long,
        pumpResetTimeSec: Long,
        earlierSequence: Long,
    ): ByteArray {
        val raw = record.cargo
        require(raw.size == RECORD_SIZE) { "record ${record.seqId} is ${raw.size} bytes, not $RECORD_SIZE" }
        val out = ByteArray(CARGO_SIZE)
        putLE(out, 0, record.seqId - firstPumpEvent, 4)
        // An hour boundary still counts as the earlier hour: in the owner's recorded upload the one
        // record exactly on a boundary was one below plain floor (tandem-upload-discovery ledger R5).
        putLE(out, 4, Math.floorDiv(record.pumpTimeSec - pumpResetTimeSec - 1, 3600L), 2)
        raw.copyInto(out, 6, 0, 10)
        putLE(out, 16, earlierSequence, 4)
        raw.copyInto(out, 20, 10, RECORD_SIZE)
        return out
    }

    /**
     * The earlier-sequence field @16 for each record: the sequence number of the most recent
     * strictly earlier basal delivery (279) or type-81 record, or [beforeBatch] when the batch has
     * none yet.
     *
     * This matches Tandem's own uploads in about 85% of records (findings ledger A7). The other 15%
     * follow no known rule, so this is a best-known approximation, kept in one place to change.
     */
    private fun latestBasalOr81Before(records: List<HistoryLogItem>, beforeBatch: Long): List<Long> {
        var latest = beforeBatch
        return records.map { record ->
            val pointer = latest
            if (record.typeId in EARLIER_SEQUENCE_TYPE_IDS) latest = record.seqId
            pointer
        }
    }

    private fun putLE(out: ByteArray, offset: Int, value: Long, size: Int) {
        for (i in 0 until size) out[offset + i] = (value ushr (8 * i)).toByte()
    }
}
