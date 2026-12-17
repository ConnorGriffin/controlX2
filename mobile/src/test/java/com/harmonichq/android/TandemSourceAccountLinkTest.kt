package com.harmonichq.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.ui.tandemsource.TandemSourceAccount
import com.harmonichq.ui.tandemsource.UploadFailure
import com.jwoglom.controlx2.sync.tandemsource.api.TandemSourceAuthException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.IOException
import java.time.Instant
import javax.crypto.KeyGenerator

/**
 * The Tandem Source page's account over the encrypted sign-in. Nothing here reaches Tandem Source:
 * the test answers each sign-in itself.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TandemSourceAccountLinkTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val login by lazy { TandemSourceLogin(dir.root) { key } }

    private var uploads = false
    private val switched = mutableListOf<Boolean>()
    private var uploadNows = 0
    /** What Tandem Source answers the next sign-in with: nothing (accepted), or an exception. */
    private var answer: Exception? = null
    private val tried = mutableListOf<Pair<String, String>>()

    private fun link() = TandemSourceAccountLink(
        login = login,
        uploadsOn = { uploads },
        setUploadsOn = { uploads = it; switched += it },
        uploadNow = { uploadNows++ },
        checkSignIn = { e, p -> tried += e to p; answer?.let { throw it } },
        scope = CoroutineScope(Dispatchers.Unconfined),
        main = { it() },
    )

    private val email = "pat@example.invalid"
    private val password = "made-up-password"

    @Test
    fun signedOutWhenNothingIsKept() {
        assertEquals(TandemSourceAccount.SignedOut(), link().account)
    }

    @Test
    fun anAcceptedSignInIsKeptTurnsUploadsOnAndUploadsNow() {
        val link = link()
        link.signIn(email, password)
        assertEquals(listOf(email to password), tried)
        assertEquals(password, login.password)
        assertTrue(uploads)
        assertEquals(1, uploadNows)
        assertFalse(link.signingIn)
        assertEquals(TandemSourceAccount.SignedIn(email, uploads = true), link.account)
    }

    @Test
    fun aRefusedPasswordIsNotKept() {
        answer = TandemSourceAuthException.InvalidCredentials("made up")
        val link = link()
        link.signIn(email, password)
        assertEquals(TandemSourceAccount.WrongPassword(email), link.account)
        assertNull(login.password)
        assertFalse(uploads)
    }

    @Test
    fun noAnswerAndOtherAnswersSaySo() {
        answer = TandemSourceAuthException.Network(IOException("made up"))
        val link = link()
        link.signIn(email, password)
        assertEquals(TandemSourceAccount.CantReach(email), link.account)
        answer = TandemSourceAuthException.UnexpectedResponse("made up", 500)
        link.signIn(email, password)
        assertEquals(TandemSourceAccount.SignInRefused(email), link.account)
    }

    @Test
    fun theUploadRecordShowsOnThePage() {
        login.save(email, password)
        uploads = true
        val link = link()
        val at = Instant.parse("2026-12-17T21:05:00Z")
        login.uploaded(at)
        assertEquals(TandemSourceAccount.SignedIn(email, true, at), link.account)
        login.failed(UploadFailure.Pump)
        assertEquals(TandemSourceAccount.SignedIn(email, true, at, UploadFailure.Pump), link.account)
    }

    @Test
    fun aPasswordRefusedDuringAnUploadShowsAsWrongPassword() {
        login.save(email, password)
        val link = link()
        login.refuse()
        assertEquals(TandemSourceAccount.WrongPassword(email), link.account)
    }

    @Test
    fun theSwitchSetsUploadsAndTurningOnUploadsNow() {
        login.save(email, password)
        uploads = true
        val link = link()
        link.setUploads(false)
        assertEquals(TandemSourceAccount.SignedIn(email, uploads = false), link.account)
        assertEquals(0, uploadNows)
        link.setUploads(true)
        assertEquals(listOf(false, true), switched)
        assertEquals(1, uploadNows)
    }

    @Test
    fun signOutForgetsTheSignInAndTurnsUploadsOff() {
        login.save(email, password)
        uploads = true
        val link = link()
        link.signOut()
        assertEquals(TandemSourceAccount.SignedOut(), link.account)
        assertNull(login.password)
        assertFalse(uploads)
    }
}
