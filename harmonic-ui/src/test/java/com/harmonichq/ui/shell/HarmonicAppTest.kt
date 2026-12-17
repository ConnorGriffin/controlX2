package com.harmonichq.ui.shell

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.geometry.Offset
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.ui.components.Badge
import com.harmonichq.ui.components.HarmonicButton
import com.harmonichq.ui.components.HarmonicPanel
import com.harmonichq.ui.components.Tab
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xhdpi")
class HarmonicAppTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun open(openControlX2: Boolean = false) = rule.setContent {
        HarmonicApp(openControlX2 = openControlX2, badges = mapOf(Tab.Day to Badge.Count(1), Tab.Pump to Badge.Alert)) {
            Text("ControlX2 screens")
        }
    }

    private fun back() = rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }

    @Test
    fun opensIntoNowWithFiveTabs() {
        open()
        rule.onNodeWithContentDescription("Now").assertIsSelected()
        rule.onNodeWithContentDescription("Day, 1 waiting").assertExists()
        rule.onNodeWithContentDescription("Insights").assertExists()
        rule.onNodeWithContentDescription("Overview").assertExists()
        rule.onNodeWithContentDescription("Pump, needs attention").assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-night-xhdpi")
    fun aWideWindowPutsTheTabsOnARail() {
        open()
        rule.onNodeWithContentDescription("Now").assertIsSelected()
        rule.onNodeWithContentDescription("Pump, needs attention").performClick()
        rule.onNodeWithContentDescription("Pump, needs attention").assertIsSelected()
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Pump, needs attention").assertIsSelected()
    }

    @Test
    fun backFromAnotherTabReturnsToNowThenLeaves() {
        open()
        rule.onNodeWithContentDescription("Overview").performClick()
        rule.onNodeWithContentDescription("Overview").assertIsSelected()
        back()
        rule.onNodeWithContentDescription("Now").assertIsSelected()
        assertFalse(rule.activity.isFinishing)
        back()
        assertTrue(rule.activity.isFinishing)
    }

    @Test
    fun settingsOpensOverATabAndBackReturnsToIt() {
        open()
        rule.onNodeWithContentDescription("Insights").performClick()
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Settings").assertExists()
        rule.onNodeWithContentDescription("Insights").assertDoesNotExist() // no bottom bar on Settings
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Insights").assertIsSelected()
    }

    @Test
    fun controlX2OpensFromSettingsAndBackReturns() {
        open()
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("ControlX2").performClick()
        rule.onNodeWithText("ControlX2 screens").assertExists()
        back()
        rule.onNodeWithText("Settings").assertExists()
        back()
        rule.onNodeWithContentDescription("Now").assertIsSelected()
    }

    @Test
    fun aShortcutOpensControlX2Directly() {
        open(openControlX2 = true)
        rule.onNodeWithText("ControlX2 screens").assertExists()
        back()
        rule.onNodeWithContentDescription("Now").assertIsSelected()
    }

    @Test
    fun panelIgnoresATapOutsideAndClosesOnBack() {
        rule.setContent {
            var open by remember { mutableStateOf(true) }
            Box(Modifier.fillMaxSize()) {
                Text("Behind")
                HarmonicPanel(visible = open, title = "Log carbs", onClose = { open = false }) {
                    HarmonicButton("Log", onClick = {})
                }
            }
        }
        rule.onNodeWithText("Log carbs").assertExists()
        rule.onNodeWithText("Behind").performTouchInput { click(Offset(10f, 10f)) }
        rule.onNodeWithText("Log carbs").assertExists()
        back()
        rule.onNodeWithText("Log carbs").assertDoesNotExist()
        assertFalse(rule.activity.isFinishing)
    }

    /** How far the Overview tab's label ends above the bottom of the screen, in dp, with a system navigation bar [navigationBarDp] tall. */
    private fun labelAboveBottom(navigationBarDp: Int): Float {
        open()
        val density = rule.activity.resources.displayMetrics.density
        rule.runOnUiThread {
            val compose = rule.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, (navigationBarDp * density).toInt()))
                .build()
            ViewCompat.dispatchApplyWindowInsets(compose, insets)
        }
        rule.waitForIdle()
        val label = rule.onNodeWithText("Overview", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val screen = rule.onRoot().fetchSemanticsNode().boundsInRoot
        return (screen.bottom - label.bottom) / density
    }

    @Test
    fun withThreeButtonNavigationTheTabsSitRightAboveTheButtons() {
        // The buttons' bar is 48 dp; the room left for a gesture handle is not added above it.
        assertEquals(48f, labelAboveBottom(navigationBarDp = 48), 1f)
    }

    @Test
    fun withGestureNavigationTheTabsKeepTheirRoomForTheHandle() {
        assertEquals(20f, labelAboveBottom(navigationBarDp = 16), 1f)
    }
}
