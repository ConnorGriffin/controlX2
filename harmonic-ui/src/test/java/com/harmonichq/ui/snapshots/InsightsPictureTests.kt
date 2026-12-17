package com.harmonichq.ui.snapshots

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.harmonichq.ui.components.Badge
import com.harmonichq.ui.components.Tab
import com.harmonichq.ui.insights.FakeInsights
import com.harmonichq.ui.insights.InsightsAnswers
import com.harmonichq.ui.insights.Made
import com.harmonichq.ui.shell.HarmonicApp
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Insights in every state the design lists, at the design's 360 x 780 dp, dark, each the size of
 * one phone in `mockups/now/`. Every number in them is made up.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xhdpi")
class InsightsPictureTests {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** u1-queue, right: the watched change, then the suggestions with the first open. */
    @Test fun insights_patternOpen() = insights(Made.patternFirst)
    /** u2-open, left: a setting suggestion open first; nothing watched, so no card above it. */
    @Test fun insights_settingOpen() = insights(Made.settingFirst)
    /** u2-open, right: the change being watched, while the engine does not yet accept End. */
    @Test fun insights_watchedChange() = insights(Made.patternFirst, watched = true)
    /** The watched change once the engine accepts End: End Trial at its foot. */
    @Test fun insights_watchedChangeCanEnd() = insights(Made.matured, watched = true)
    /** w1-working.png, left: before the engine's first answers, while it works, the ring and its words. */
    @Test fun insights_noAnswersYet() = insights(null, updating = true)
    /** No answers and nothing being worked out: the title and the gear alone. */
    @Test fun insights_empty() = insights(null)
    /** Older answers while newer ones are worked out: "Updating" beside the gear. */
    @Test fun insights_updating() = insights(Made.patternFirst, updating = true)
    /** u3-more, first: the list ends with Previous and Snoozed. */
    @Test fun insights_listEnd() = insights(Made.withLists) { rule.onNodeWithText("Snoozed").performScrollTo() }
    /** u3-more, second: every earlier Trial and its result. */
    @Test fun insights_previous() = insights(Made.withLists) { rule.onNodeWithText("Previous").performScrollTo().performClick() }
    /** u3-more, third: a snoozed suggestion with Until and Restore. */
    @Test fun insights_snoozed() = insights(Made.withLists) { rule.onNodeWithText("Snoozed").performScrollTo().performClick() }
    /** u3-more, fourth: a row held part way over the Snooze reveal. */
    @Test fun insights_swiping() = insights(Made.withLists) {
        rule.onNodeWithText("Snoozed").performScrollTo()
        rule.onNodeWithText("Highs after treating lows").performTouchInput { down(centerRight - Offset(20f, 0f)); moveBy(Offset(-300f, 0f)) }
    }
    /** u3-more, fifth: after the swipe, the bar with Undo. */
    @Test fun insights_snoozedBar() = insights(Made.withLists) {
        rule.onNodeWithText("Snoozed").performScrollTo()
        rule.onNodeWithText("Highs after treating lows").performTouchInput { swipeLeft() }
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(1_000)
    }

    private fun insights(answers: InsightsAnswers?, watched: Boolean = false, updating: Boolean = false, then: () -> Unit = {}) {
        rule.setContent {
            HarmonicApp(badges = mapOf(Tab.Day to Badge.Count(1)), insights = FakeInsights(answers).also { it.updating = updating })
        }
        rule.onNodeWithContentDescription("Insights").performClick()
        if (watched) rule.onNodeWithContentDescription("Watched change").performClick()
        then()
        if (rule.mainClock.autoAdvance) rule.waitForIdle()
        val name = Throwable().stackTrace.first { it.className == javaClass.name && it.methodName.startsWith("insights_") }.methodName
        val path = "src/test/snapshots/roborazzi/InsightsPictureTests/$name.png"
        File(path).parentFile?.mkdirs()
        rule.onRoot().captureRoboImage(filePath = path)
    }
}
