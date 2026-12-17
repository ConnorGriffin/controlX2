package com.harmonichq.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import com.harmonichq.ui.pump.Pairing
import com.harmonichq.ui.pump.ProfileSegment
import com.harmonichq.ui.pump.PumpAlert
import com.harmonichq.ui.pump.PumpLink
import com.harmonichq.ui.pump.PumpProfile
import com.harmonichq.ui.pump.PumpStatus
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.pump.Severity
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.determinePumpModel
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.builders.PumpChallengeRequestBuilder
import com.jwoglom.pumpx2.pump.messages.models.KnownDeviceModel
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CGMStatusResponse
import timber.log.Timber
import java.time.Instant
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Harmonic's Pump tab and pairing, through ControlX2.
 *
 * Reading: [status] follows ControlX2's [DataStore], which its pump connection fills, and the
 * newest cartridge fill in its history log. [refresh] asks the pump for the Dashboard's reads
 * and walks ControlX2's profile reader ([IDPManager]) the way its Profiles screen does.
 *
 * Pairing drives ControlX2's own pairing: its pump finder, its [PumpSetupStage] and the
 * `set-pairing-code` message that `MainActivity` hands to `PairingCodeEntry`. Starting over is
 * ControlX2's "Forget pump", which restarts the app; the code is kept in [PumpState] across that
 * restart and sent once the pump finder finds the pump.
 */
