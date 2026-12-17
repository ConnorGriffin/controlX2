package com.harmonichq.ui.pump

import androidx.activity.ComponentActivity
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.ui.settings.ServiceState
import com.harmonichq.ui.settings.SettingsStatus
import com.harmonichq.ui.shell.HarmonicApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The Pump tab, pairing and Settings, driven through the shell as he would use them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xhdpi")
class PumpScreensTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun open(pump: FakePump, settings: SettingsStatus = SettingsStatus()) = rule.setContent {
        HarmonicApp(pump = pump, settings = settings) { Text("ControlX2 screens") }
    }

    private fun openPairPump(pump: FakePump) {
        open(pump)
        rule.onNodeWithContentDescription("Pump, needs attention").performClick()
        rule.onNodeWithText("Not connected").performClick()
        rule.onNodeWithText("Next").performClick()
    }

    private fun typed() = rule.onNodeWithContentDescription("Code").fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    @Test
    fun thePumpBadgeFollowsTheAlert() {
        val pump = FakePump(Made.connected)
        open(pump)
        rule.onNodeWithContentDescription("Pump").assertExists()
        pump.status = Made.lowInsulin
        rule.onNodeWithContentDescription("Pump, needs attention").performClick()
        rule.onNodeWithText("Low insulin").assertExists()
        pump.status = Made.connected
        rule.onNodeWithContentDescription("Pump").assertIsSelected()
        rule.onNodeWithText("Low insulin").assertDoesNotExist()
    }

    @Test
    fun thePumpTabAsksThePumpWhenItOpens() {
        val pump = FakePump(Made.connected)
        open(pump)
        assertEquals(0, pump.refreshes)
        rule.onNodeWithContentDescription("Pump").performClick()
        rule.waitForIdle()
        assertTrue(pump.refreshes >= 1)
    }

    @Test
    fun notConnectedKeepsTheLastValuesAndOpensPairing() {
        val pump = FakePump(Made.notConnected)
        open(pump)
        rule.onNodeWithContentDescription("Pump, needs attention").performClick()
        rule.onNodeWithText("As of 2:10 PM").assertExists()
        rule.onNodeWithText("142").assertExists()
        rule.onNodeWithText("Connection").assertDoesNotExist()
        rule.onNodeWithText("Not connected").performClick()
        rule.onNodeWithText("Before you pair").assertExists()
        rule.onNodeWithText("Next").performClick()
        rule.onNodeWithText("Pair pump").assertExists()
    }

    @Test
    fun theConnectionRowOpensPairingToo() {
        open(FakePump(Made.connected))
        rule.onNodeWithContentDescription("Pump").performClick()
        rule.onNodeWithText("Connected").performClick()
        rule.onNodeWithText("Before you pair").assertExists()
    }

    @Test
    fun theSixthDigitSendsTheCodeAndShowsConnecting() {
        val pump = FakePump(Made.notConnected)
        openPairPump(pump)
        rule.onNodeWithContentDescription("Code").performTextInput("41725")
        assertEquals(emptyList<Pair<String, Boolean>>(), pump.codes)
        rule.onNodeWithContentDescription("Code").performTextInput("6")
        assertEquals(listOf("417256" to false), pump.codes)
        rule.onNodeWithText("Connecting").assertExists()
        rule.onNodeWithText("16-character code").assertDoesNotExist()
    }

    @Test
    fun theLongCodeIsOneFieldSplitInFours() {
        val pump = FakePump(Made.notConnected)
        openPairPump(pump)
        rule.onNodeWithText("16-character code").performClick()
        rule.onNodeWithContentDescription("Code").performTextInput("a1b2-c3d4")
        rule.onNodeWithText("a1b2 c3d4").assertExists()
        rule.onNodeWithContentDescription("Code").performTextInput("e5f6g7h8")
        assertEquals(listOf("a1b2c3d4e5f6g7h8" to true), pump.codes)
    }

    @Test
    fun codeDidNotWorkClearsTheBoxes() {
        val pump = FakePump(Made.notConnected)
        openPairPump(pump)
        rule.onNodeWithContentDescription("Code").performTextInput("417256")
        pump.pairing = Pairing.CodeDidNotWork
        rule.onNodeWithText("Code didn't work").assertExists()
        assertEquals("", typed())
        rule.onNodeWithContentDescription("Code").performTextInput("123456")
        assertEquals(listOf("417256" to false, "123456" to false), pump.codes)
    }

    @Test
    fun couldNotConnectOffersTryAgain() {
        val pump = FakePump(Made.notConnected)
        openPairPump(pump)
        rule.onNodeWithContentDescription("Code").performTextInput("417256")
        pump.pairing = Pairing.CouldNotConnect
        rule.onNodeWithText("Couldn't connect").assertExists()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(1, pump.triedAgain)
    }

    @Test
    fun pairingReturnsToPump() {
        val pump = FakePump(Made.notConnected)
        openPairPump(pump)
        rule.onNodeWithContentDescription("Code").performTextInput("417256")
        pump.status = Made.connected
        pump.pairing = Pairing.Paired
        rule.onNodeWithContentDescription("Pump").assertIsSelected()
        rule.onNodeWithText("Connected").assertExists()
    }

    @Test
    fun aPairingThatRestartedTheAppOpensOnPairPump() {
        rule.setContent {
            HarmonicApp(openPairing = true, pump = FakePump(Made.notConnected, Pairing.Connecting)) { Text("ControlX2 screens") }
        }
        rule.onNodeWithText("Connecting").assertExists()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithContentDescription("Pump, needs attention").assertIsSelected()
    }

    @Test
    fun settingsRowsNotBuiltOpenNothingAndControlX2StillOpens() {
        open(FakePump(), SettingsStatus(tandemSource = ServiceState.Stopped("Not synced")))
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Not synced").assertExists()
        rule.onNodeWithText("Glossary").assertHasNoClickAction()
        rule.onNodeWithText("Send a problem report").assertHasNoClickAction()
        rule.onNodeWithText("ControlX2").performClick()
        rule.onNodeWithText("ControlX2 screens").assertExists()
    }
}
