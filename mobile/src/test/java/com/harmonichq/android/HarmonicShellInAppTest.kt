package com.harmonichq.android

import android.content.Intent
import android.graphics.Color
import androidx.core.view.WindowCompat
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.jwoglom.controlx2.MainActivity
import com.jwoglom.controlx2.Prefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.annotation.Config

/**
 * Harmonic's shell inside the real app: ControlX2's activity, its theme and its launch intents.
 * The phone is in dark mode, set up as if a pump were paired, with the service off.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w360dp-h780dp-night-xhdpi")
class HarmonicShellInAppTest {
    @get:Rule
    val rule = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<android.content.Context>()

    private fun setUpAsPaired() = Prefs(context).apply {
        setTosAccepted(true)
        setPumpSetupComplete(true)
        setAppSetupComplete(true)
    }

    @Test
    fun theStatusBarIsHarmonicsAgainAfterLeavingControlX2() {
        setUpAsPaired()
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            rule.onNodeWithContentDescription("Settings").performClick()
            rule.onNodeWithText("ControlX2").performClick()
            rule.waitForIdle()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithText("Settings").assertExists()
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithContentDescription("Now").assertIsSelected()
            scenario.onActivity {
                @Suppress("DEPRECATION")
                assertEquals("status bar colour", Color.TRANSPARENT, it.window.statusBarColor)
                val bars = WindowCompat.getInsetsController(it.window, it.window.decorView)
                assertFalse("dark status bar icons on the dark canvas", bars.isAppearanceLightStatusBars)
            }
        }
    }

    @Test
    fun aShortcutLaunchIsHandledOnceNotAgainAfterRotation() {
        setUpAsPaired()
        val bolus = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_BOLUS)
        ActivityScenario.launch<MainActivity>(bolus).use { scenario ->
            rule.onNodeWithContentDescription("Now").assertDoesNotExist() // ControlX2 is open, with no tab bar
            scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            rule.onNodeWithContentDescription("Now").assertIsSelected()
            rule.onNodeWithContentDescription("Day").performClick()

            scenario.recreate() // what a rotation does

            rule.onNodeWithContentDescription("Day").assertIsSelected()
        }
    }

    @Test
    fun aShortcutTappedWhileTheAppIsOpenStillOpensControlX2() {
        setUpAsPaired()
        val app = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            rule.onNodeWithContentDescription("Now").assertIsSelected()
            app.newIntent(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_BOLUS))
            rule.onNodeWithContentDescription("Now").assertDoesNotExist()
        } finally {
            app.pause().stop().destroy()
        }
    }

    @Test
    fun aSecondShortcutAfterLeavingTheFirstStillOpensControlX2() {
        setUpAsPaired()
        val bolus = Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_BOLUS)
        val app = Robolectric.buildActivity(MainActivity::class.java, bolus).setup()
        try {
            rule.onNodeWithContentDescription("Now").assertDoesNotExist()
            app.get().onBackPressedDispatcher.onBackPressed()
            rule.onNodeWithContentDescription("Day").performClick()
            app.recreate()
            rule.onNodeWithContentDescription("Day").assertIsSelected()
            app.newIntent(Intent(context, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_BOLUS))
            rule.onNodeWithContentDescription("Now").assertDoesNotExist()
        } finally {
            app.pause().stop().destroy()
        }
    }
}
