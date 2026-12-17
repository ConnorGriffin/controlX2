package com.harmonichq.data

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** An answer that fails is asked again on its own, so a screen is not left empty for good. */
@OptIn(ExperimentalCoroutinesApi::class)
class AsksTest {
    @Test
    fun aFailedAnswerIsAskedAgainLaterEachTimeUntilItLands() = runTest {
        var runs = 0
        var landed = false
        Asks(backgroundScope) {
            runs++
            if (runs < 3) error("the engine is not ready")
            landed = true
        }
        runCurrent()
        assertEquals(1, runs)
        // The first wait is 5 s.
        advanceTimeBy(5_001)
        assertEquals(2, runs)
        // The second wait is twice the first.
        advanceTimeBy(9_000)
        assertEquals(2, runs)
        advanceTimeBy(1_001)
        assertEquals(3, runs)
        assertEquals(true, landed)
        // Once it lands, nothing more is asked.
        advanceTimeBy(600_000)
        assertEquals(3, runs)
    }
}
