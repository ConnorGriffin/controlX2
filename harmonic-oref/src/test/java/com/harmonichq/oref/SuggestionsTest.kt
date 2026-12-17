package com.harmonichq.oref

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/** When a suggestion starts, updates, ends, is dismissed and is delivered, with oref0's answers made up. */
class SuggestionsTest {
    private val now = Instant.parse("2026-03-10T22:00:00Z")
    private val inputs = Oref0Inputs(now, emptyList(), emptyList(), emptyList(), emptyList(), PumpProfile(emptyList(), 5.0), Oref0Settings(10.0, 4.0))
    private var units = 0.3
    private var error: String? = null
    private var asked = 0
    private var ids = 0
    private val s = Suggestions(ask = { asked++; answer(units, error) }, newId = { "id${++ids}" })

    private fun moment(on: Boolean = true, sleep: Boolean = false, connected: Boolean = true, busy: Boolean = false, inputs: Oref0Inputs? = this.inputs) =
        Moment(now, on, sleep, connected, busy, inputs)

    private fun at(m: Moment = moment()) = runBlocking { s.at(m) }

    @Test fun aSuggestionStartsAtTheSmallestStepAndUpdatesInPlace() {
        units = 0.05
        val started = at() as Change.Started
        assertEquals(5, started.live.hundredths)
        units = 0.35
        val updated = at() as Change.Updated
        assertEquals(started.live.runId, updated.live.runId)
        assertTrue(updated.live.id != started.live.id)
        assertEquals(35, updated.live.hundredths)
    }

    @Test fun itEndsWhenOref0SuggestsNothingOrAnError() {
        at()
        units = 0.0
        assertTrue(at() is Change.Ended)
        assertNull(s.live)
        assertEquals(Change.Nothing, at())
        units = 0.3
        at()
        error = "BG data is too old"
        assertTrue(at() is Change.Ended)
    }

    @Test fun nothingIsAskedWhileSomethingStopsASuggestion() {
        for (m in listOf(moment(on = false), moment(sleep = true), moment(connected = false), moment(busy = true), moment(inputs = null))) {
            assertEquals(Change.Nothing, at(m))
        }
        assertEquals(0, asked)
    }

    /** Control-IQ's Sleep starting ends a live suggestion. */
    @Test fun sleepEndsALiveOne() {
        at()
        assertTrue(at(moment(sleep = true)) is Change.Ended)
    }

    @Test fun dismissHidesTheRunUntilItEnds() {
        val first = (at() as Change.Started).live
        assertTrue(s.dismiss(first.id))
        val next = (at() as Change.Updated).live
        assertTrue(next.dismissed)
        assertNull("a dismissed suggestion cannot be delivered", s.take(next.id))
        units = 0.0
        at()
        units = 0.3
        val again = at() as Change.Started
        assertTrue(!again.live.dismissed)
    }

    @Test fun deliverTakesOnlyTheAmountOnScreen() {
        val first = (at() as Change.Started).live
        units = 0.4
        val second = (at() as Change.Updated).live
        assertNull("a new reading changed it", s.take(first.id))
        assertEquals(40, s.take(second.id)!!.hundredths)
        assertNull("delivering ends the run", s.live)
    }

    /** Heading to is oref0's eventual BG; the forecast drawn is the one that ends there, an hour of it. */
    @Test fun theForecastIsTheOneEndingAtHeadingTo() {
        val uam = (0..30).map { 150.0 + it }
        val cob = (0..30).map { 150.0 - it }
        val a = answer(0.3, null).copy(eventualBg = 120.0, predictions = Predictions(iob = listOf(150.0), zeroTemp = null, cob = cob, uam = uam))
        val f = Suggestions.forecast(a, now)
        assertEquals(13, f.size)
        assertEquals(now.toEpochMilli() + 60 * 60_000L, f.last().first)
        assertEquals(138, f.last().second)
    }

    private fun answer(units: Double, error: String?) = Oref0Suggestion(
        smbUnits = units, reason = "", eventualBg = 172.0, predictions = Predictions(null, null, null, null),
        insulinReq = 0.62, bg = 142.0, iob = 2.45, cob = 0.0, informationalTempBasal = null, error = error, log = emptyList(),
    )
}
