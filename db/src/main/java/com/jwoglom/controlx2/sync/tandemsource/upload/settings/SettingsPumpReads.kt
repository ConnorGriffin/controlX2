package com.jwoglom.controlx2.sync.tandemsource.upload.settings

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BasalLimitSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMGlucoseAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMOORAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.CGMRateAlertSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQInfoV2Request
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.GlobalMaxBolusSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LocalizationRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpGlobalsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.PumpSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.RemindersRequest

/**
 * The only pumpX2 Bluetooth requests the settings upload may send to the pump: read-only
 * `currentStatus` reads whose responses feed [UsbSettingsReplies].
 *
 * The web uploader's USB opcodes are not pumpX2 Bluetooth opcodes, and several collide with pump
 * control commands (USB 152 is Bluetooth FillCannulaRequest). Never build a pumpX2 request from a
 * USB opcode number; send only the classes listed here.
 */
val SETTINGS_PUMP_READS: List<Class<out Message>> = listOf(
    PumpGlobalsRequest::class.java,             // 179
    LocalizationRequest::class.java,            // 248 (theory)
    PumpSettingsRequest::class.java,            // 182
    ProfileStatusRequest::class.java,           // 171, 174
    RemindersRequest::class.java,               // 185
    CGMGlucoseAlertSettingsRequest::class.java, // 213
    CGMRateAlertSettingsRequest::class.java,    // 213
    CGMOORAlertSettingsRequest::class.java,     // 213
    ControlIQInfoV2Request::class.java,         // 231
    ControlIQSleepScheduleRequest::class.java,  // 231
    IDPSettingsRequest::class.java,             // 176
    IDPSegmentRequest::class.java,              // 176, 171 (theory)
    BasalLimitSettingsRequest::class.java,      // 244
    GlobalMaxBolusSettingsRequest::class.java,  // 246
)
