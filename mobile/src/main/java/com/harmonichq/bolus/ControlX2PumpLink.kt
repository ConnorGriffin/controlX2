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
    )

    @Volatile
    private var service: Service? = null

    fun attach(
        context: Context,
        isConnected: () -> Boolean,
        sendMessages: (ByteArray) -> Unit,
        sendSignedBolus: (ByteArray) -> Unit,
    ) {
        service = Service(context, isConnected, sendMessages, sendSignedBolus)
    }

    fun detach() {
        service = null
    }

    override val connected get() = service?.isConnected?.invoke() == true
    override val bolusAllowed get() = service?.let { Prefs(it.context).insulinDeliveryActions() } == true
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
