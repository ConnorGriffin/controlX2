package com.harmonichq.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.harmonichq.glucose.FeedState
import com.harmonichq.glucose.Glucose
import com.harmonichq.glucose.GlucoseFeed
import com.harmonichq.glucose.share.ShareServer
import com.harmonichq.ui.dexcom.DexcomAccount
import com.harmonichq.ui.dexcom.DexcomLink
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Harmonic's Dexcom page over `harmonic-glucose`, one per process ([of]). Signing in and out goes
 * through [Glucose], which keeps the sign-in encrypted and out of backups; this object never holds
 * the password. [account] follows the feed's state and its newest reading.
 */
class GlucoseDexcomLink internal constructor(
    private val feed: GlucoseFeed,
    /** The username stored with the sign-in, or null. */
    private val storedUsername: () -> String?,
    /** Signs in off the main thread and calls back on the main thread when Dexcom has answered. */
    private val signInWith: (username: String, password: String, answered: () -> Unit) -> Unit,
    private val signOutWith: () -> Unit,
    scope: CoroutineScope,
) : DexcomLink {
    override var account by mutableStateOf(read())
        private set
    override var signingIn by mutableStateOf(false)
        private set

    init {
        scope.launch { combine(feed.state, feed.changes) { _, _ -> }.collect { account = read() } }
    }

    override fun signIn(username: String, password: String) {
        if (signingIn) return
        signingIn = true
        signInWith(username, password) {
            account = read()
            signingIn = false
        }
    }

    override fun signOut() = signOutWith()

    private fun read(): DexcomAccount {
        val username = storedUsername() ?: ""
        return when (feed.state.value) {
            FeedState.SIGNED_OUT -> DexcomAccount.SignedOut()
            FeedState.WRONG_PASSWORD -> DexcomAccount.WrongPassword(username)
            // Pending Connor's words: the design has none for a locked account or another refusal.
            FeedState.ACCOUNT_LOCKED, FeedState.SIGN_IN_REFUSED -> DexcomAccount.SignedOut(username)
            FeedState.WORKING, FeedState.NO_INTERNET, FeedState.DEXCOM_NOT_ANSWERING, FeedState.NO_READINGS ->
                DexcomAccount.SignedIn(username, feed.changes.value?.let { Instant.ofEpochMilli(it.timeMs) })
        }
    }

    companion object {
        @Volatile private var one: GlucoseDexcomLink? = null

        fun of(context: Context): GlucoseDexcomLink = one ?: synchronized(this) {
            one ?: make(context.applicationContext).also { one = it }
        }

        private fun make(app: Context): GlucoseDexcomLink {
            val feed = Glucose.feed(app)
            val main = Handler(Looper.getMainLooper())
            return GlucoseDexcomLink(
                feed = feed,
                storedUsername = feed::username,
                // The design offers no choice of server; Share's US server is the one in use.
                signInWith = { username, password, answered -> Glucose.signIn(app, ShareServer.US, username, password) { main.post(answered) } },
                signOutWith = { Glucose.signOut(app) },
                scope = MainScope(),
            )
        }
    }
}
