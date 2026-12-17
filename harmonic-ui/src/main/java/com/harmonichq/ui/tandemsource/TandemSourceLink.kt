package com.harmonichq.ui.tandemsource

import java.time.Instant

/**
 * The Tandem Source account as Harmonic's screens see it: who is signed in, whether uploads are on,
 * the last upload, and signing in and out.
 *
 * The app's implementation keeps the sign-in encrypted; the screens never hold the password.
 * [account] and [signingIn] are read during composition, so an implementation backs them with
 * Compose state for the screens to follow them.
 */
interface TandemSourceLink {
    val account: TandemSourceAccount

    /** A sign-in is under way and Tandem Source has not answered yet. */
    val signingIn: Boolean

    /** Signs in, keeps the sign-in once Tandem Source accepts it, and turns uploads on. */
    fun signIn(email: String, password: String)

    /** Forgets the sign-in and turns uploads off. */
    fun signOut()

    /** Turns the hourly upload on or off. */
    fun setUploads(on: Boolean)
}

/** Where the Tandem Source account stands. */
sealed interface TandemSourceAccount {
    /** The email the sign-in boxes start with. */
    val email: String

    /** No account is signed in. */
    data class SignedOut(override val email: String = "") : TandemSourceAccount

    /**
     * Signed in. [uploads] is the on/off. [lastUpload] is when the last upload went through, or null
     * when none has yet. [failure] is set while the newest attempt failed.
     */
    data class SignedIn(
        override val email: String,
        val uploads: Boolean,
        val lastUpload: Instant? = null,
        val failure: UploadFailure? = null,
    ) : TandemSourceAccount

    /** The sign-in did not go through. Nothing is sent until the next sign-in. [words] say why, in amber. */
    sealed interface Refused : TandemSourceAccount {
        val words: String
    }

    /** Tandem Source refused the email or password. */
    data class WrongPassword(override val email: String) : Refused {
        override val words get() = "Wrong password"
    }

    /** Tandem Source answered the sign-in some other way than success. */
    data class SignInRefused(override val email: String) : Refused {
        override val words get() = "Sign-in refused"
    }

    /** The phone could not reach Tandem Source to sign in. */
    data class CantReach(override val email: String) : Refused {
        override val words get() = UploadFailure.CantReach.words
    }
}

/** Why the newest upload failed, in the words the page and Settings show. */
enum class UploadFailure(val words: String) {
    /** No answer from Tandem Source: no internet, or Tandem Source down. */
    CantReach("Can't reach Tandem Source"),

    /** Tandem Source answered the sign-in some other way than success. */
    SignInFailed("Tandem Source sign-in failed"),

    /** Tandem Source answered the upload with an error. */
    Refused("Tandem Source refused the upload"),

    /** The pump did not answer, or its history could not be read. */
    Pump("Couldn't read the pump"),

    /** Anything else. */
    Other("Upload failed"),
}
