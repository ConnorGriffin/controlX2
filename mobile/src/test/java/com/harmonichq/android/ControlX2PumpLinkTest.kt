package com.harmonichq.android

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.ui.pump.Pairing
import com.harmonichq.ui.pump.ProfileSegment
import com.harmonichq.ui.pump.PumpProfile
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.screens.PumpSetupStage
import com.jwoglom.controlx2.shared.MessagePaths
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.pumpx2.pump.PumpState
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.builders.IDPManager
import com.jwoglom.pumpx2.pump.messages.models.NotificationBundle
import com.jwoglom.pumpx2.pump.messages.models.PairingCodeType
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.AlertStatusResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSegmentResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.IDPSettingsResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.ProfileStatusResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * Harmonic's pump link over ControlX2's state, with a fake message bus: nothing here reaches a
 * pump or the comm service. Every value is made up.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class ControlX2PumpLinkTest {
    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val prefs = Prefs(context)
    private val ds = DataStore()
    private val sent = mutableListOf<Pair<String, String>>()
    private val asked = mutableListOf<List<Message>>()
    private val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }

    private fun link() = ControlX2PumpLink(
        context, ds, owner,
        sendMessage = { path, bytes -> sent += path to String(bytes) },
        sendPumpCommands = { _: SendType, msgs -> asked += msgs },
        cartridgeFills = MutableLiveData(emptyList<HistoryLogItem>()),
    )

    /** Mid-pairing in ControlX2: the pump finder running, the pump not yet set up. */
    private fun finderRunning() {
        prefs.setPumpSetupComplete(false)
        prefs.setPumpFinderServiceEnabled(true)
    }

    @Test
    fun readsWhatThePumpReported() {
        val link = link()
        ds.pumpConnected.value = true
        ds.cartridgeRemainingUnits.value = 18
        ds.batteryPercent.value = 78
        ds.controlIQEnabled.value = true
        ds.notificationBundle.value = NotificationBundle().add(AlertStatusResponse(AlertStatusResponse.AlertResponseType.LOW_INSULIN_ALERT.withBit()))

        val s = link.status
        assertTrue(s.connected)
        assertEquals(18, s.insulinLeft)
        assertEquals(78, s.battery)
        assertEquals(true, s.controlIQ)
        assertEquals(listOf("Low insulin"), s.alerts.map { it.name })
        assertTrue(s.insulinLow)
        assertFalse(s.batteryLow)
        assertTrue(s.needsAttention)
    }

    @Test
    fun readsTheActiveProfileInThePumpsOwnUnits() {
        val link = link()
        var idp = IDPManager()
            .processMessage(ProfileStatusResponse(1, 0, -1, -1, -1, -1, -1, 0))
            .processMessage(IDPSettingsResponse(0, "Weekday", 2, 300, 10000, true))
        idp = IDPManager(idp)
            .processMessage(IDPSegmentResponse(0, 1, 240, 1800, 8000L, 110, 30, 0))
            .processMessage(IDPSegmentResponse(0, 0, 0, 800, 10000L, 110, 34, 0))
        ds.idpManager.value = IDPManager(idp)

        assertEquals(
            PumpProfile("Weekday", listOf(ProfileSegment(0, 800, 10000L, 34), ProfileSegment(240, 1800, 8000L, 30))),
            link.status.profile,
        )
    }

    @Test
    fun refreshAsksOnlyAConnectedPump() {
        val link = link()
        link.refresh()
        assertTrue(asked.isEmpty())
        ds.pumpConnected.value = true
        link.refresh()
        assertTrue(asked.isNotEmpty())
    }

    @Test
    fun aCodeGoesToThePumpTheFinderFound() {
        finderRunning()
        val link = link()
        ds.pumpFinderPumps.value = listOf("tslim X2 ***000" to "00:00:00:00:00:01")
        ds.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SELECT_PUMP

        link.pair("417256", long = false)

        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "417256"), sent)
        assertEquals("00:00:00:00:00:01", prefs.pumpFinderPumpMac())
        assertEquals(PairingCodeType.SHORT_6CHAR.label, prefs.pumpFinderPairingCodeType())
        assertEquals(PumpSetupStage.WAITING_PUMP_FINDER_CLEANUP, ds.pumpSetupStage.value)
        assertEquals(Pairing.Connecting, link.pairing)
    }

    @Test
    fun aCodeTypedBeforeThePumpIsFoundWaitsForIt() {
        finderRunning()
        val link = link()
        ds.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SEARCHING_FOR_PUMPS

        link.pair("417256", long = false)
        assertTrue(sent.isEmpty())

        ds.pumpFinderPumps.value = listOf("tslim X2 ***000" to "00:00:00:00:00:01")
        ds.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SELECT_PUMP
        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "417256"), sent)
    }

    @Test
    fun aPumpAskingForACodeGetsItStraightAway() {
        prefs.setPumpSetupComplete(true)
        val link = link()
        ds.pumpSetupStage.value = PumpSetupStage.PUMPX2_WAITING_FOR_PAIRING_CODE
        link.pair("417256", long = false)
        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "417256"), sent)
    }

    @Test
    fun pairingAgainForgetsThePumpAndResumesAfterTheRestart() {
        prefs.setPumpSetupComplete(true)
        prefs.setPumpFinderServiceEnabled(false)
        ds.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_CONNECTED
        link().pair("a1b2c3d4e5f6g7h8", long = true)

        assertEquals(listOf(MessagePaths.TO_SERVER_APP_RELOAD to ""), sent)
        assertFalse(prefs.pumpSetupComplete())
        assertTrue(prefs.pumpFinderServiceEnabled())
        assertEquals("a1b2c3d4e5f6g7h8", PumpState.getPairingCode(context))
        assertEquals(PairingCodeType.LONG_16CHAR.label, prefs.pumpFinderPairingCodeType())

        // The app restarts: a fresh DataStore, and the finder finds the pump.
        sent.clear()
        val fresh = DataStore()
        val after = ControlX2PumpLink(context, fresh, owner, { p, b -> sent += p to String(b) }, { _, _ -> }, MutableLiveData(emptyList()))
        assertEquals(Pairing.Connecting, after.pairing)
        fresh.pumpFinderPumps.value = listOf("tslim X2 ***000" to "00:00:00:00:00:01")
        fresh.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SELECT_PUMP
        assertEquals(listOf(MessagePaths.TO_SERVER_SET_PAIRING_CODE to "a1b2c3d4e5f6g7h8"), sent)
    }

    @Test
    fun aRejectedCodeIsCodeDidNotWork() {
        finderRunning()
        val link = link()
        ds.pumpFinderPumps.value = listOf("tslim X2 ***000" to "00:00:00:00:00:01")
        ds.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SELECT_PUMP
        link.pair("417256", long = false)
        ds.pumpSetupStage.value = PumpSetupStage.PUMPX2_INVALID_PAIRING_CODE
        assertEquals(Pairing.CodeDidNotWork, link.pairing)
    }

    @Test
    fun anAcceptedCodeFinishesSetUp() {
        finderRunning()
        val link = link()
        ds.pumpFinderPumps.value = listOf("tslim X2 ***000" to "00:00:00:00:00:01")
        ds.pumpSetupStage.value = PumpSetupStage.PUMP_FINDER_SELECT_PUMP
        link.pair("417256", long = false)
        ds.pumpSetupStage.value = PumpSetupStage.PUMPX2_PUMP_CONNECTED
        assertEquals(Pairing.Paired, link.pairing)
        assertTrue(prefs.pumpSetupComplete())
    }

    @Test
    fun alertNamesReadAsWords() {
        assertEquals("Low insulin", ControlX2PumpLink.alertName("LOW_INSULIN_ALERT2"))
        assertEquals("Low power", ControlX2PumpLink.alertName("LOW_POWER_ALERT"))
        assertEquals("CGM error", ControlX2PumpLink.alertName("CGM_ERROR3"))
    }
}