class ControlX2PumpLink(
    private val context: Context,
    private val ds: DataStore,
    owner: LifecycleOwner,
    private val sendMessage: (String, ByteArray) -> Unit,
    private val sendPumpCommands: (SendType, List<Message>) -> Unit,
    cartridgeFills: LiveData<List<HistoryLogItem>>,
    private val now: () -> Instant = Instant::now,
) : PumpLink {
    override var status by mutableStateOf(PumpStatus())
        private set
    override var pairing by mutableStateOf(Pairing.Ready)
        private set

    private class Attempt(val code: String, val type: PairingCodeType) {
        var sent = false
    }

    private var attempt: Attempt? = null
    private var lastAttempt: Attempt? = null
    private val alertSeen = mutableMapOf<String, Instant>()
    private var cartridgeFilled: LocalDateTime? = null
    private val profileRequestsSent = mutableSetOf<String>()
    private val timeouts = Handler(Looper.getMainLooper())
    private val prefs get() = Prefs(context)

    init {
        fun watch(vararg data: LiveData<*>, then: () -> Unit) = data.forEach {
            @Suppress("UNCHECKED_CAST")
            (it as LiveData<Any?>).observe(owner) { then() }
        }
        watch(
            ds.pumpConnected, ds.pumpLastMessageTimestamp, ds.notificationBundle, ds.cartridgeRemainingUnits,
            ds.batteryPercent, ds.controlIQEnabled, ds.cgmStatusResponse, ds.idpManager,
        ) { read() }
        watch(ds.idpManager) { requestProfile() }
        cartridgeFills.observe(owner) { cartridgeFilled = it.firstOrNull()?.pumpTimeLocal(); read() }
        watch(ds.pumpSetupStage, ds.pumpFinderPumps, ds.pumpCriticalError) { advance() }

        // A pairing that restarted the app part way: the pump is not set up and its code is saved.
        val saved = PumpState.getPairingCode(context).orEmpty()
        if (!prefs.pumpSetupComplete() && prefs.pumpFinderServiceEnabled() && saved.isNotEmpty()) {
            val type = prefs.pumpFinderPairingCodeType()?.takeIf { it.isNotEmpty() }?.let { PairingCodeType.fromLabel(it) }
                ?: PairingCodeType.SHORT_6CHAR
            begin(Attempt(saved, type))
            advance()
        }
    }

    override fun refresh() {
        if (ds.pumpConnected.value != true) return
        sendPumpCommands(SendType.STANDARD, dashboardCommands)
        profileRequestsSent.clear()
        requestProfile()
    }

    override fun pair(code: String, long: Boolean) {
        val type = if (long) PairingCodeType.LONG_16CHAR else PairingCodeType.SHORT_6CHAR
        val processed = try {
            PumpChallengeRequestBuilder.processPairingCode(code, type)
        } catch (e: Exception) {
            Timber.w(e, "pair: code not in the pump's format")
            pairing = Pairing.CodeDidNotWork
            return
        }
        val a = Attempt(processed, type)
        begin(a)
        val stage = ds.pumpSetupStage.value
        when {
            // ControlX2's pump connection is up and the pump asked for a code.
            stage == PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE -> send(a)
            // The pump finder is already looking: the code goes once it has found the pump.
            prefs.pumpFinderServiceEnabled() && !prefs.pumpSetupComplete() && stage in FinderStages -> advance()
            else -> startOver(a)
        }
    }

    override fun tryAgain() {
        val a = lastAttempt ?: return
        startOver(Attempt(a.code, a.type).also(::begin))
    }

    private fun begin(a: Attempt) {
        attempt = a
        lastAttempt = a
        pairing = Pairing.Connecting
        timeouts.removeCallbacksAndMessages(null)
        timeouts.postDelayed({ if (attempt === a && pairing == Pairing.Connecting) pairing = Pairing.CouldNotConnect }, CONNECT_TIMEOUT_MS)
    }

    /** Follows ControlX2's pairing stage for the attempt under way. */
    private fun advance() {
        val a = attempt ?: return
        val stage = ds.pumpSetupStage.value
        when {
            stage == PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE -> {
                attempt = null
                pairing = Pairing.CodeDidNotWork
            }
            stage == PumpSetupStage.PUMPX2_PUMP_CONNECTED && a.sent -> {
                // What ControlX2's Pump Setup does on its Next.
                prefs.setPumpSetupComplete(true)
                attempt = null
                pairing = Pairing.Paired
            }
            stage == PumpSetupStage.PERMISSIONS_NOT_GRANTED || errorShown() -> pairing = Pairing.CouldNotConnect
            stage in FoundStages && !a.sent -> sendToFinder(a)
        }
    }

    /** ControlX2's rule for showing a pump error during setup: not a passing one, and seen often enough. */
    private fun errorShown(): Boolean {
        val e = ds.pumpCriticalError.value ?: return false
        return e.presentation.severity != Severity.TRANSIENT && e.occurrences >= e.presentation.occurrenceThreshold
    }

    /** What ControlX2's Pump Setup does when he picks the pump, its code type, and taps Pair. */
    private fun sendToFinder(a: Attempt) {
        val pumps = ds.pumpFinderPumps.value.orEmpty()
        if (pumps.isEmpty()) return
        val pump = pumps.firstOrNull { determinePumpModel(it.first) == KnownDeviceModel.TSLIM_X2 } ?: pumps.first()
        prefs.setPumpFinderPumpMac(pump.second)
        ds.setupDeviceName.value = pump.first
        prefs.setPumpFinderPairingCodeType(a.type.label)
        ds.setupPairingCodeType.value = a.type
        a.sent = true
        ds.pumpSetupStage.value = ds.pumpSetupStage.value?.nextStage(PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP)
        sendMessage(MessagePaths.TO_SERVER_SET_PAIRING_CODE, a.code.toByteArray())
    }

    private fun send(a: Attempt) {
        a.sent = true
        sendMessage(MessagePaths.TO_SERVER_SET_PAIRING_CODE, a.code.toByteArray())
    }

    /** ControlX2's "Forget pump", keeping the code to send after the restart it causes. */
    private fun startOver(a: Attempt) {
        prefs.setPumpSetupComplete(false)
        prefs.setPumpFinderPumpMac("")
        prefs.setPumpFinderServiceEnabled(true)
        prefs.setCurrentPumpSid(-1)
        PumpState.resetState(context)
        PumpState.setPairingCode(context, a.code)
        prefs.setPumpFinderPairingCodeType(a.type.label)
        sendMessage(MessagePaths.TO_SERVER_APP_RELOAD, ByteArray(0))
    }

    /** Sends the next round of ControlX2's profile reads, each request once per refresh. */
    private fun requestProfile() {
        if (ds.pumpConnected.value != true) return
        val manager = ds.idpManager.value ?: IDPManager()
        if (manager.isComplete) return
        val next = manager.nextMessages().filter { profileRequestsSent.add(it.cargo.contentToString()) }
        if (next.isNotEmpty()) sendPumpCommands(SendType.STANDARD, next)
    }

    private fun read() {
        val at = now()
        val alerts = ds.notificationBundle.value?.get().orEmpty().map { (it as? Enum<*>)?.name ?: it.toString() }
        alertSeen.keys.retainAll(alerts.toSet())
        alerts.forEach { alertSeen.getOrPut(it) { at } }
        val manager = ds.idpManager.value
        val active = if (manager?.isComplete == true) manager.activeProfile else null
        val cgm = ds.cgmStatusResponse.value
        status = PumpStatus(
            connected = ds.pumpConnected.value == true,
            asOf = ds.pumpLastMessageTimestamp.value,
            alerts = alerts.map { PumpAlert(alertName(it), alertSeen.getValue(it)) },
            insulinLeft = ds.cartridgeRemainingUnits.value,
            insulinLow = alerts.any { "INSULIN" in it || "CARTRIDGE" in it },
            battery = ds.batteryPercent.value,
            batteryLow = alerts.any { "POWER" in it || "BATTERY" in it },
            controlIQ = ds.controlIQEnabled.value,
            cartridgeFilled = cartridgeFilled,
            // ControlX2's sensor end: ten days from the session's start (MainActivity, CGMStatusResponse).
            sensorEnds = cgm?.takeIf { it.sessionState == CGMStatusResponse.SessionState.SESSION_ACTIVE }
                ?.let { pumpTimeToLocalTz(it.sensorStartedTimestampInstant).plus(10, ChronoUnit.DAYS) },
            profile = active?.let { p ->
                PumpProfile(
                    name = p.idpSettingsResponse.name,
                    segments = p.segments.orEmpty().sortedBy { it.profileStartTime }.map {
                        ProfileSegment(it.profileStartTime, it.profileBasalRate, it.profileCarbRatio, it.profileISF)
                    },
                )
            },
        )
    }

    companion object {
        /** How long Connecting waits for the pump before it says Couldn't connect. */
        const val CONNECT_TIMEOUT_MS = 90_000L

        /** ControlX2's stages while its pump finder is looking for a pump. */
        private val FinderStages = setOf(
            PumpSetupStage.WAITING_PUMP_FINDER_INIT,
            PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS,
            PumpSetupStage.PUMP_FINDER_SELECT_PUMP,
            PumpSetupStage.PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE,
            PumpSetupStage.PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE,
        )

        /** ControlX2's stages once its pump finder has found a pump and waits to be told which and with what code. */
        private val FoundStages = setOf(
            PumpSetupStage.PUMP_FINDER_SELECT_PUMP,
            PumpSetupStage.PUMP_FINDER_TSLIM_CHOOSE_PAIRING_CODE_TYPE,
            PumpSetupStage.PUMP_FINDER_TSLIM_ENTER_PAIRING_CODE,
        )

        /** An alert's name as the pump's message names it, in words: LOW_INSULIN_ALERT2 is "Low insulin". */
        fun alertName(raw: String): String {
            val words = raw.trimEnd { it.isDigit() }.removeSuffix("_ALERT").removeSuffix("_ALARM").split('_').filter { it.isNotEmpty() }
            return words.mapIndexed { i, w ->
                when {
                    w == "CGM" || w == "IQ" || w == "USB" -> w
                    i == 0 -> w.lowercase().replaceFirstChar { it.uppercase() }
                    else -> w.lowercase()
                }
            }.joinToString(" ")
        }
    }
}
