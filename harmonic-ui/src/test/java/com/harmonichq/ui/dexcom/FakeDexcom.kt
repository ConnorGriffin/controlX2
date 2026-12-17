package com.harmonichq.ui.dexcom

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit

/**
 * A Dexcom account for tests: it shows what it is told and records what the page asks of it.
 * Nothing here reaches Dexcom. A sign-in stays under way until the test [answer]s it.
 */
class FakeDexcom(account: DexcomAccount = DexcomAccount.SignedOut()) : DexcomLink {
    override var account by mutableStateOf(account)
    override var signingIn by mutableStateOf(false)
    val signIns = mutableListOf<Pair<String, String>>()
    var signOuts = 0

    override fun signIn(username: String, password: String) {
        signIns += username to password
        signingIn = true
    }

    override fun signOut() {
        signOuts++
        account = DexcomAccount.SignedOut()
    }

    /** Dexcom answers the sign-in under way. */
    fun answer(with: DexcomAccount) {
        account = with
        signingIn = false
    }

    companion object {
        /** Made up: no such account. */
        const val USERNAME = "pat.example"

        /** Signed in, the last reading [minutesAgo] before now, in whole milliseconds as Now's clock counts. */
        fun signedIn(minutesAgo: Long = 3) =
            DexcomAccount.SignedIn(USERNAME, Instant.now().truncatedTo(ChronoUnit.MILLIS).minus(Duration.ofMinutes(minutesAgo)))
    }
}
