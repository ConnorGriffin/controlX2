package com.harmonichq.ui.day

import com.harmonichq.ui.assertNoAutofillFields
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.ui.components.Tab
import com.harmonichq.ui.pump.FakePump
import com.harmonichq.ui.pump.Made
import com.harmonichq.ui.shell.HarmonicApp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xhdpi")
class DayPageTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun open(state: DayState): FakeDay {
        val link = FakeDay(state)
        rule.setContent { HarmonicApp(pump = FakePump(Made.connected), day = link) }
        rule.onNodeWithText(Tab.Day.title).performClick()
        rule.waitForIdle()
        return link
    }

    @Test fun opensOnTheLatestDayWithReadings() {
        val link = open(dayState())
        rule.onNodeWithText("Sun 25 May").assertExists()
        assertEquals(listOf(SUNDAY), link.opened)
    }

    @Test fun keepsTheDayOnScreenUntilThePickedOneIsAnswered() {
        val link = open(dayState())
        link.later[SUNDAY.minusDays(1)] = saturday()
        rule.onNodeWithText("Sun 25 May").performClick()
        rule.onNodeWithContentDescription("Sat 24 May").performClick()
        rule.waitForIdle()
        assertEquals(SUNDAY.minusDays(1), link.opened.last())
        rule.onNodeWithText("Sun 25 May").assertExists()
        rule.onNodeWithText("62.4", substring = true).assertExists()

        link.answerLater(SUNDAY.minusDays(1))
        rule.waitForIdle()
        rule.onNodeWithText("Sat 24 May").assertExists()
        rule.onNodeWithText("49.3", substring = true).assertExists()
    }

    @Test fun theTabCountsEveryQuestionLeft() {
        open(dayState(prompts = listOf(LOW_SAT, LOW_WED, RISE_THU)))
        rule.onNodeWithContentDescription("Day, 3 waiting").assertExists()
        rule.onNodeWithContentDescription("Lows, 2").assertExists()
        rule.onNodeWithContentDescription("Rises, 1").assertExists()
    }

    @Test fun answersOneLowAtATimeThenCloses() {
        val link = open(dayState(prompts = listOf(LOW_SAT, LOW_WED)))
        rule.onNodeWithText("Lows").performClick()
        rule.onNodeWithText("1 of 2").assertExists()
        rule.onNodeWithText("No").performClick()
        rule.onNodeWithText("2 of 2").assertExists()
        rule.onNodeWithText("Wed 21 May, 3:10 AM").assertExists()

        rule.onNodeWithText("Yes").performClick()
        rule.onNodeWithText("Next").assertIsNotEnabled()
        rule.onNodeWithContentDescription("Carbs, grams").performTextInput("15")
        rule.onNodeWithText("Next").assertIsEnabled().performClick()
        rule.waitForIdle()

        assertEquals(listOf(LOW_SAT to PromptAnswer.No, LOW_WED to PromptAnswer.Carbs(15)), link.answers)
        rule.onNodeWithText("2 of 2").assertDoesNotExist()
        rule.onNodeWithText("Lows").assertDoesNotExist()
        rule.onNodeWithContentDescription("Day").assertExists()
    }

    @Test fun aRiseHasNoFalseLow() {
        val link = open(dayState(prompts = listOf(RISE_THU)))
        rule.onNodeWithText("Rises").performClick()
        rule.onNodeWithText("False low").assertDoesNotExist()
        rule.onNodeWithText("Not sure").performClick()
        assertEquals(listOf(RISE_THU to PromptAnswer.NotSure), link.answers)
    }

    @Test fun theChartOpensFullScreenAndCloses() {
        open(dayState())
        rule.onNodeWithContentDescription("Open the chart").performClick()
        rule.onNodeWithText("Late bolus").assertExists()
        rule.onNodeWithText("Pump profile").assertExists()
        rule.onNodeWithContentDescription("Close").performClick()
        rule.onNodeWithText("Insulin").assertExists()
    }

    @Test fun aPreBolusIsItsOwnRowWithTheMinutesToItsMeal() {
        open(dayState(day = sunday(preBolus = 18)))
        rule.onNodeWithText("Pre-bolus").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("18 min").assertIsDisplayed()
    }

    @Test fun aPreBolusWithNoMealShowsNoMinutes() {
        open(dayState(day = sunday(preBolus = -1)))
        rule.onNodeWithText("Pre-bolus").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("18 min").assertDoesNotExist()
    }

    @Test fun theInsulinCardCountsSuggestedBolusesApartFromCorrection() {
        open(dayState(day = sunday(suggested = true)))
        rule.onNodeWithText("3.90").assertIsDisplayed()
        rule.onAllNodesWithText("Suggested").assertCountEquals(2)
        rule.onNodeWithText("0.30").assertIsDisplayed()
    }

    @Test fun aDayWithNoSuggestedBolusHasNoSuggestedPart() {
        open(dayState())
        rule.onNodeWithText("4.20").assertIsDisplayed()
        rule.onNodeWithText("Suggested").assertDoesNotExist()
    }

    @Test fun theGramsBoxIsNotAutofilled() {
        open(dayState(prompts = listOf(LOW_SAT)))
        rule.onNodeWithText("Lows").performClick()
        rule.onNodeWithText("Yes").performClick()
        rule.assertNoAutofillFields()
    }

    @Test fun beforeAnyAnswerDayIsTheBareTab() {
        open(DayState(today = SUNDAY))
        rule.onNodeWithContentDescription("Settings").assertExists()
        rule.onNodeWithText("Insulin").assertDoesNotExist()
        rule.onNodeWithContentDescription("Open the chart").assertDoesNotExist()
    }
}
