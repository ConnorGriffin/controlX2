package com.harmonichq.bolus

import org.junit.Assert.assertEquals
import org.junit.Test

/** A quote in hundredths from the calculator's units. Every number is made up. */
class QuoteTest {
    private fun quote(total: Double, fromCarbs: Double, fromBloodSugar: Double) =
        Quote.of(45, 212, total, fromCarbs, fromBloodSugar, carbRatio = 10_000, target = 110, correctionFactor = 34)

    /** Carbs plus correction minus on board, as the recap shows them, and the dose. */
    private fun Quote.lines() = listOf(forCarbs, forBloodSugar, onBoard, hundredths)

    @Test
    fun theRecapIsTheCalculatorsLines() {
        // 4.5 for the carbs, 3.0 for the blood sugar, 0.8 on board taken off: 6.7.
        assertEquals(listOf(450, 300, -80, 670), quote(total = 6.7, fromCarbs = 4.5, fromBloodSugar = 3.0).lines())
    }

    @Test
    fun theDoseIsRoundedDownToTheHundredth() {
        assertEquals(679, quote(total = 6.799, fromCarbs = 4.5, fromBloodSugar = 3.0).hundredths)
        assertEquals(670, quote(total = 6.699999999999, fromCarbs = 4.5, fromBloodSugar = 3.0).hundredths)
    }

    @Test
    fun onBoardIsOnlyWhatTheCalculatorTookOff() {
        // A correction of 0.5 that 3.0 on board covers: the dose is the carbs', and 0.5 of it was taken off.
        assertEquals(listOf(450, 50, -50, 450), quote(total = 4.5, fromCarbs = 4.5, fromBloodSugar = 0.5).lines())
    }

    @Test
    fun theLinesAddUpToTheDose() {
        for (q in listOf(
            quote(total = 2.67, fromCarbs = 2.67, fromBloodSugar = 0.0),
            quote(total = 3.676, fromCarbs = 2.5, fromBloodSugar = 1.176),
            quote(total = 3.5, fromCarbs = 4.5, fromBloodSugar = -1.0),
            quote(total = 0.0, fromCarbs = 0.5, fromBloodSugar = -2.0),
        )) {
            assertEquals(q.hundredths, q.forCarbs + q.forBloodSugar + q.onBoard)
            assertEquals(true, q.onBoard <= 0)
        }
    }
}
