package com.jwoglom.controlx2.sync.tandemsource.upload.records

import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.Base64
import java.util.zip.Inflater

/** Every record, time and sequence number here is manufactured. */
class UsbHistoryRecordsTest {

    private fun hex(s: String): ByteArray =
        s.replace(" ", "").chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    /** A 26-byte stored record: u16 type id, u32 pump time, u32 sequence, then [body]. */
    private fun record(typeId: Int, pumpTimeSec: Long, seqId: Long, body: ByteArray = ByteArray(16)): HistoryLogItem {
        val raw = ByteArray(26)
        for (i in 0 until 2) raw[i] = (typeId ushr (8 * i)).toByte()
        for (i in 0 until 4) raw[2 + i] = (pumpTimeSec ushr (8 * i)).toByte()
        for (i in 0 until 4) raw[6 + i] = (seqId ushr (8 * i)).toByte()
        body.copyInto(raw, 10)
        return HistoryLogItem(
            seqId = seqId,
            typeId = typeId,
            cargo = raw,
            pumpTimeSec = pumpTimeSec,
            pumpTime = LocalDateTime.of(2011, 3, 3, 9, 46, 40),
        )
    }

    private fun cargoOf(frame: ByteArray) = frame.copyOfRange(3, 3 + frame[2].toInt())

    private fun u32At(b: ByteArray, at: Int): Long =
        (0 until 4).fold(0L) { acc, i -> acc or ((b[at + i].toLong() and 0xFF) shl (8 * i)) }

    private fun u16At(b: ByteArray, at: Int): Int =
        (b[at].toInt() and 0xFF) or ((b[at + 1].toInt() and 0xFF) shl 8)

    private fun encode(
        records: List<HistoryLogItem>,
        firstPumpEvent: Long = 65536,
        resetTime: Long = 99_000_000,
        beforeBatch: Long = 1,
    ) = UsbHistoryRecords.encode(records, firstPumpEvent, resetTime, beforeBatch) { 100_000_100 }

    @Test
    fun basalExampleFromTheFormatDocRoundTrips() {
        val body = hex("0300 0000 5802 2003 5802 ffff 00000000")
        val basal = record(279, 100_000_000, 65792, body)

        val upload = UsbHistoryRecords.encode(
            listOf(basal),
            firstPumpEvent = 65536,
            pumpResetTimeSec = 100_000_000 - 3600 - 5,
            earlierSequenceBeforeBatch = 65784,
        ) { 100_000_100 }

        assertEquals(1, upload.frames.size)
        val frame = upload.frames[0]
        assertEquals(0x55, frame[0].toInt() and 0xFF)
        assertEquals(125, frame[1].toInt() and 0xFF)
        assertEquals(36, frame[2].toInt())
        assertEquals(
            "00010000 0100 1701 00e1f505 00010100 f8000100 0300 0000 5802 2003 5802 ffff 00000000".replace(" ", ""),
            cargoOf(frame).hex(),
        )
    }

    @Test
    fun frameHasBigEndianTimeAndSixteenBitSumChecksum() {
        val frame = UsbFrame.encode(0x01, hex("0203"), 0x01020304)
        assertEquals("55" + "01" + "02" + "0203" + "01020304" + "0012", frame.hex())
    }

    @Test
    fun checksumCarriesIntoTheHighByte() {
        val frame = UsbFrame.encode(0xFF, hex("ffff"), 0xFFFFFFFFL)
        // opcode 0xff + length 0x02 + cargo 2 × 0xff + time 4 × 0xff = 0x06fb
        assertEquals("55ff02ffffffffffff06fb", frame.hex())
    }

    @Test
    fun receivedIsHeaderlessDeflateThatInflatesToTheFrames() {
        val upload = encode((0 until 20).map { record(399, 100_000_000L + 300 * it, 70_000L + it) })

        val deflated = Base64.getDecoder().decode(upload.received)
        // A zlib stream starts 0x78 and gzip 0x1f 0x8b; raw DEFLATE has neither.
        assertEquals(false, deflated[0].toInt() and 0xFF == 0x78)
        assertEquals(false, (deflated[0].toInt() and 0xFF) == 0x1f && (deflated[1].toInt() and 0xFF) == 0x8b)

        val inflater = Inflater(true)
        inflater.setInput(deflated)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) out.write(buf, 0, inflater.inflate(buf))
        inflater.end()

        val expected = ByteArrayOutputStream().apply { upload.frames.forEach { write(it) } }.toByteArray()
        assertArrayEquals(expected, out.toByteArray())
        assertEquals(20 * 45, expected.size)
    }

    @Test
    fun hourlyCounterTicksOnTheExactHourBoundary() {
        val reset = 99_000_000L
        val upload = encode(
            listOf(
                record(399, reset + 3599, 70_000),
                record(399, reset + 3600, 70_001),
                record(399, reset + 3601, 70_002),
                record(399, reset + 7 * 3600 + 1, 70_003),
            ),
            resetTime = reset,
        )
        assertEquals(listOf(0, 0, 1, 7), upload.frames.map { u16At(cargoOf(it), 4) })
    }

    @Test
    fun logIndexIsSequenceMinusFirstPumpEvent() {
        val upload = encode(listOf(record(399, 100_000_000, 70_000)), firstPumpEvent = 60_000)
        assertEquals(10_000L, u32At(cargoOf(upload.frames[0]), 0))
    }

    @Test
    fun earlierSequenceIsLatestBasalOr81BeforeEachRecord() {
        val t = 100_000_000L
        val upload = encode(
            listOf(
                record(399, t, 70_000),       // nothing earlier in batch: caller's value
                record(279, t + 1, 70_001),   // its own 279 does not count
                record(399, t + 2, 70_002),   // the 279 above
                record(81, t + 3, 70_003),    // still the 279
                record(280, t + 4, 70_004),   // the 81
                record(279, t + 5, 70_005),   // the 81
                record(399, t + 6, 70_006),   // the newest 279
            ),
            beforeBatch = 69_990,
        )
        assertEquals(
            listOf(69_990L, 69_990L, 70_001L, 70_001L, 70_003L, 70_003L, 70_005L),
            upload.frames.map { u32At(cargoOf(it), 16) },
        )
    }

    @Test
    fun frameTimeComesFromTheSourceForEachFrame() {
        var next = 200_000_000L
        val upload = UsbHistoryRecords.encode(
            listOf(record(399, 100_000_000, 70_000), record(399, 100_000_300, 70_001)),
            firstPumpEvent = 65536,
            pumpResetTimeSec = 99_000_000,
            earlierSequenceBeforeBatch = 1,
        ) { next++ }
        assertEquals("0bebc200", upload.frames[0].copyOfRange(39, 43).hex())
        assertEquals("0bebc201", upload.frames[1].copyOfRange(39, 43).hex())
    }
}
