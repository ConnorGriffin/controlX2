package com.harmonichq.watch

import com.harmonichq.bolus.BolusQuotes
import com.harmonichq.bolus.BolusRequests
import com.harmonichq.bolus.Quote
import com.harmonichq.glucose.FeedState
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.glucose.GlucoseReading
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
        override fun send(message: Map<String, Any>) {
            if (throwsOnce.remove(message["type"])) throw IllegalStateException("Garmin Connect refused ${message["type"]}")
            sent += message
        }
    }

    private val garmin = FakeGarmin()
    private val pump = FakePump()
    private val feed = object : GlucoseFeed {
        override fun latest(): GlucoseReading? = null
        override fun since(sinceMs: Long) = emptyList<GlucoseReading>()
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
}
