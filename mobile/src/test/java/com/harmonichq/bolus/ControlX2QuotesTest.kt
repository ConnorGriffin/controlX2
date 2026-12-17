package com.harmonichq.bolus

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.Resumed
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.pumpx2.pump.messages.Message
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.BolusCalcDataSnapshotRequest
import com.jwoglom.pumpx2.pump.messages.request.currentStatus.LastBGRequest
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Bolus panel's quotes, worked out by ControlX2's calculator. Every value is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class ControlX2QuotesTest {
    private val ds = DataStore()
    private val asked = mutableListOf<Message>()
    private var clockMs = 1_000_000L
    private val quotes = ControlX2Quotes(Resumed(), ds, { _, messages -> asked += messages }, { clockMs }, waitMs = 1_000)

    /** The pump's bolus settings: 1 U per 10 g, target 110, 1 U per 34 mg/dL, [onBoard] milliunits on board. */
    private fun pumpAnswers(onBoard: Long = 800) {
        ds.bolusCalcDataSnapshot.value = BolusCalcDataSnapshotResponse(
            false, 0, onBoard, 120, 110, 34, true, 10_000, 25_000, 0, false, false, false,
        )
        ds.bolusCalcLastBG.value = LastBGResponse(0, 0, 0)
    }

    @Test
    fun carbsPlusCorrectionMinusOnBoard() = runTest {
        pumpAnswers()

        val q = quotes.quote(carbs = 45, bloodSugar = 212)!!

        assertEquals(67, q.tenths)
        assertEquals(listOf(45, 30, -8), listOf(q.forCarbs, q.forBloodSugar, q.onBoard))
        assertEquals(Triple(10_000L, 110, 34), Triple(q.carbRatio, q.target, q.correctionFactor))
    }

    @Test
    fun withNoBloodSugarTheDoseIsForTheCarbsAlone() = runTest {
        pumpAnswers()

        val q = quotes.quote(carbs = 45, bloodSugar = null)!!

        assertEquals(listOf(45, 45, 0, -8), listOf(q.tenths, q.forCarbs, q.forBloodSugar, q.onBoard))
    }

    @Test
    fun aBloodSugarUnderTargetTakesOff() = runTest {
        pumpAnswers(onBoard = 0)

        val q = quotes.quote(carbs = 45, bloodSugar = 76)!!

        assertEquals(listOf(35, 45, -10, 0), listOf(q.tenths, q.forCarbs, q.forBloodSugar, q.onBoard))
    }

    @Test
    fun onBoardIsWhatThePumpReportsNotWhatMakesTheLinesAddUp() = runTest {
        pumpAnswers(onBoard = 0)

        val q = quotes.quote(carbs = 25, bloodSugar = 150)!!

        // 2.5 for the carbs and 1.18 for the blood sugar: 3.6 floored, 2.5 and 1.2 to the nearest tenth.
        assertEquals(listOf(36, 25, 12, 0), listOf(q.tenths, q.forCarbs, q.forBloodSugar, q.onBoard))
    }

    @Test
    fun aCorrectionOnBoardCoversIsHeldBackAndOnBoardStillShows() = runTest {
        pumpAnswers(onBoard = 3_000)

        val q = quotes.quote(carbs = 45, bloodSugar = 144)!!

        assertEquals(listOf(45, 45, 0, -30), listOf(q.tenths, q.forCarbs, q.forBloodSugar, q.onBoard))
    }

    @Test
    fun settingsAMinuteOldAreAskedForAgain() = runTest {
        pumpAnswers()
        clockMs += 61_000

        assertNull(quotes.quote(carbs = 45, bloodSugar = 212))

        assertTrue(asked.any { it is BolusCalcDataSnapshotRequest })
        assertTrue(asked.any { it is LastBGRequest })
    }

    @Test
    fun freshSettingsAreNotAskedForAgain() = runTest {
        pumpAnswers()
        clockMs += 30_000

        quotes.quote(carbs = 45, bloodSugar = 212)

        assertTrue(asked.isEmpty())
    }
}
