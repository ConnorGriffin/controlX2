package com.harmonichq.android

import androidx.lifecycle.MutableLiveData
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.Resumed
import com.harmonichq.bolus.BolusRequests
import com.harmonichq.bolus.Outcome
import com.harmonichq.bolus.PumpLink
import com.harmonichq.glucose.FeedState
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.glucose.GlucoseReading
import com.harmonichq.glucose.Trend
import com.harmonichq.ui.now.LastBolus
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.db.historylog.HistoryLogItem
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.controlx2.presentation.screens.sections.dashboardCommands
import com.jwoglom.controlx2.shared.util.SendType
import com.jwoglom.controlx2.shared.util.pumpTimeToLocalTz
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.helpers.Dates
import com.jwoglom.pumpx2.pump.messages.models.ApiVersion
import com.jwoglom.pumpx2.pump.messages.models.KnownApiVersion
import com.jwoglom.pumpx2.pump.messages.request.control.InitiateBolusRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBolusStatusV2Response
import com.jwoglom.pumpx2.pump.messages.response.historyLog.BolusDeliveryHistoryLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.shadows.ShadowLooper
import org.robolectric.annotation.Config

/** Now as the app feeds it: ControlX2's pump values, Dexcom's readings and the bolus layer. Every value is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ControlX2NowTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()
    private val ds = DataStore()
    private val asked = mutableListOf<Pair<SendType, List<Message>>>()
    private var clockMs = 1_700_000_000_000L
    private val feed = FakeFeed()
    private val boluses = MutableLiveData<List<HistoryLogItem>>()
    private var requests: BolusRequests? = null

    private val now by lazy {
        ControlX2Now(
            context, Resumed(), ds, { type, messages -> asked += type to messages }, boluses,
            feed = feed, requests = { requests }, quotes = { _, _ -> null }, clockMs = { clockMs },
        )
    }

    @Test
    fun showsWhatThePumpLastReported() {
        ds.pumpConnected.value = true
        ds.iobUnits.value = 2.4
        ds.basalRate.value = "0.85u"
        ds.lastBolusStatusResponse.value = LastBolusStatusV2Response(0, 7, 500_000_000L, 3_200, 0, 0, 0, 0, 3_200)

        val s = now.state
        assertTrue(s.pumpConnected)
        assertEquals(2.4, s.onBoard!!, 0.0)
        assertEquals(0.85, s.basal!!, 0.0)
        val at = pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(500_000_000L)).toEpochMilli()
        assertEquals(LastBolus(3_200, at), s.lastBolus)
    }

    @Test
    fun theChartsDotsAreThePumpsBoluses() {
        now
        boluses.value = listOf(bolusLog(500_000_000L, delivered = 3_200), bolusLog(500_003_600L, delivered = 0))

        val at = pumpTimeToLocalTz(Dates.fromJan12008EpochSecondsToDate(500_000_000L)).toEpochMilli()
        assertEquals(listOf(at), now.state.bolusTimesMs)
    }

    @Test
    fun readsTheDaysReadingsWhenANewOneComesIn() {
        now
        feed.readings = listOf(GlucoseReading(clockMs - 3 * 60_000L, 142, Trend.FLAT))
        feed.changes.value = feed.readings.last()
        // The day is read off the main thread, then shown on it.
        val until = System.currentTimeMillis() + 5_000
        while (now.state.readings.isEmpty() && System.currentTimeMillis() < until) ShadowLooper.idleMainLooper()

        assertEquals(feed.readings, now.state.readings)
        assertEquals(clockMs - ControlX2Now.DAY_MS, feed.askedSince)
    }

    @Test
    fun asksThePumpForItsValuesAtMostOnceAMinuteWhileConnected() {
        now.refresh()
        assertTrue("nothing is asked of a pump that is not connected", asked.isEmpty())

        ds.pumpConnected.value = true
        now.refresh()
        clockMs += 59_000
        now.refresh()
        assertEquals(listOf(SendType.STANDARD to dashboardCommands), asked)

        clockMs += 1_000
        now.refresh()
        assertEquals(2, asked.size)
    }

    @Test
    fun bolusIsOfferedOnlyWithControlX2sInsulinDeliveryActionsOn() {
        requests = BolusRequests.open(folder.newFolder(), Pump)
        Prefs(context).setInsulinDeliveryActions(false)
        now.refresh()
        assertFalse(now.state.bolusAllowed)

        Prefs(context).setInsulinDeliveryActions(true)
        now.refresh()
        assertTrue(now.state.bolusAllowed)
    }

    @Test
    fun withoutTheBolusLayerNothingIsSentOrOffered() = runBlocking {
        Prefs(context).setInsulinDeliveryActions(true)
        now.refresh()
        assertFalse(now.state.bolusAllowed)
        assertEquals(Outcome.NOT_SENT, now.bolus(67, 45).outcome)
        assertEquals(Outcome.NOT_LOGGED, now.logCarbs(20).outcome)
    }

    @Test
    fun aBolusGoesThroughTheBolusLayer() = runBlocking {
        requests = BolusRequests.open(folder.newFolder(), Pump)

        val answer = now.bolus(67, 45)

        assertEquals("a pump that is not connected is never sent a bolus", Outcome.NOT_SENT, answer.outcome)
        assertEquals(45, answer.carbs)
        assertNull(now.state.bolus)
    }

    private fun bolusLog(pumpTimeSec: Long, delivered: Int) = HistoryLogItem(
        BolusDeliveryHistoryLog(
            pumpTimeSec, pumpTimeSec, 7, 0, setOf(BolusDeliveryHistoryLog.BolusType.FOOD2),
            BolusDeliveryHistoryLog.BolusSource.GUI, 0, delivered, 0, 0, 0, delivered,
        ),
    )

    /** A pump that is not connected. */
    private object Pump : PumpLink {
        override val connected = false
        override val bolusAllowed = true
        override val controlX2Pending = false
        override val pumpSid: Int? = null
        override val apiVersion: ApiVersion = KnownApiVersion.API_V2_5.get()
        override fun send(message: Message) = error("not connected")
        override fun sendBolus(request: InitiateBolusRequest) = error("not connected")
    }

    private class FakeFeed : GlucoseFeed {
        var readings = emptyList<GlucoseReading>()
        var askedSince: Long? = null
        override fun latest() = readings.lastOrNull()
        override fun since(sinceMs: Long) = readings.also { askedSince = sinceMs }
        override val changes = MutableStateFlow<GlucoseReading?>(null)
        override val state = MutableStateFlow(FeedState.WORKING)
    }
}
