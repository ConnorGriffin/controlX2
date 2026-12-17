package com.harmonichq.ui.tandemsource

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * A Tandem Source account for tests: it shows what it is told and records what the page asks of it.
 * Nothing here reaches Tandem Source. A sign-in stays under way until the test [answer]s it.
 */
class FakeTandemSource(account: TandemSourceAccount = TandemSourceAccount.SignedOut()) : TandemSourceLink {
    override var account by mutableStateOf(account)
    override var signingIn by mutableStateOf(false)
    val signIns = mutableListOf<Pair<String, String>>()
    val switched = mutableListOf<Boolean>()
    var signOuts = 0

    override fun signIn(email: String, password: String) {
        signIns += email to password
        signingIn = true
    }

    override fun signOut() {
        signOuts++
        account = TandemSourceAccount.SignedOut()
    }

    override fun setUploads(on: Boolean) {
        switched += on
        (account as? TandemSourceAccount.SignedIn)?.let { account = it.copy(uploads = on) }
    }

    /** Tandem Source answers the sign-in under way. */
    fun answer(with: TandemSourceAccount) {
        account = with
        signingIn = false
    }

    companion object {
        /** Made up: no such account. */
        const val EMAIL = "pat@example.invalid"

        /** Today at [hour]:[minute] on this machine's clock. */
        fun today(hour: Int, minute: Int): Instant =
            LocalDate.now().atTime(LocalTime.of(hour, minute)).atZone(ZoneId.systemDefault()).toInstant()

        /** Signed in with uploads on, the last upload today at 2:05 PM. */
        fun synced(failure: UploadFailure? = null) =
            TandemSourceAccount.SignedIn(EMAIL, uploads = true, lastUpload = today(14, 5), failure = failure)
    }
}
