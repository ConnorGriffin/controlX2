package com.jwoglom.controlx2.sync.tandemsource.upload.settings

import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BasalLimitSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMGlucoseAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMOORAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMRateAlertSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQInfoV2Response
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.GlobalMaxBolusSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LocalizationResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpGlobalsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.PumpSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.RemindersResponse

/** One reply the pump would send to a Tandem Source USB settings read: its opcode and cargo. */
class UsbSettingsReply(val opcode: Int, val cargo: ByteArray) {
    override fun toString() = "UsbSettingsReply(opcode=$opcode, ${cargo.size} bytes)"
}

/**
 * Builds the cargo of each settings reply the Tandem Source web uploader expects, from pumpX2
 * responses to the reads in [SETTINGS_PUMP_READS]. Opcodes here are the uploader's USB opcodes,
 * which are not pumpX2 Bluetooth opcodes. Framing is the USB frame encoder's job, not this one's.
 *
 * Layouts follow tandem-upload-discovery `docs/usb-settings-replies.md`; all fields little-endian.
 * A reply whose input is missing, and the two reads the pump rejects (198, 227), is answered
 * with the opcode-123 reply, as the pump does. Bytes with no known source stay 0 and are listed
 * in the `*_NO_SOURCE` constants.
 */
object UsbSettingsReplies {
    /** The pump's reply to a read it does not support; cargo is the rejected send opcode. */
    const val NOT_SUPPORTED = 123

    /** 182: bytes with no known source. 15–22 held an ASCII word on a real pump. */
    val PUMP_SETTINGS_NO_SOURCE = listOf(5..12, 15..26)

    /** 171: bytes with no known source. */
    val ACTIVE_PROFILE_NO_SOURCE = listOf(16..39)

    /**
     * 213: bytes with no known source: the transmitter id (char[10] at 18, known meaning, no
     * pumpX2 read confirmed), 28–33, `annunProfile` and `cgmSensorType` (theory: 37, 38), 39–53.
     */
    val CGM_SETTINGS_NO_SOURCE = listOf(18..27, 28..33, 37..38, 39..53)

    /** 231: bytes with no known source. */
    val CONTROL_IQ_NO_SOURCE = listOf(1..1)

    /** 176: bytes with no known source. */
    val PROFILE_NO_SOURCE = listOf(232..232)

    private const val MAX_SEGMENTS = 16
    private const val SEGMENT_SIZE = 13

    /** 178 → 179: quick bolus and volume settings, `PumpGlobalsResponse` bytes 0–12. */
    fun pumpGlobals(globals: PumpGlobalsResponse?): UsbSettingsReply =
        globals?.let { UsbSettingsReply(179, it.cargo.copyOfRange(0, 13)) } ?: notSupported(178)

    /** 247 → 248: localization. Theory: `LocalizationResponse` bytes 0–2 (UOM, language, region). */
    fun localization(localization: LocalizationResponse?): UsbSettingsReply =
        localization?.let { UsbSettingsReply(248, it.cargo.copyOfRange(0, 3)) } ?: notSupported(247)

    /** 181 → 182: pump settings, `PumpSettingsResponse` fields at the USB offsets. */
    fun pumpSettings(settings: PumpSettingsResponse?): UsbSettingsReply {
        settings ?: return notSupported(181)
        val out = ByteArray(29)
        settings.cargo.copyInto(out, 0, 0, 5) // low insulin, prime size, auto-off enabled, auto-off hours
        out[13] = settings.oledTimeout.toByte()
        out[14] = settings.featureLock.toByte()
        out.putU16(27, settings.status)
        return UsbSettingsReply(182, out)
    }

    /**
     * 170 → 171: the active profile. Bytes 0–1 are the active `idp` (slot 0 of [status]) as a u16:
     * Tandem Source read profile 2 in its eleventh segment as 2 + 10 × 256 = 2562 when the segment
     * index sat in byte 1 (#65). The active segment's index has no known place in the reply.
     *
     * Theory: bytes 2–15 are [activeSegment]'s basal (u32), ISF (u32), carb ratio (u32) and
     * target BG (u16). One real upload matched this, but the report has no field to confirm it.
     */
    fun activeProfile(status: ProfileStatusResponse?, activeSegment: IDPSegmentResponse?): UsbSettingsReply {
        if (status == null || activeSegment == null) return notSupported(170)
        val activeIdp = status.cargo[1].toInt() and 0xFF
        require(activeSegment.idpId == activeIdp && activeSegment.segmentIndex == status.activeSegmentIndex) {
            "segment ${activeSegment.idpId}/${activeSegment.segmentIndex} is not the active one " +
                "($activeIdp/${status.activeSegmentIndex})"
        }
        val out = ByteArray(40)
        out.putU16(0, activeIdp)
        out.putU32(2, activeSegment.profileBasalRate.toLong())
        out.putU32(6, activeSegment.profileISF.toLong())
        out.putU32(10, activeSegment.profileCarbRatio)
        out.putU16(14, activeSegment.profileTargetBG)
        return UsbSettingsReply(171, out)
    }

    /** 184 → 185: reminders, `RemindersResponse` byte for byte. */
    fun reminders(reminders: RemindersResponse?): UsbSettingsReply =
        reminders?.let { UsbSettingsReply(185, it.cargo.copyOf(105)) } ?: notSupported(184)

