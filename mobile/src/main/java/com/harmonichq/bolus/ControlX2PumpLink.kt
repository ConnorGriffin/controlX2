package com.harmonichq.bolus

import android.content.Context
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.shared.InitiateConfirmedBolusSerializer
import com.jwoglom.controlx2.shared.PumpMessageSerializer
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Bytes
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.shared.Hex

/**
 * ControlX2's pump connection, as the bolus layer reaches it. Messages go
 * through CommService's own handler, and a bolus through ControlX2's signed
 * bolus path, so ControlX2's connection check and its insulin-delivery setting
 * still stand in front of the pump. Only the phone confirmation is skipped.
 *
 * One per process, like the bolus layer: CommService attaches itself while it
 * runs. Detached, the pump reads as not connected and nothing is sent.
 */
object ControlX2PumpLink : PumpLink {
    private class Service(
        val context: Context,
        val isConnected: () -> Boolean,
        val sendMessages: (ByteArray) -> Unit,
        val sendSignedBolus: (ByteArray) -> Unit,
        val pumpSid: () -> Int?,
    )

    @Volatile
    private var service: Service? = null

    fun attach(
        context: Context,
        isConnected: () -> Boolean,
        sendMessages: (ByteArray) -> Unit,
        sendSignedBolus: (ByteArray) -> Unit,
        pumpSid: () -> Int?,
    ) {
        service = Service(context, isConnected, sendMessages, sendSignedBolus, pumpSid)
    }

    fun detach() {
        service = null
    }

    override val connected get() = service?.isConnected?.invoke() == true
    override val bolusAllowed get() = service?.let { Prefs(it.context).insulinDeliveryActions() } == true
    /**
     * ControlX2's own bolus is stored waiting for confirmation, within its
     * window (BolusManager writes it; BolusNotificationBroadcastReceiver
     * expires it). Read from storage, so it holds across a restart.
     */
    override val controlX2Pending get() = service?.context?.let { context ->
        val prefs = context.getSharedPreferences("WearX2", Context.MODE_PRIVATE)
        if (prefs.getString("initiateBolusRequest", null).isNullOrEmpty()) return@let false
        val age = System.currentTimeMillis() - prefs.getLong("initiateBolusTime", 0L)
        // As ControlX2 judges expiry: a time ahead of the clock (the clock moved back) still counts.
        age < HarmonicBolus.controlX2WindowMs(context)
    } == true
    override val pumpSid get() = service?.pumpSid?.invoke()
    override val apiVersion get() = PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()

    override fun send(message: Message) {
        service?.sendMessages?.invoke(PumpMessageSerializer.toBulkBytes(listOf(message)))
    }

    override fun sendBolus(request: InitiateBolusRequest) {
        val s = service ?: return
        // PumpCommHandler sends a bolus only when it is signed with this secret,
        // which ControlX2's confirmation writes the same way (BolusManager).
        val secret = Hex.encodeHexString(Bytes.getSecureRandom10Bytes())
        s.context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit()
            .putString("initiateBolusSecret", secret).commit()
        s.sendSignedBolus(InitiateConfirmedBolusSerializer.toBytes(secret, request))
    }
}
