package com.jwoglom.controlx2.sync.tandemsource

import com.jwoglom.controlx2.pump.PumpSession
import com.jwoglom.controlx2.sync.tandemsource.upload.PumpReadException
import com.jwoglom.pumpx2.pump.TandemError
import com.jwoglom.pumpx2.pump.bluetooth.TandemPump
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.IDPSegmentRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.ProfileStatusRequest
import com.jwoglom.pumpx2.pump.messages.response.ErrorResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import com.welie.blessed.BluetoothPeripheral
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Every pump value here is manufactured. */
class TandemSourcePumpTransportTest {

    private val pump = mockk<TandemPump>(relaxed = true)
    private val peripheral = mockk<BluetoothPeripheral>(relaxed = true)
    private val session = PumpSession.open(pump, peripheral)
    private val transport = TandemSourcePumpTransport({ session }, timeoutMs = 500)

    /** Starts [request] and, once the pump has been sent it, delivers [deliver]. */
    private fun sendThen(request: Message, deliver: () -> Unit): Message = runBlocking {
        val result = async(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { transport.send(request) }
        while (!sent(request)) delay(5)
        deliver()
        result.await()
    }

    private fun sent(request: Message): Boolean =
        runCatching { verify { pump.sendCommand(peripheral, request) }; true }.getOrDefault(false)

    @Test
    fun returnsTheResponseOfTheRequestedClass() {
        val response = ProfileStatusResponse(1, 3, -1, -1, -1, -1, -1, 0)
        val got = sendThen(ProfileStatusRequest()) {
            transport.onPumpMessage(IDPSegmentResponse(3, 0, 0, 750, 8000L, 110, 40, 0x1F)) // not the answer
            transport.onPumpMessage(response)
        }
        assertSame(response, got)
    }

    @Test
    fun profileSegmentMustMatchTheSegmentAskedFor() {
        val wanted = IDPSegmentResponse(3, 1, 720, 900, 10000L, 120, 50, 0x1F)
        val got = sendThen(IDPSegmentRequest(3, 1)) {
            transport.onPumpMessage(IDPSegmentResponse(3, 0, 0, 750, 8000L, 110, 40, 0x1F))
            transport.onPumpMessage(wanted)
        }
        assertSame(wanted, got)
    }

    @Test
    fun pumpErrorForTheRequestFailsTheRead() {
        val request = ProfileStatusRequest()
        val error = mockk<TandemError>()
        every { error.errorResponse } returns ErrorResponse(request.opCode().toInt() and 0xFF, 1)
        try {
            sendThen(request) { transport.onPumpError(error) }
            fail("expected PumpReadException")
        } catch (e: PumpReadException) {
            assertTrue(e.message!!, e.message!!.contains("ProfileStatusRequest"))
        }
    }

    @Test
    fun noAnswerTimesOut() {
        try {
            sendThen(ProfileStatusRequest()) {}
            fail("expected PumpReadException")
        } catch (e: PumpReadException) {
            assertTrue(e.message!!, e.message!!.contains("within 500ms"))
        }
    }

    @Test
    fun noPumpSessionFailsWithoutSending() {
        val disconnected = TandemSourcePumpTransport({ null })
        try {
            runBlocking { disconnected.send(ProfileStatusRequest()) }
            fail("expected PumpReadException")
        } catch (e: PumpReadException) {
            assertEquals("pump not connected", e.message)
        }
    }
}
