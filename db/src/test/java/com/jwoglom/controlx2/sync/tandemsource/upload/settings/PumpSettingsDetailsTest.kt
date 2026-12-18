package com.jwoglom.controlx2.sync.tandemsource.upload.settings

import com.google.gson.JsonParser
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadPumpReads
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ControlIQSleepScheduleRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSettingsRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ControlIQSleepScheduleResponse.SleepSchedule
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** A made-up pump with two profiles; the active one (id 3) sits in slot 0. */
class PumpSettingsDetailsTest {
    private val sent = mutableListOf<String>()
    private val pump = UploadPumpReads({ request: Message ->
        sent += request.javaClass.simpleName
        when (request) {
            is ProfileStatusRequest -> ProfileStatusResponse(2, 3, 1, -1, -1, -1, -1, 1)
            is IDPSettingsRequest -> when (request.idpId) {
                3 -> IDPSettingsResponse(3, "Weekday", 2, 300, 15000, true)
                else -> IDPSettingsResponse(1, "Sick", 1, 240, 10000, false)
            }
            is IDPSegmentRequest -> when (request.idpId to request.segmentIndex) {
                3 to 0 -> IDPSegmentResponse(3, 0, 720, 900, 10000L, 120, 50, 0x1F)
                3 to 1 -> IDPSegmentResponse(3, 1, 0, 750, 4400L, 110, 36, 0x1F)
                else -> IDPSegmentResponse(1, 0, 0, 600, 8000L, 130, 40, 0x1F)
            }
            is ControlIQSleepScheduleRequest -> ControlIQSleepScheduleResponse(
                SleepSchedule(1, 0x7F, 1380, 540), SleepSchedule(0, 0, 0, 0),
                SleepSchedule(0, 0, 0, 0), SleepSchedule(0, 0, 0, 0))
            else -> error("unexpected ${request.javaClass.simpleName}")
        }
    }, retryDelayMs = 0)

    @Test
    fun everyProfileItsSegmentsAndTheSleepSchedulesInTandemSourcesShape() = runBlocking {
        val details = JsonParser.parseString(PumpSettingsDetails.read(pump)).asJsonObject
        assertEquals(JsonParser.parseString("""
            {"profiles": {"activeIdp": 3, "profile": [
              {"idp": 3, "name": "Weekday", "insulinDuration": 300, "carbEntry": 1, "maxBolus": 15000,
               "timeDependentSegments": [
                 {"startTime": 0, "basalRate": 750, "isf": 36, "carbRatio": 4400, "targetBg": 110},
                 {"startTime": 720, "basalRate": 900, "isf": 50, "carbRatio": 10000, "targetBg": 120}]},
              {"idp": 1, "name": "Sick", "insulinDuration": 240, "carbEntry": 0, "maxBolus": 10000,
               "timeDependentSegments": [
                 {"startTime": 0, "basalRate": 600, "isf": 40, "carbRatio": 8000, "targetBg": 130}]}]},
             "controlIqSettings": {
               "sleepSchedule0": {"enabled": true, "activeDays": ["Monday", "Tuesday", "Wednesday", "Thursday",
                                  "Friday", "Saturday", "Sunday"], "startTime": 1380, "endTime": 540},
               "sleepSchedule1": {"enabled": false, "activeDays": [], "startTime": 0, "endTime": 0},
               "sleepSchedule2": {"enabled": false, "activeDays": [], "startTime": 0, "endTime": 0},
               "sleepSchedule3": {"enabled": false, "activeDays": [], "startTime": 0, "endTime": 0}}}
        """), details)
    }

    @Test
    fun onlyReadsAreSent() = runBlocking {
        PumpSettingsDetails.read(pump)
        assertEquals(setOf("ProfileStatusRequest", "IDPSettingsRequest", "IDPSegmentRequest", "ControlIQSleepScheduleRequest"),
            sent.toSet())
    }
}
