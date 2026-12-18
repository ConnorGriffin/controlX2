package com.harmonichq.ui.dexcom

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.harmonichq.ui.notAutofilled
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.ui.now.FakeNow
import com.harmonichq.ui.now.NowState
import com.harmonichq.ui.pump.FakePump
import com.harmonichq.ui.shell.HarmonicApp
import com.harmonichq.ui.theme.HarmonicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant

/** Settings → Dexcom, driven through the shell as he would use it, against a fake account. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = "w360dp-h780dp-night-xhdpi")
class DexcomScreensTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** Now's clock, which the Dexcom page and Settings tell an age by: set when the shell opens. */
    private lateinit var now: FakeNow

    private fun open(dexcom: FakeDexcom) {
        now = FakeNow(NowState(nowMs = Instant.now().toEpochMilli()))
        rule.setContent { HarmonicApp(pump = FakePump(), now = now, dexcom = dexcom) }
    }

    private fun openDexcom(dexcom: FakeDexcom) {
        open(dexcom)
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Dexcom").performClick()
    }

    private fun typed(field: String) = rule.onNodeWithContentDescription(field).fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    @Test
    fun settingsShowsNotSignedIn() {
        open(FakeDexcom())
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Not signed in").assertExists()
    }

    @Test
    fun settingsShowsTheLastReadingsAge() {
        open(FakeDexcom(FakeDexcom.signedIn(minutesAgo = 3)))
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("3 min ago").assertExists()
    }

    @Test
    fun settingsShowsAWrongPassword() {
        open(FakeDexcom(DexcomAccount.WrongPassword(FakeDexcom.USERNAME)))
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Wrong password").assertExists()
    }

    @Test
    fun settingsHidesDexcomWhenItIsNotWiredUp() {
        rule.setContent { HarmonicApp(pump = FakePump()) }
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("Dexcom").assertDoesNotExist()
    }

    @Test
    fun theSignInFieldsStayAutofillable() {
        openDexcom(FakeDexcom())
        rule.onNodeWithContentDescription("Username").assert(!notAutofilled)
        rule.onNodeWithContentDescription("Password").assert(!notAutofilled)
    }

    @Test
    fun signInSendsTheUsernameAndPassword() {
        val dexcom = FakeDexcom()
        openDexcom(dexcom)
        rule.onNodeWithContentDescription("Username").performTextInput(FakeDexcom.USERNAME)
        rule.onNodeWithContentDescription("Password").performTextInput("made-up-1")
        rule.onNodeWithText("Sign in").performClick()
        assertEquals(listOf(FakeDexcom.USERNAME to "made-up-1"), dexcom.signIns)
        // While Dexcom answers, a second tap sends nothing.
        rule.onNodeWithText("Sign in").assertIsNotEnabled()
    }

    @Test
    fun signInWithAnEmptyBoxSendsNothing() {
        val dexcom = FakeDexcom()
        openDexcom(dexcom)
        rule.onNodeWithContentDescription("Username").performTextInput(FakeDexcom.USERNAME)
        rule.onNodeWithText("Sign in").performClick()
        assertEquals(emptyList<Pair<String, String>>(), dexcom.signIns)
    }

    @Test
    fun signedInShowsTheAccountAndLastReading() {
        val dexcom = FakeDexcom()
        val answer = FakeDexcom.signedIn(minutesAgo = 3) // timed before Now's clock is read
        openDexcom(dexcom)
        rule.onNodeWithContentDescription("Username").performTextInput(FakeDexcom.USERNAME)
        rule.onNodeWithContentDescription("Password").performTextInput("made-up-1")
        rule.onNodeWithText("Sign in").performClick()
        dexcom.answer(answer)
        rule.onNodeWithText("Account").assertExists()
        rule.onNodeWithText(FakeDexcom.USERNAME).assertExists()
        rule.onNodeWithText("Last reading").assertExists()
        rule.onNodeWithText("3 min ago").assertExists()
        rule.onNodeWithContentDescription("Password").assertDoesNotExist()
    }

    @Test
    fun signedInWithNoReadingYetSaysNoReading() {
        openDexcom(FakeDexcom(DexcomAccount.SignedIn(FakeDexcom.USERNAME, lastReading = null)))
        rule.onNodeWithText("No reading").assertExists()
    }

    @Test
    fun aWrongPasswordKeepsTheUsernameAndEmptiesThePassword() {
        val dexcom = FakeDexcom()
        openDexcom(dexcom)
        rule.onNodeWithText("Wrong password").assertDoesNotExist()
        rule.onNodeWithContentDescription("Username").performTextInput(FakeDexcom.USERNAME)
        rule.onNodeWithContentDescription("Password").performTextInput("made-up-1")
        rule.onNodeWithText("Sign in").performClick()
        dexcom.answer(DexcomAccount.WrongPassword(FakeDexcom.USERNAME))
        rule.onNodeWithText("Wrong password").assertExists()
        assertEquals(FakeDexcom.USERNAME, typed("Username"))
        assertEquals("", typed("Password"))
        rule.onNodeWithContentDescription("Password").assertIsFocused()

        // A second wrong password empties the box again, though the answer is the same.
        rule.onNodeWithContentDescription("Password").performTextInput("made-up-2")
        rule.onNodeWithText("Sign in").performClick()
        dexcom.answer(DexcomAccount.WrongPassword(FakeDexcom.USERNAME))
        assertEquals("", typed("Password"))
        assertEquals(2, dexcom.signIns.size)
    }

    @Test
    fun aLockedAccountSaysSoOnThePageAndInSettings() = refusal(DexcomAccount.AccountLocked(FakeDexcom.USERNAME), "Account locked")

    @Test
    fun anotherRefusalSaysSignInRefused() = refusal(DexcomAccount.SignInRefused(FakeDexcom.USERNAME), "Sign-in refused")

    /** Dexcom refuses the sign-in: its words in Settings and over the boxes, the username kept, the password emptied. */
    private fun refusal(answer: DexcomAccount, words: String) {
        val dexcom = FakeDexcom()
        openDexcom(dexcom)
        rule.onNodeWithContentDescription("Username").performTextInput(FakeDexcom.USERNAME)
        rule.onNodeWithContentDescription("Password").performTextInput("made-up-1")
        rule.onNodeWithText("Sign in").performClick()
        dexcom.answer(answer)
        rule.onNodeWithText(words).assertExists()
        rule.onNodeWithText("Wrong password").assertDoesNotExist()
        assertEquals(FakeDexcom.USERNAME, typed("Username"))
        assertEquals("", typed("Password"))
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText(words).assertExists()
    }

    @Test
    fun aRefusalFoundLaterOpensWithTheUsernameFilledIn() {
        openDexcom(FakeDexcom(DexcomAccount.WrongPassword(FakeDexcom.USERNAME)))
        rule.onNodeWithText("Wrong password").assertExists()
        assertEquals(FakeDexcom.USERNAME, typed("Username"))
    }

    @Test
    fun signOutReturnsToTheSignInBoxes() {
        val dexcom = FakeDexcom(FakeDexcom.signedIn())
        openDexcom(dexcom)
        rule.onNodeWithText("Sign out").performClick()
        assertEquals(1, dexcom.signOuts)
        rule.onNodeWithContentDescription("Username").assertExists()
        rule.onNodeWithText("Sign in").assertExists()
    }

    @Test
    fun aTypedUsernameIsNotKeptInSavedState() {
        val restore = StateRestorationTester(rule)
        restore.setContent { HarmonicTheme { DexcomPage(FakeDexcom(), Instant.now(), onBack = {}) } }
        rule.onNodeWithContentDescription("Username").performTextInput(FakeDexcom.USERNAME)
        rule.onNodeWithContentDescription("Password").performTextInput("made-up-1")
        restore.emulateSavedInstanceStateRestore()
        assertEquals("", typed("Username"))
        assertEquals("", typed("Password"))
    }

    @Test
    fun aStoppedFeedStillShowsTheOldReadingsAge() {
        val dexcom = FakeDexcom(FakeDexcom.signedIn(minutesAgo = 20).copy(readingsStopped = true))
        open(dexcom)
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithText("20 min ago").assertExists()
        rule.onNodeWithText("Dexcom").performClick()
        rule.onNodeWithText("20 min ago").assertExists()
    }

    @Test
    fun theDexcomPageAndSettingsKeepNowsClockMoving() {
        open(FakeDexcom(FakeDexcom.signedIn()))
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.waitForIdle()
        val inSettings = now.refreshes
        assertTrue(inSettings > 0)
        rule.onNodeWithText("Dexcom").performClick()
        rule.mainClock.advanceTimeBy(2_000)
        assertTrue(now.refreshes > inSettings)
    }

    @Test
    fun backReturnsToSettings() {
        openDexcom(FakeDexcom())
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Glossary").assertExists()
    }
}
