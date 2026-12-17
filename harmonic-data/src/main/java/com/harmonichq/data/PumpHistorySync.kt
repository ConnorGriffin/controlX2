package com.harmonichq.data

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import java.time.ZoneId

/**
 * Pump history from ControlX2's history log into Harmonic's store. Each pass writes every record
 * ControlX2 stored since the pass before, whatever its pump time: after a disconnect ControlX2's
 * fetcher stores the newest records first and the older ones after them (#57).
 *
 * A pass writes a week at a time, each week with the day before it, so no bolus loses its request
 * and no delivery's length is cut at a week's edge.
 */
internal class PumpHistorySync(
    private val log: Log,
    private val write: (List<HistoryLogItem>) -> Unit,
) {
    /** ControlX2's history log, for the record types the store keeps. */
    interface Log {
        /** Records ControlX2 stored after [addedAfterMs] (epoch milliseconds). */
        suspend fun addedAfter(addedAfterMs: Long): List<HistoryLogItem>

        /** Records with a pump time at or after [pumpTimeSec]. */
        suspend fun since(pumpTimeSec: Long): List<HistoryLogItem>
    }

    /** Writes what ControlX2 stored after [addedThroughMs]; returns the mark for the next pass. */
    suspend fun pass(addedThroughMs: Long): Long {
        // A record stored a moment before the last pass's newest can be committed after that pass
        // read the log; it comes in with the next new one.
        val added = log.addedAfter(addedThroughMs - LATE_COMMIT_MS)
        val through = added.maxOfOrNull { added(it) } ?: return addedThroughMs
        if (through <= addedThroughMs) return addedThroughMs
        var start = added.minOf { it.pumpTimeSec }
        val items = log.since(start - OVERLAP_SEC).sortedBy { it.pumpTimeSec }
        val last = items.last().pumpTimeSec
        while (start <= last) {
            val end = start + WINDOW_SEC
            write(items.filter { it.pumpTimeSec >= start - OVERLAP_SEC && it.pumpTimeSec < end })
            start = end
        }
        return through
    }

    private fun added(item: HistoryLogItem) = item.addedTime.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    companion object {
        /** Pump history re-read before the first new record, so a bolus finds its request. */
        const val OVERLAP_SEC = 24 * 60 * 60L
        /** Pump history is written a week at a time. */
        const val WINDOW_SEC = 7 * 24 * 60 * 60L
        private const val LATE_COMMIT_MS = 60_000L
    }
}
