package com.harmonichq.watch

import com.harmonichq.bolus.BolusQuotes
import com.harmonichq.bolus.BolusRequests
import com.harmonichq.bolus.Quote
import com.harmonichq.glucose.FeedState
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.glucose.GlucoseReading
import com.harmonichq.glucose.Trend
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.CurrentBolusStatusResponse
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import timber.log.Timber

/** The watch link's running: what it survives, and how it finds Garmin Connect again. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ConnectIqWatchTest {
    @get:Rule val tmp = TemporaryFolder()

    /** Garmin Connect, as the link sees it, with one watch unless told otherwise. */
    private class FakeGarmin : GarminConnect {
        var starts = 0
        var listens = 0
        var watches = 1
        var ready: () -> Unit = {}
        var gone: (String) -> Unit = {}
        var heard: (List<Any?>) -> Unit = {}
        val sent = mutableListOf<Map<String, Any>>()
        /** The types whose next send throws, as Connect IQ's sendMessage may. */
        val throwsOnce = mutableSetOf<String>()
        /** How many of the next sends do not reach the watch. */
        var fails = 0

        override fun start(ready: () -> Unit, gone: (String) -> Unit) {
            starts++
            this.ready = ready
            this.gone = gone
        }
        override fun stop() {}
        override fun listen(heard: (List<Any?>) -> Unit): Int {
            listens++
            this.heard = heard
            return watches
        }
        override fun send(message: Map<String, Any>, failed: () -> Unit) {
            if (fails > 0) { fails--; failed(); return }
            if (throwsOnce.remove(message["type"])) throw IllegalStateException("Garmin Connect refused ${message["type"]}")
            sent += message
        }
    }

    private val garmin = FakeGarmin()
    private val pump = FakePump()
    /** What the feed holds; the link reads them into each state. */
    private val readings = mutableListOf<GlucoseReading>()
    private val feed = object : GlucoseFeed {
        override fun latest(): GlucoseReading? = readings.lastOrNull()
        override fun since(sinceMs: Long) = readings.filter { it.timeMs >= sinceMs }
        override val changes = MutableStateFlow<GlucoseReading?>(null)
        override val state = MutableStateFlow(FeedState.WORKING)
    }
    private val quotes = BolusQuotes { carbs, bloodSugar ->
        Quote.of(carbs, bloodSugar, total = carbs / 10.0, fromCarbs = carbs / 10.0, fromBloodSugar = 0.0, carbRatio = 10_000, target = 110, correctionFactor = 50)
    }

    private fun TestScope.watch(): ConnectIqWatch {
        val requests = BolusRequests.open(tmp.newFolder(), pump)
        pump.phone = requests
        val startMs = System.currentTimeMillis()
        return ConnectIqWatch(garmin, { requests }, quotes, feed, pump, StandardTestDispatcher(testScheduler)) { startMs + testScheduler.currentTime }
    }

    private fun request(type: String, id: String, vararg fields: Pair<String, Any>) =
        hashMapOf<Any, Any>("v" to 2, "type" to type, "id" to id, "sentAt" to (System.currentTimeMillis() / 1000).toInt()).apply { putAll(fields) }

    private inline fun TestScope.running(block: ConnectIqWatch.() -> Unit) {
        val watch = watch()
        watch.start()
        runCurrent()
        try {
            watch.block()
        } finally {
            watch.stop()
        }
    }

    @Test fun `a message that fails leaves the link answering the next one`() = runTest {
        running {
            garmin.ready()
            runCurrent()
            pump.historyFails = true
            garmin.heard(listOf(request("bolus", "b1", "units" to 250, "carbs" to 30)))
            runCurrent()
            assertEquals("sent", garmin.sent.last { it["type"] == "result" }["outcome"])
            assertTrue(garmin.sent.none { it["type"] == "state" })

            pump.historyFails = false
            garmin.heard(listOf(request("quote", "q1", "carbs" to 45)))
            runCurrent()
            assertEquals(450, garmin.sent.last()["units"])
        }
    }

    @Test fun `an answer Garmin Connect refuses still has the state sent after it`() = runTest {
        running {
            garmin.ready()
            runCurrent()
            garmin.heard(listOf(request("bolus", "b1", "units" to 25, "carbs" to 0)))
            runCurrent()
            garmin.sent.clear()
            garmin.throwsOnce += "result"
            garmin.heard(listOf(request("cancel", "x1", "bolusId" to "b1")))
            runCurrent()
            // The watch learns how the cancel ended from the state and a check instead.
            assertTrue(garmin.sent.none { it["type"] == "result" })
            assertTrue(garmin.sent.any { it["type"] == "state" })
        }
    }

    private fun states() = garmin.sent.filter { it["type"] == "state" }

    /** Ready, heard from, its first state sent and set aside. */
    private fun TestScope.heardFrom() {
        garmin.ready()
        runCurrent()
        garmin.heard(listOf(request("refresh", "r1")))
        runCurrent()
        garmin.sent.clear()
    }

    @Test fun `new insulin on board is sent to the watch at once`() = runTest {
        running {
            heardFrom()
            pump.onBoardMilliunits = 5120
            advanceTimeBy(ConnectIqWatch.CHANGES_EVERY_MS + 1)
            assertEquals(5120, states().single()["iob"])
            advanceTimeBy(ConnectIqWatch.CHANGES_EVERY_MS * 3)
            assertEquals(1, states().size)
        }
    }

    @Test fun `the pump's last bolus, and the pump connecting or not, are sent at once`() = runTest {
        running {
            heardFrom()
            pump.lastBolus = PastBolus(1_800_000_100L, 2500)
            advanceTimeBy(ConnectIqWatch.CHANGES_EVERY_MS + 1)
            assertEquals(1, states().size)
            pump.connected = false
            advanceTimeBy(ConnectIqWatch.CHANGES_EVERY_MS + 1)
            assertEquals(false, states().last()["pump"])
            pump.connected = true
            advanceTimeBy(ConnectIqWatch.CHANGES_EVERY_MS + 1)
            assertEquals(true, states().last()["pump"])
        }
    }

    @Test fun `a bolus from the watch ending is sent at once`() = runTest {
        running {
            heardFrom()
            garmin.heard(listOf(request("bolus", "b1", "units" to 250, "carbs" to 0)))
            runCurrent()
            assertTrue(states().last().containsKey("bolus"))
            pump.finish()
            pump.phone.onPumpMessage(CurrentBolusStatusResponse(0, 0, 0, 0, 0, 0))
            advanceTimeBy(ConnectIqWatch.CHANGES_EVERY_MS + 1)
            assertTrue(!states().last().containsKey("bolus"))
        }
    }

    @Test fun `the pump is asked for insulin on board during a bolus too`() = runTest {
        running {
            heardFrom()
            garmin.heard(listOf(request("bolus", "b1", "units" to 250, "carbs" to 0)))
            runCurrent()
            val before = pump.asked
            advanceTimeBy(ConnectIqWatch.BOLUS_EVERY_MS + 1)
            assertEquals(before + 1, pump.asked)
        }
    }

    @Test fun `a state that does not reach the watch is sent again 5 seconds later, once`() = runTest {
        running {
            garmin.ready()
            runCurrent()
            garmin.fails = 2
            garmin.heard(listOf(request("refresh", "r1")))
            runCurrent()
            assertEquals(0, states().size)
            advanceTimeBy(ConnectIqWatch.RESEND_MS + 1)
            // The resend failed too: no third try before the minute's state.
            assertEquals(0, states().size)
            advanceTimeBy(ConnectIqWatch.RESEND_MS * 2)
            assertEquals(0, states().size)
            advanceTimeBy(ConnectIqWatch.STATE_EVERY_MS)
            assertEquals(1, states().size)
        }
    }

    @Test fun `the state keeps being sent after a send fails`() = runTest {
        running {
            garmin.ready()
            runCurrent()
            pump.historyFails = true
            garmin.heard(listOf(request("refresh", "r1")))
            advanceTimeBy(ConnectIqWatch.STATE_EVERY_MS + 1)
            assertTrue(garmin.sent.none { it["type"] == "state" })

            pump.historyFails = false
            advanceTimeBy(ConnectIqWatch.STATE_EVERY_MS + 1)
            assertTrue(garmin.sent.any { it["type"] == "state" })
        }
    }

    // Watch 16657cc, which worked with the phone before #32, showed no state with the phone after it:
    // a state on every reading to a watch app that is closed leaves the watch taking in none.
    @Test fun `a new reading is not sent to a watch app that has not spoken in 15 minutes`() = runTest {
        running {
            garmin.ready()
            runCurrent()
            advanceTimeBy(ConnectIqWatch.AWAKE_MS + ConnectIqWatch.STATE_EVERY_MS)

            feed.changes.value = GlucoseReading(System.currentTimeMillis(), 120, Trend.FLAT)
            runCurrent()
            assertTrue(garmin.sent.none { it["type"] == "state" })

            garmin.heard(listOf(request("refresh", "r1")))
            runCurrent()
            assertEquals("the watch asking gets the state", 1, garmin.sent.count { it["type"] == "state" })
        }
    }

    @Test fun `a new reading is sent at once to a watch app that spoke lately`() = runTest {
        running {
            heardFrom()
            feed.changes.value = GlucoseReading(System.currentTimeMillis(), 120, Trend.FLAT)
            runCurrent()
            assertEquals(1, garmin.sent.count { it["type"] == "state" })
        }
    }

    @Test fun `a state that does not reach a watch app gone quiet is not sent again`() = runTest {
        running {
            heardFrom()
            advanceTimeBy(ConnectIqWatch.AWAKE_MS - ConnectIqWatch.RESEND_MS / 2)
            garmin.sent.clear()
            garmin.fails = 1
            feed.changes.value = GlucoseReading(System.currentTimeMillis(), 120, Trend.FLAT)
            runCurrent()
            advanceTimeBy(ConnectIqWatch.RESEND_MS + 1)
            assertTrue(garmin.sent.none { it["type"] == "state" })
        }
    }

    @Test fun `Garmin Connect lost is tried again, waiting twice as long each time`() = runTest {
        running {
            garmin.gone("shut down")
            garmin.gone("not available")
            advanceTimeBy(ConnectIqWatch.RETRY_FIRST_MS + 1)
            assertEquals(2, garmin.starts)

            garmin.gone("not available")
            advanceTimeBy(ConnectIqWatch.RETRY_FIRST_MS + 1)
            assertEquals(2, garmin.starts)
            advanceTimeBy(ConnectIqWatch.RETRY_FIRST_MS)
            assertEquals(3, garmin.starts)

            // Ready again: it listens again, and the next loss waits the first wait.
            garmin.ready()
            runCurrent()
            assertEquals(1, garmin.listens)
            garmin.gone("shut down")
            advanceTimeBy(ConnectIqWatch.RETRY_FIRST_MS + 1)
            assertEquals(4, garmin.starts)
        }
    }

    @Test fun `with no watch known, Garmin Connect is asked again each minute`() = runTest {
        running {
            garmin.watches = 0
            garmin.ready()
            runCurrent()
            assertEquals(1, garmin.listens)

            garmin.watches = 1
            advanceTimeBy(ConnectIqWatch.STATE_EVERY_MS + 1)
            assertEquals(2, garmin.listens)
            advanceTimeBy(ConnectIqWatch.STATE_EVERY_MS * 3)
            assertEquals(2, garmin.listens)

            garmin.heard(listOf(request("refresh", "r1")))
            runCurrent()
            assertTrue(garmin.sent.any { it["type"] == "state" })
        }
    }

    /** The messages the link logs while [block] runs. */
    private inline fun logged(block: () -> Unit): List<String> {
        val lines = mutableListOf<String>()
        val tree = object : Timber.Tree() {
            override fun log(priority: Int, tag: String?, message: String, t: Throwable?) { lines += message }
        }
        Timber.plant(tree)
        try { block() } finally { Timber.uproot(tree) }
        return lines
    }

    @Test fun `each state sent is logged with how many readings it carries and the newest one's age, never a glucose value`() = runTest {
        val lines = logged {
            running {
                heardFrom()
                val reading = GlucoseReading(System.currentTimeMillis() - 3 * 60_000L, 187, Trend.FLAT)
                readings += reading
                feed.changes.value = reading
                runCurrent()
            }
        }
        assertTrue(lines.toString(), lines.any { it.startsWith("ConnectIqWatch: sending state") && "1 reading, newest 3 min old" in it })
        assertTrue(lines.toString(), lines.none { "187" in it })
    }

    @Test fun `a state dropped because Garmin Connect is not ready is logged`() = runTest {
        val lines = logged {
            running {
                heardFrom()
                garmin.gone("shut down")
                feed.changes.value = GlucoseReading(System.currentTimeMillis(), 120, Trend.FLAT)
                runCurrent()
            }
        }
        assertTrue(garmin.sent.isEmpty())
        assertTrue(lines.toString(), lines.any { it.startsWith("ConnectIqWatch: state") && "not sent: Garmin Connect not ready" in it })
    }

    @Test fun `each message from the watch and each listen are logged`() = runTest {
        val lines = logged {
            running {
                garmin.ready()
                runCurrent()
                garmin.heard(listOf(request("refresh", "r1")))
                runCurrent()
            }
        }
        assertTrue(lines.toString(), lines.any { it == "ConnectIqWatch: listening to 1 watch" })
        assertTrue(lines.toString(), lines.any { it == "ConnectIqWatch: heard refresh r1" })
    }
}
