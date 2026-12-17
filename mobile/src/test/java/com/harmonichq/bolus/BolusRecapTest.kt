package com.harmonichq.bolus

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.glucose.GlucoseReading
import com.harmonichq.glucose.Trend
import com.harmonichq.ui.now.NowLink
import com.harmonichq.ui.now.NowState
import com.harmonichq.ui.pump.PumpLink
import com.harmonichq.ui.pump.PumpStatus
import com.harmonichq.ui.shell.HarmonicApp
import com.jwoglom.controlx2.presentation.DataStore
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.BolusCalcDataSnapshotResponse
import com.jwoglom.pumpx2.pump.messages.response.currentStatus.LastBGResponse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.ZoneOffset

/**
 * The Bolus panel's numbers as ControlX2's calculator works them out, from the Bolus step to the
 * recap: the carbs line, the dose and the recap's dose are the calculator's. Every value is made up.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xhdpi")
class BolusRecapTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val nowMs = 1_800_000_000_000L

    /**
     * Now over ControlX2's calculator: the pump's carb ratio [carbRatio] in thousandths of a gram
     * per unit, target 110, 1 U per 40, nothing on board, and no reading, so the dose is for the
     * carbs alone.
     */
    private fun open(carbRatio: Long) {
        val ds = DataStore()
        ds.bolusCalcDataSnapshot.value = BolusCalcDataSnapshotResponse(false, 0, 0, 120, 110, 40, true, carbRatio, 25_000, 0, false, false, false)
        ds.bolusCalcLastBG.value = LastBGResponse(0, 0, 0)
        val quotes = ControlX2Quotes(ds, { _, _ -> }, { 0L })
        val now = object : NowLink, BolusQuotes by quotes {
            override val state = NowState(nowMs = nowMs, zone = ZoneOffset.UTC, bolusAllowed = true)
            override fun refresh() {}
            override suspend fun bolus(tenths: Int, carbs: Int) = error("not sent")
            override suspend fun check(bolusId: String) = error("not sent")
            override suspend fun cancel(bolusId: String) = error("not sent")
            override suspend fun logCarbs(grams: Int) = error("not sent")
        }
        val pump = object : PumpLink by PumpLink.None {
            override val status = PumpStatus(connected = true, onBoard = 0.0)
        }
        rule.setContent { HarmonicApp(pump = pump, now = now) { Text("ControlX2 screens") } }
    }

    /**
     * Types [carbs] grams: the Bolus step's dose is [units], and on the recap the carbs line and
     * the dose under it are [units] too, with the pump's carb ratio [ratio].
     */
    private fun recap(carbs: Int, ratio: String, units: String) {
        rule.onNodeWithText("Bolus").performClick()
        rule.onNode(hasSetTextAction() and hasText("Carbs", substring = true)).performTextInput("$carbs")
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()
        rule.onNodeWithText(units).assertIsDisplayed()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("$carbs g, 1 U per $ratio g").assertIsDisplayed()
        rule.onAllNodesWithText(units).assertCountEquals(2)
    }

    @Test
    fun oneGramAtOneUnitPerEightGramsIsATenth() {
        open(carbRatio = 8_000)
        // 1 ÷ 8 = 0.125 U: 0.1 for the carbs, 0.1 to deliver.
        recap(carbs = 1, ratio = "8", units = "0.1 U")
    }

    @Test
    fun aMealAtOneUnitPerEightGrams() {
        open(carbRatio = 8_000)
        // 45 ÷ 8 = 5.625 U.
        recap(carbs = 45, ratio = "8", units = "5.6 U")
    }

    @Test
    fun aSnackAtOneUnitPerTwelveGrams() {
        open(carbRatio = 12_000)
        // 12 ÷ 12 = 1 U.
        recap(carbs = 12, ratio = "12", units = "1.0 U")
    }

    @Test
    fun aFractionalCarbRatio() {
        open(carbRatio = 7_500)
        // 30 ÷ 7.5 = 4 U.
        recap(carbs = 30, ratio = "7.5", units = "4.0 U")
    }
}
