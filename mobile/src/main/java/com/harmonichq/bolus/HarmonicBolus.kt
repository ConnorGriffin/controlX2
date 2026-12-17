package com.harmonichq.bolus

import android.content.Context
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.control.BolusPermissionRequest
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.request.control.RemoteCarbEntryRequest
import com.jwoglom.pumpx2.pump.messages.response.control.BolusPermissionResponse
import com.jwoglom.pumpx2.pump.messages.response.control.CancelBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.InitiateBolusResponse
import com.jwoglom.pumpx2.pump.messages.response.control.RemoteCarbEntryResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import timber.log.Timber
import java.io.File

/**
 * Where ControlX2 meets the bolus layer. Pump replies carry no request id, so
 * Harmonic's bolus and ControlX2's own must never be in flight together: the
 * process's [BolusOwner] says whose bolus is, and ControlX2's bolus steps and
 * bolus replies pass through here. docs/adr/adr-7-bolus-requests.md, decision 13.
 */
object HarmonicBolus {
    /** The process's bolus layer, or null when its request log cannot be read: Harmonic boluses are off. */
    fun requests(context: Context): BolusRequests? =
        runCatching { BolusRequests.open(File(context.filesDir, "harmonic-bolus"), ControlX2PumpLink) }.getOrNull()

    private val harmonicOwns get() = BolusOwner.process.who() == BolusOwner.Who.HARMONIC

    /**
     * ControlX2 is about to handle [path]. A step of its own bolus claims the
     * bolus in flight for as long as ControlX2's confirmation can take; it is
     * refused, false, while a Harmonic bolus is in flight.
     */
    fun controlX2MayRun(context: Context, path: String, data: ByteArray): Boolean {
        if (!runCatching { bolusStep(path, data) }.getOrDefault(false)) return true
        // ControlX2's confirmation expires after 60 s, or its watch auto-approve time plus 30 s.
        val expiresS = maxOf(60, Prefs(context).wearBolusAutoApproveTimeoutSeconds() + 30)
        if (BolusOwner.process.controlX2Acts((expiresS + 30) * 1000L)) return true
        Timber.w("HarmonicBolus: ControlX2's $path refused: a Harmonic bolus is in flight")
        return false
    }

    /** A bolus reply while Harmonic's bolus is in flight: Harmonic's, so ControlX2 leaves it alone. */
    fun isHarmonicsReply(message: Message) = harmonicOwns && (
        message is BolusPermissionResponse || message is RemoteCarbEntryResponse ||
            message is InitiateBolusResponse || message is CancelBolusResponse ||
            message is CurrentBolusStatusResponse
        )

    /** A bolus reply arrived; ControlX2's bolus notification ignores it while Harmonic's bolus is in flight. */
    fun notificationIgnoresBolusReplies() = harmonicOwns

    private fun bolusStep(path: String, data: ByteArray) = when (path) {
        MessagePaths.TO_SERVER_BOLUS_REQUEST_PHONE,
        MessagePaths.TO_SERVER_BOLUS_REQUEST_WEAR,
        MessagePaths.TO_SERVER_INITIATE_CONFIRMED_BOLUS -> true
        MessagePaths.TO_PUMP_COMMAND -> startsBolus(PumpMessageSerializer.fromBytes(data))
        MessagePaths.TO_PUMP_COMMANDS,
        MessagePaths.TO_PUMP_DEBUG_COMMANDS,
        MessagePaths.TO_PUMP_COMMANDS_BUST_CACHE -> PumpMessageSerializer.fromBulkBytes(data).any(::startsBolus)
        else -> false
    }

    private fun startsBolus(m: Message) =
        m is BolusPermissionRequest || m is RemoteCarbEntryRequest || m is InitiateBolusRequest
}
