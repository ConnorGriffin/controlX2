package com.harmonichq.ui.snapshots

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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
    /** Before the engine's first answers: the title and the gear, never a spinner. */
    @Test fun insights_noAnswersYet() = insights(null)

    private fun insights(answers: InsightsAnswers?, watched: Boolean = false) {
        rule.setContent {
            HarmonicApp(badges = mapOf(Tab.Day to Badge.Count(1)), insights = FakeInsights(answers)) { Text("ControlX2") }
        }
        rule.onNodeWithContentDescription("Insights").performClick()
        if (watched) rule.onNodeWithContentDescription("Watched change").performClick()
        rule.waitForIdle()
        val name = Throwable().stackTrace.first { it.className == javaClass.name && it.methodName.startsWith("insights_") }.methodName
        val path = "src/test/snapshots/roborazzi/InsightsPictureTests/$name.png"
        File(path).parentFile?.mkdirs()
        rule.onRoot().captureRoboImage(filePath = path)
    }
}
