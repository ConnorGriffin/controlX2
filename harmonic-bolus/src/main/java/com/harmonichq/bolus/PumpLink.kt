package com.harmonichq.bolus

import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest

/**
 * The pump, as the bolus layer reaches it. In the app this is ControlX2's pump
 * connection; in the tests it is a fake pump. Its replies come back through
 * [BolusRequests.onPumpMessage].
 */
interface PumpLink {
    /** True while the pump is connected and answering. */
    val connected: Boolean

    /** True while the app allows actions that affect insulin delivery. */
    val bolusAllowed: Boolean

    /** True while ControlX2 holds a bolus of its own waiting for the user's confirmation. */
    val controlX2Pending: Boolean

    /** The connected pump's serial, or null when none is known. A bolus number means something only on its own pump. */
    val pumpSid: Int?

    /** The pump's API version, which picks the right last-bolus message. */
    val apiVersion: ApiVersion

    /** Sends a message that cannot deliver insulin. */
    fun send(message: Message)

    /** Sends the one message that delivers insulin. */
    fun sendBolus(request: InitiateBolusRequest)
}