    /** 198 → 199: the pump rejects this read. */
    fun reply199(): UsbSettingsReply = notSupported(198)

    /**
     * 212 → 213: CGM alert settings. Bytes 0–11, 12–17 and 34–36 are the glucose, rate and
     * out-of-range alert responses byte for byte; see [CGM_SETTINGS_NO_SOURCE] for the rest.
     */
    fun cgmSettings(
        glucose: CGMGlucoseAlertSettingsResponse?,
        rate: CGMRateAlertSettingsResponse?,
        outOfRange: CGMOORAlertSettingsResponse?,
    ): UsbSettingsReply {
        if (glucose == null || rate == null || outOfRange == null) return notSupported(212)
        val out = ByteArray(54)
        glucose.cargo.copyInto(out, 0, 0, 12)
        rate.cargo.copyInto(out, 12, 0, 6)
        outOfRange.cargo.copyInto(out, 34, 0, 3)
        return UsbSettingsReply(213, out)
    }

    /**
     * 230 → 231: Control-IQ. Bytes 0–5 rearrange `ControlIQInfoV2Response` (closed loop, TDI,
     * weight, weight unit); bytes 6–29 are `ControlIQSleepScheduleResponse` byte for byte.
     */
    fun controlIq(info: ControlIQInfoV2Response?, sleep: ControlIQSleepScheduleResponse?): UsbSettingsReply {
        if (info == null || sleep == null) return notSupported(230)
        val out = ByteArray(30)
        out[0] = if (info.closedLoopEnabled) 1 else 0
        out[2] = info.totalDailyInsulin.toByte()
        out.putU16(3, info.weight)
        out[5] = info.weightUnitId.toByte()
        sleep.cargo.copyInto(out, 6, 0, 24)
        return UsbSettingsReply(231, out)
    }

    /** 173 → 174: profile count and the `idp` in each of six slots, `ProfileStatusResponse` bytes 0–6. */
    fun profileSlots(status: ProfileStatusResponse?): UsbSettingsReply =
        status?.let { UsbSettingsReply(174, it.cargo.copyOfRange(0, 7)) } ?: notSupported(173)

    /**
     * 175 [idp] → 176: one profile. [settings] is the `IDPSettingsResponse` for [idp] and
     * [segments] its `IDPSegmentResponse`s, one per segment in any order. With no settings (the
     * pump has no profile at [idp]) or a segment missing, this is the opcode-123 reply.
     */
    fun profile(idp: Int, settings: IDPSettingsResponse?, segments: List<IDPSegmentResponse>): UsbSettingsReply {
        settings ?: return notSupported(175)
        val count = settings.numberOfProfileSegments
        require(settings.idpId == idp && segments.all { it.idpId == idp }) { "responses are not all for idp $idp" }
        require(count in 0..MAX_SEGMENTS) { "profile $idp claims $count segments" }
        val ordered = segments.sortedBy { it.segmentIndex }
        if (ordered.map { it.segmentIndex } != (0 until count).toList()) return notSupported(175)

        val out = ByteArray(233)
        out[0] = idp.toByte()
        settings.cargo.copyInto(out, 1, 1, 17) // 16-byte name; byte 17 stays its terminator
        out[18] = count.toByte()
        out.fill(0xFF.toByte(), 19, 19 + MAX_SEGMENTS * SEGMENT_SIZE)
        ordered.forEachIndexed { k, segment ->
            segment.cargo.copyInto(out, 19 + k * SEGMENT_SIZE, 2, 2 + SEGMENT_SIZE)
        }
        out.putU16(227, settings.insulinDuration)
        out.putU16(229, settings.maxBolus)
        out[231] = if (settings.carbEntry) 1 else 0
        return UsbSettingsReply(176, out)
    }

    /** 227 → 228: the pump rejects this read. */
    fun reply228(): UsbSettingsReply = notSupported(227)

    /** 243 → 244: basal limit, `BasalLimitSettingsResponse` bytes 0–3. */
    fun basalLimit(limit: BasalLimitSettingsResponse?): UsbSettingsReply =
        limit?.let { UsbSettingsReply(244, it.cargo.copyOfRange(0, 4)) } ?: notSupported(243)

    /** 245 → 246: max bolus, `GlobalMaxBolusSettingsResponse` bytes 0–1. */
    fun maxBolus(maxBolus: GlobalMaxBolusSettingsResponse?): UsbSettingsReply =
        maxBolus?.let { UsbSettingsReply(246, it.cargo.copyOfRange(0, 2)) } ?: notSupported(245)

    /** The opcode-123 reply to [sendOpcode]: cargo is that opcode as a little-endian u16. */
    fun notSupported(sendOpcode: Int): UsbSettingsReply =
        UsbSettingsReply(NOT_SUPPORTED, ByteArray(2).apply { putU16(0, sendOpcode) })

    private fun ByteArray.putU16(offset: Int, value: Int) {
        this[offset] = value.toByte()
        this[offset + 1] = (value ushr 8).toByte()
    }

    private fun ByteArray.putU32(offset: Int, value: Long) {
        for (i in 0 until 4) this[offset + i] = (value ushr (8 * i)).toByte()
    }
}
