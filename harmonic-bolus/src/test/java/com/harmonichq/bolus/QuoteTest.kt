package com.harmonichq.bolus

import org.junit.Assert.assertEquals
import org.junit.Test

/** A quote in tenths from the calculator's units. Every number is made up. */
class QuoteTest {
    private fun quote(total: Double, fromCarbs: Double, correction: Double, onBoard: Double) =
        Quote.of(45, 212, total, fromCarbs, correction, onBoard, carbRatio = 10_000, target = 110, correctionFactor = 34)

    @Test
    fun theRecapIsTheCalculatorsLines() {
        val q = quote(total = 6.7, fromCarbs = 4.5, correction = 3.0, onBoard = -0.8)

        assertEquals(67, q.tenths)
        assertEquals(listOf(45, 30, -8), listOf(q.forCarbs, q.forBloodSugar, q.onBoard))
    }

    @Test
    fun theDoseIsRoundedDownToTheTenth() {
        assertEquals(67, quote(total = 6.79, fromCarbs = 4.5, correction = 3.0, onBoard = -0.8).tenths)
        assertEquals(67, quote(total = 6.6999999, fromCarbs = 4.5, correction = 3.0, onBoard = -0.8).tenths)
    }

    @Test
    fun theLinesNeedNotAddUpToTheDose() {
        // 2.5 for the carbs and 1.18 for the blood sugar: the dose floors to 3.6, the lines round to 2.5 and 1.2.
        val q = quote(total = 3.676, fromCarbs = 2.5, correction = 1.176, onBoard = 0.0)

        assertEquals(listOf(36, 25, 12, 0), listOf(q.tenths, q.forCarbs, q.forBloodSugar, q.onBoard))
    }
}
