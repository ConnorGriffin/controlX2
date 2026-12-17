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
 */
class ControlX2PumpLink(
    private val context: Context,
    private val isConnected: () -> Boolean,
    private val sendMessages: (ByteArray) -> Unit,
    private val sendSignedBolus: (ByteArray) -> Unit,
) : PumpLink {
    override val connected get() = isConnected()
    override val bolusAllowed get() = Prefs(context).insulinDeliveryActions()
    override val apiVersion get() = PumpState.getPumpAPIVersion() ?: KnownApiVersion.API_V2_5.get()

    override fun send(message: Message) = sendMessages(PumpMessageSerializer.toBulkBytes(listOf(message)))

    override fun sendBolus(request: InitiateBolusRequest) {
        // PumpCommHandler sends a bolus only when it is signed with this secret,
        // which ControlX2's confirmation writes the same way (BolusManager).
        val secret = Hex.encodeHexString(Bytes.getSecureRandom10Bytes())
        context.getSharedPreferences("WearX2", Context.MODE_PRIVATE).edit()
            .putString("initiateBolusSecret", secret).commit()
        sendSignedBolus(InitiateConfirmedBolusSerializer.toBytes(secret, request))
    }
}
