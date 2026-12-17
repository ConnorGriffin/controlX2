package com.harmonichq.android

import com.harmonichq.glucose.FeedState
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.glucose.GlucoseReading
import com.harmonichq.glucose.Trend
import com.harmonichq.ui.dexcom.DexcomAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The Dexcom page's account, read from a fake glucose feed. Nothing here reaches Dexcom: signing in
 * and out are recorded, and the test answers for Dexcom by moving the feed.
 */
class GlucoseDexcomLinkTest {
    private class FakeFeed : GlucoseFeed {
        override val changes = MutableStateFlow<GlucoseReading?>(null)
        override val state = MutableStateFlow(FeedState.SIGNED_OUT)
        override fun latest() = changes.value
        override fun since(sinceMs: Long) = listOfNotNull(changes.value)
    }

    private val feed = FakeFeed()
    private var stored: String? = null
    private val signIns = mutableListOf<Pair<String, String>>()
    private var answer: (() -> Unit)? = null
    private var signOuts = 0

    private fun link() = GlucoseDexcomLink(
        feed = feed,
        storedUsername = { stored },
        signInWith = { u, p, answered -> signIns += u to p; answer = answered },
        signOutWith = { signOuts++ },
        scope = CoroutineScope(Dispatchers.Unconfined),
    )

    /** Made up. */
    private val reading = GlucoseReading(timeMs = 1_700_000_000_000L, mgdl = 142, trend = Trend.FLAT)

    @Test
    fun signedOutWhenNoAccountIsStored() {
        assertEquals(DexcomAccount.SignedOut(), link().account)
    }

    @Test
    fun signedInShowsTheStoredUsernameAndTheNewestReading() {
        stored = "pat.example"
        feed.state.value = FeedState.WORKING
        val link = link()
        assertEquals(DexcomAccount.SignedIn("pat.example", null), link.account)
        feed.changes.value = reading
        assertEquals(DexcomAccount.SignedIn("pat.example", Instant.ofEpochMilli(reading.timeMs)), link.account)
    }

    @Test
    fun aSignInIsUnderWayUntilDexcomAnswers() {
        val link = link()
        link.signIn("pat.example", "made-up-1")
        assertTrue(link.signingIn)
        // A second tap while Dexcom answers sends nothing.
        link.signIn("pat.example", "made-up-1")
        assertEquals(listOf("pat.example" to "made-up-1"), signIns)

        stored = "pat.example"
        feed.state.value = FeedState.WRONG_PASSWORD
        answer!!()
        assertFalse(link.signingIn)
        assertEquals(DexcomAccount.WrongPassword("pat.example"), link.account)
    }

    @Test
    fun aLockedAccountAndAnotherRefusalKeepTheUsername() {
        stored = "pat.example"
        feed.state.value = FeedState.ACCOUNT_LOCKED
        val link = link()
        assertEquals(DexcomAccount.AccountLocked("pat.example"), link.account)
        feed.state.value = FeedState.SIGN_IN_REFUSED
        assertEquals(DexcomAccount.SignInRefused("pat.example"), link.account)
    }

    @Test
    fun noInternetAtSignInIsStillSignedIn() {
        stored = "pat.example"
        feed.state.value = FeedState.NO_INTERNET
        assertEquals(DexcomAccount.SignedIn("pat.example", null), link().account)
    }

    @Test
    fun signOutFollowsTheFeed() {
        stored = "pat.example"
        feed.state.value = FeedState.WORKING
        val link = link()
        link.signOut()
        assertEquals(1, signOuts)
        stored = null
        feed.state.value = FeedState.SIGNED_OUT
        assertEquals(DexcomAccount.SignedOut(), link.account)
    }
}
