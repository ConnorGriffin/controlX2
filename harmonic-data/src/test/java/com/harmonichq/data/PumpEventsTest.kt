package com.harmonichq.data

import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusCompletedHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusRequestedMsg1HistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.ControlIQUserModeChangeHistoryLog
import com.jwoglom.pumpx2.pump.messages.response.historyLog.HistoryLogParser
import com.jwoglom.pumpx2.pump.messages.response.historyLog.NewDayHistoryLog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Made-up pump records, read back from their bytes as the phone reads the pump's:
 * ControlX2's `HistoryLogItem.parse()` picks the class by the stored type id and
 * parses the bytes with it.
 */
class PumpEventsTest {
    private fun fromBytes(typeId: Int, cargo: ByteArray) = PumpEvents.record(
        HistoryLogParser.LOG_MESSAGE_IDS[typeId]!!.getDeclaredConstructor().newInstance().apply { parse(cargo) })

    /** A pump record's 26 bytes: little-endian type, pump time and sequence number, then [shorts] at their offsets. */
    private fun record(typeId: Int, seq: Long, time: Long, vararg shorts: Pair<Int, Int>): ByteArray {
        val b = ByteArray(26)
        fun put(at: Int, v: Long, n: Int) = repeat(n) { b[at + it] = (v shr (8 * it)).toByte() }
        put(0, typeId.toLong(), 2)
        put(2, time, 4)
        put(6, seq, 4)
        shorts.forEach { (at, v) -> put(at, v.toLong(), 2) }
        return b
    }

    @Test
    fun basalDeliveryKeepsDeliveredAndProgrammedRatesApart() {
        // pumpX2's own builder disagrees with its parser here, so the bytes are written out:
        // source at 10, delivered at 14, programmed at 16, Control-IQ's at 18, temp at 20.
        val cargo = record(279, 42L, 1_000L, 10 to 3, 14 to 850, 16 to 700, 18 to 840, 20 to 0)
        assertEquals(
            mapOf(
                "name" to "LidBasalDelivery", "seqNum" to 42L, "pumpTimeSec" to 1_000L,
                "commandedRateSourceRaw" to 3, "commandedRate" to 850, "profileBasalRate" to 700,
                "algorithmRate" to 840, "tempRate" to 0,
            ),
            fromBytes(279, cargo),
        )
    }

    @Test
    fun bolusAmountsAreThePumpsFloatExactly() {
        val record = fromBytes(20, BolusCompletedHistoryLog(1_000L, 43L, 3, 77, 0.5f, 1.15f, 1.15f).cargo)!!
        assertEquals("LidBolusCompleted", record["name"])
        assertEquals(77, record["bolusId"])
        assertEquals(3, record["completionStatusRaw"])
        // What tconnectsync reads from the same float, so both feeds store the same number.
        assertEquals(1.149999976158142, record["insulinDelivered"])
        assertNotEquals(1.15, record["insulinDelivered"])
    }

    @Test
    fun bolusRequestCarriesCarbsAndTheCarbRatioForTheJoin() {
        val record = fromBytes(64, BolusRequestedMsg1HistoryLog(1_000L, 41L, 77, 1, true, 45, 142, 0.5f, 9_000L).cargo)!!
        assertEquals("LidBolusRequestedMsg1", record["name"])
        assertEquals(77, record["bolusId"])
        assertEquals(45, record["carbAmount"])
        assertEquals(142, record["bg"])
        assertEquals(9_000L, record["carbRatioRaw"])
    }

    @Test
    fun exerciseCarriesItsPlannedMinutes() {
        val cargo = ControlIQUserModeChangeHistoryLog.buildCargo(1_000L, 44L, 2, 0)
        cargo[20] = 60
        val record = fromBytes(229, cargo)!!
        assertEquals("LidAaUserModeChange", record["name"])
        assertEquals(2, record["currentUserModeRaw"])
        assertEquals(60, record["exerciseTime"])
    }

    @Test
    fun everyListedTypeBecomesARecordAndOthersAreSkipped() {
        for (id in PumpEvents.TYPE_IDS) {
            assertNotNull("type $id", fromBytes(id, ByteArray(26)))
        }
        assertNull(PumpEvents.record(NewDayHistoryLog()))
    }
}
