package com.jwoglom.controlx2.sync.tandemsource.upload.settings

import com.jwoglom.controlx2.sync.tandemsource.upload.UPLOAD_PUMP_READS
import com.jwoglom.pumpx2.pump.messages.MessageType
import com.jwoglom.pumpx2.pump.messages.annotations.MessageProps
import com.jwoglom.pumpx2.pump.messages.bluetooth.Characteristic
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMGlucoseAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMOORAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMRateAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LocalizationResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.RemindersResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.RemindersResponse.Reminder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Every value here is manufactured; none comes from a real pump. */
class UsbSettingsRepliesTest {

    private fun ByteArray.u8(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.u16(i: Int) = u8(i) or (u8(i + 1) shl 8)
    private fun ByteArray.u32(i: Int) = u16(i).toLong() or (u16(i + 2).toLong() shl 16)

    private fun assertZero(cargo: ByteArray, ranges: List<IntRange>) {
        ranges.flatten().forEach { assertEquals("byte $it", 0, cargo.u8(it)) }
    }

    private fun assertNotSupported(sendOpcode: Int, reply: UsbSettingsReply) {
        assertEquals(123, reply.opcode)
        assertArrayEquals(byteArrayOf(sendOpcode.toByte(), (sendOpcode ushr 8).toByte()), reply.cargo)
    }

    @Test
    fun pumpGlobals_isTheFirst13BytesOfPumpGlobals() {
        val reply = UsbSettingsReplies.pumpGlobals(PumpGlobalsResponse(1, 1500, 7000, 0, 2, 0, 1, 2, 3, 0, 1, 2))
        assertEquals(179, reply.opcode)
        assertEquals(13, reply.cargo.size)
        assertEquals(1, reply.cargo.u8(0))
        assertEquals(1500, reply.cargo.u16(1))
        assertEquals(7000, reply.cargo.u16(3))
        assertEquals(2, reply.cargo.u8(6))
        assertEquals(listOf(0, 1, 2, 3, 0, 1), (7..12).map { reply.cargo.u8(it) })
    }

    @Test
    fun localization_isTheFirst3BytesOfLocalization() {
        val reply = UsbSettingsReplies.localization(LocalizationResponse(1, 4, 2, 0xABCDL))
        assertEquals(248, reply.opcode)
        assertArrayEquals(byteArrayOf(1, 4, 2), reply.cargo)
    }

    @Test
    fun pumpSettings_movesFeatureLockOledAndStatus() {
        val reply = UsbSettingsReplies.pumpSettings(PumpSettingsResponse(25, 30, 1, 14, 1, 20, 0x0105))
        assertEquals(182, reply.opcode)
        assertEquals(29, reply.cargo.size)
        assertEquals(25, reply.cargo.u8(0))
        assertEquals(30, reply.cargo.u8(1))
        assertEquals(1, reply.cargo.u8(2))
        assertEquals(14, reply.cargo.u16(3))
        assertEquals(20, reply.cargo.u8(13))
        assertEquals(1, reply.cargo.u8(14))
        assertEquals(0x0105, reply.cargo.u16(27))
        assertZero(reply.cargo, UsbSettingsReplies.PUMP_SETTINGS_NO_SOURCE)
    }

    @Test
    fun activeProfile_isTheActiveIdpAsTwoBytesAndValuesFromTheActiveSegment() {
        // Profile 2 in its eleventh segment: Tandem Source read 2 + 10 × 256 = 2562 when the
        // segment index sat in byte 1 (#65).
        val status = ProfileStatusResponse(2, 2, 3, -1, -1, -1, -1, 10)
        val segment = IDPSegmentResponse(2, 10, 600, 850, 12000L, 115, 45, 0)
        val reply = UsbSettingsReplies.activeProfile(status, segment)
        assertEquals(171, reply.opcode)
        assertEquals(40, reply.cargo.size)
        assertEquals(2, reply.cargo.u16(0))
        assertEquals(850L, reply.cargo.u32(2))
        assertEquals(45L, reply.cargo.u32(6))
        assertEquals(12000L, reply.cargo.u32(10))
        assertEquals(115, reply.cargo.u16(14))
        assertZero(reply.cargo, UsbSettingsReplies.ACTIVE_PROFILE_NO_SOURCE)
    }

    @Test
    fun reminders_isRemindersByteForByte() {
        val r = { n: Int -> Reminder(60L * n, 480 + n, 1200 + n, 0x7F, n % 2, 0) }
        val reply = UsbSettingsReplies.reminders(
            RemindersResponse(r(1), r(2), r(3), r(4), r(5), r(6), r(7), r(8), r(9), 70, 250, 3, 0)
        )
        assertEquals(185, reply.opcode)
        assertEquals(105, reply.cargo.size)
        for (k in 0 until 9) {
            val base = 11 * k
            val n = k + 1
            assertEquals(60L * n, reply.cargo.u32(base))
            assertEquals(480 + n, reply.cargo.u16(base + 4))
            assertEquals(1200 + n, reply.cargo.u16(base + 6))
            assertEquals(0x7F, reply.cargo.u8(base + 8))
            assertEquals(n % 2, reply.cargo.u8(base + 9))
        }
        assertEquals(70, reply.cargo.u16(99))
        assertEquals(250, reply.cargo.u16(101))
        assertEquals(3, reply.cargo.u8(103))
    }

    @Test
    fun cgmSettings_placesTheThreeAlertResponses() {
        val reply = UsbSettingsReplies.cgmSettings(
            CGMGlucoseAlertSettingsResponse(220, 1, 60, 1, 75, 1, 30, 2),
            CGMRateAlertSettingsResponse(3, 1, 1, 2, 0, 2),
            CGMOORAlertSettingsResponse(25, 1, 1),
        )
        assertEquals(213, reply.opcode)
        assertEquals(54, reply.cargo.size)
        assertEquals(220, reply.cargo.u16(0))
        assertEquals(1, reply.cargo.u8(2))
        assertEquals(60, reply.cargo.u16(3))
        assertEquals(1, reply.cargo.u8(5))
        assertEquals(75, reply.cargo.u16(6))
        assertEquals(30, reply.cargo.u16(9))
        assertEquals(2, reply.cargo.u8(11))
        assertEquals(listOf(3, 1, 1, 2, 0, 2), (12..17).map { reply.cargo.u8(it) })
        assertEquals(listOf(25, 1, 1), (34..36).map { reply.cargo.u8(it) })
        assertZero(reply.cargo, UsbSettingsReplies.CGM_SETTINGS_NO_SOURCE)
    }

    @Test
    fun controlIq_reordersInfoAndCopiesSleepSchedules() {
        val info = ControlIQInfoV2Response(true, 165, 1, 42, 0, 0, 0, 0, 0, 0, 0L, 0L)
        val sleep = ControlIQSleepScheduleResponse(
            SleepSchedule(1, 0x7F, 1320, 420),
            SleepSchedule(1, 0x60, 1380, 480),
            SleepSchedule(0, 0, 0, 0),
            SleepSchedule(0, 0x01, 60, 120),
        )
        val reply = UsbSettingsReplies.controlIq(info, sleep)
        assertEquals(231, reply.opcode)
        assertEquals(30, reply.cargo.size)
        assertEquals(1, reply.cargo.u8(0))
        assertEquals(42, reply.cargo.u8(2))
        assertEquals(165, reply.cargo.u16(3))
        assertEquals(1, reply.cargo.u8(5))
        val expected = listOf(
            listOf(1, 0x7F, 1320, 420),
            listOf(1, 0x60, 1380, 480),
            listOf(0, 0, 0, 0),
            listOf(0, 0x01, 60, 120),
        )
        expected.forEachIndexed { k, s ->
            val base = 6 + 6 * k
            assertEquals(s, listOf(reply.cargo.u8(base), reply.cargo.u8(base + 1), reply.cargo.u16(base + 2), reply.cargo.u16(base + 4)))
        }
        assertZero(reply.cargo, UsbSettingsReplies.CONTROL_IQ_NO_SOURCE)
    }

    @Test
    fun profileSlots_isTheFirst7BytesOfProfileStatus() {
        val reply = UsbSettingsReplies.profileSlots(ProfileStatusResponse(2, 3, 1, -1, -1, -1, -1, 1))
        assertEquals(174, reply.opcode)
        assertArrayEquals(byteArrayOf(2, 3, 1, -1, -1, -1, -1), reply.cargo)
    }

    @Test
    fun profile_withTwoSegments_laysOutHeaderSegmentsAndTail() {
        val settings = IDPSettingsResponse(3, "Weekday", 2, 300, 12000, true)
        val segments = listOf(
            // given out of order; the reply orders them by segment index
            IDPSegmentResponse(3, 1, 720, 900, 10000L, 120, 50, 0x1F),
            IDPSegmentResponse(3, 0, 0, 750, 8000L, 110, 40, 0x1F),
        )
        val reply = UsbSettingsReplies.profile(3, settings, segments)
        assertEquals(176, reply.opcode)
        assertEquals(233, reply.cargo.size)
        assertEquals(3, reply.cargo.u8(0))
        assertEquals("Weekday", String(reply.cargo, 1, 7, Charsets.US_ASCII))
        assertTrue((8..17).all { reply.cargo.u8(it) == 0 })
        assertEquals(2, reply.cargo.u8(18))

        fun segmentAt(k: Int): List<Long> {
            val b = 19 + 13 * k
            return listOf(
                reply.cargo.u16(b).toLong(), reply.cargo.u16(b + 2).toLong(), reply.cargo.u32(b + 4),
                reply.cargo.u16(b + 8).toLong(), reply.cargo.u16(b + 10).toLong(), reply.cargo.u8(b + 12).toLong(),
            )
        }
        assertEquals(listOf(0L, 750L, 8000L, 110L, 40L, 0x1FL), segmentAt(0))
        assertEquals(listOf(720L, 900L, 10000L, 120L, 50L, 0x1FL), segmentAt(1))
        assertTrue((19 + 26 until 227).all { reply.cargo.u8(it) == 0xFF })

        assertEquals(300, reply.cargo.u16(227))
        assertEquals(12000, reply.cargo.u16(229))
        assertEquals(1, reply.cargo.u8(231))
        assertZero(reply.cargo, UsbSettingsReplies.PROFILE_NO_SOURCE)
    }

    @Test
    fun profile_withNoProfileAtIdp_isNotSupported() {
        assertNotSupported(175, UsbSettingsReplies.profile(4, null, emptyList()))
    }

    @Test
    fun profile_withASegmentMissing_isNotSupported() {
        val settings = IDPSettingsResponse(3, "Weekday", 2, 300, 12000, true)
        val only = listOf(IDPSegmentResponse(3, 0, 0, 750, 8000L, 110, 40, 0x1F))
        assertNotSupported(175, UsbSettingsReplies.profile(3, settings, only))
    }

    @Test
    fun limits_areTheLeadingFieldsOfTheLimitResponses() {
        val basal = UsbSettingsReplies.basalLimit(BasalLimitSettingsResponse(3500L, 3000L))
        assertEquals(244, basal.opcode)
        assertEquals(4, basal.cargo.size)
        assertEquals(3500L, basal.cargo.u32(0))

        val bolus = UsbSettingsReplies.maxBolus(GlobalMaxBolusSettingsResponse(15000, 10000))
        assertEquals(246, bolus.opcode)
        assertEquals(2, bolus.cargo.size)
        assertEquals(15000, bolus.cargo.u16(0))
    }

    @Test
    fun rejectedReads_andMissingInputs_areNotSupported() {
        assertNotSupported(198, UsbSettingsReplies.reply199())
        assertNotSupported(227, UsbSettingsReplies.reply228())
        assertNotSupported(178, UsbSettingsReplies.pumpGlobals(null))
        assertNotSupported(247, UsbSettingsReplies.localization(null))
        assertNotSupported(181, UsbSettingsReplies.pumpSettings(null))
        assertNotSupported(170, UsbSettingsReplies.activeProfile(ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0), null))
        assertNotSupported(184, UsbSettingsReplies.reminders(null))
        assertNotSupported(212, UsbSettingsReplies.cgmSettings(null, CGMRateAlertSettingsResponse(3, 1, 1, 2, 0, 2), CGMOORAlertSettingsResponse(25, 1, 1)))
        assertNotSupported(230, UsbSettingsReplies.controlIq(null, null))
        assertNotSupported(173, UsbSettingsReplies.profileSlots(null))
        assertNotSupported(243, UsbSettingsReplies.basalLimit(null))
        assertNotSupported(245, UsbSettingsReplies.maxBolus(null))
    }

    @Test
    fun pumpReads_areOnlyReadOnlyCurrentStatusRequests() {
        assertEquals(14, SETTINGS_PUMP_READS.size)
        // The whole upload's allowlist: the settings reads plus version, clock, log status and history.
        assertEquals(18, UPLOAD_PUMP_READS.size)
        assertTrue(UPLOAD_PUMP_READS.containsAll(SETTINGS_PUMP_READS))
        UPLOAD_PUMP_READS.forEach { cls ->
            val props = cls.getAnnotation(MessageProps::class.java)!!
            assertEquals(cls.name, "com.jwoglom.pumpx2.pump.messages.request.currentStatus", cls.`package`!!.name)
            assertEquals(cls.name, MessageType.REQUEST, props.type)
            assertEquals(cls.name, Characteristic.CURRENT_STATUS, props.characteristic)
            assertFalse(cls.name, props.signed)
            assertFalse(cls.name, props.modifiesInsulinDelivery)
        }
    }
}
