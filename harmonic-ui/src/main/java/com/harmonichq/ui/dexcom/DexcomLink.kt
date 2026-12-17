package com.harmonichq.ui.dexcom

import java.time.Instant

/**
 * The Dexcom account as Harmonic's screens see it: who is signed in, the last reading, and signing
 * in and out.
 *
 * The app's implementation signs in through `harmonic-glucose`, which keeps the sign-in; the
 * screens never hold it. [account] and [signingIn] are read during composition, so an
 * implementation backs them with Compose state for the screens to follow them.
 */
interface DexcomLink {
    val account: DexcomAccount

    /** A sign-in is under way and Dexcom has not answered yet. */
    val signingIn: Boolean

    /** Signs in, and keeps reading glucose once signed in. */
    fun signIn(username: String, password: String)

    /** Forgets the sign-in and the readings. */
    fun signOut()
}

/** Where the Dexcom account stands. */
sealed interface DexcomAccount {
    /** The username the sign-in boxes start with. */
    val username: String

    /** No account is signed in. */
    data class SignedOut(override val username: String = "") : DexcomAccount

    /**
     * Signed in. [lastReading] is when the sensor took the newest reading, or null when there is none
     * yet. [readingsStopped] is set while readings have stopped coming: no new reading, no internet,
     * or Dexcom not answering.
     */
    data class SignedIn(override val username: String, val lastReading: Instant?, val readingsStopped: Boolean = false) : DexcomAccount

    /** Dexcom refused the sign-in. Nothing is asked of Dexcom until the next sign-in. [words] say why, in amber. */
    sealed interface Refused : DexcomAccount {
        val words: String
    }

    /** Dexcom refused the username or password. */
    data class WrongPassword(override val username: String) : Refused {
        override val words get() = "Wrong password"
    }

    /** Dexcom refused the sign-in after too many attempts. */
    data class AccountLocked(override val username: String) : Refused {
        override val words get() = "Account locked"
    }

    /** Dexcom answered the sign-in some other way than success. */
    data class SignInRefused(override val username: String) : Refused {
        override val words get() = "Sign-in refused"
    }
}
