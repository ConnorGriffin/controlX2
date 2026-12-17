package com.harmonichq.bolus

import org.junit.Assert.assertEquals
import org.junit.Test

/** A quote in tenths from the calculator's units. Every number is made up. */
class QuoteTest {
    private fun quote(total: Double, fromCarbs: Double, fromBloodSugar: Double) =
        Quote.of(45, 212, total, fromCarbs, fromBloodSugar, carbRatio = 10_000, target = 110, correctionFactor = 34)

    @Test
    fun theRecapAddsUpToTheDose() {
        val q = quote(total = 6.7, fromCarbs = 4.5, fromBloodSugar = 3.0)

        assertEquals(67, q.tenths)
        assertEquals(listOf(45, 30, -8), listOf(q.forCarbs, q.forBloodSugar, q.onBoard))
    }

    @Test
    fun theDoseIsRoundedDownToTheTenth() {
        assertEquals(67, quote(total = 6.79, fromCarbs = 4.5, fromBloodSugar = 3.0).tenths)
        assertEquals(67, quote(total = 6.6999999, fromCarbs = 4.5, fromBloodSugar = 3.0).tenths)
    }

    @Test
    fun onBoardThatCoversTheCorrectionTakesOffOnlyTheCorrection() {
        // The calculator gives the carbs alone when insulin on board is more than the correction.
        val q = quote(total = 4.5, fromCarbs = 4.5, fromBloodSugar = 1.2)

        assertEquals(listOf(45, 45, 12, -12), listOf(q.tenths, q.forCarbs, q.forBloodSugar, q.onBoard))
    }
}
