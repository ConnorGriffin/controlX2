package com.jwoglom.controlx2.sync.tandemsource

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.android.TandemSourceLogin
import com.harmonichq.ui.tandemsource.UploadFailure
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.sync.tandemsource.api.TandemSourceAuthException
import com.jwoglom.controlx2.sync.tandemsource.upload.PumpReadException
import com.jwoglom.controlx2.sync.tandemsource.upload.TandemSourceUploadException
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadOutcome
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadProblem
import com.jwoglom.controlx2.sync.tandemsource.upload.UploaderApi
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import timber.log.Timber
import java.io.IOException
import java.time.Instant
import javax.crypto.KeyGenerator

/**
 * One hourly upload against a fake Tandem Source: the sign-in it uses, and what it records for the
 * Tandem Source page. Nothing here reaches Tandem Source. Every value is made up.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TandemSourceUploadWorkerTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val prefs = Prefs(ApplicationProvider.getApplicationContext<Context>())
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val login by lazy { TandemSourceLogin(dir.root) { key } }

    private val email = "pat@example.invalid"
    private val password = "made-up-password"
    private val at = Instant.parse("2026-12-17T21:05:00Z")

    private val signIns = mutableListOf<Pair<String, String>>()
    private var signInAnswer: Exception? = null
    private var uploadAnswer: Exception? = null
    private var uploads = 0

    private val logged = mutableListOf<String>()
    private val tree = object : Timber.Tree() {
        override fun log(priority: Int, tag: String?, message: String, t: Throwable?) {
            logged += message + (t?.let { " " + it.message } ?: "")
        }
    }

    @Before
    fun plant() {
        Timber.plant(tree)
        prefs.setTandemSourceUploadEnabled(true)
    }

    @After
    fun uproot() {
        Timber.uproot(tree)
        prefs.setTandemSourceUploadEnabled(false)
    }

    private fun worker() = TandemSourceUploadWorker(
        scope = CoroutineScope(Dispatchers.Unconfined),
        prefs = prefs,
        login = login,
        upload = { uploads++; uploadAnswer?.let { throw it }; UploadOutcome("made-up-upload", 1, 10) },
        signIn = { e, p -> signIns += e to p; signInAnswer?.let { throw it }; mockk<UploaderApi>() },
        clock = { at },
    )

    private fun once() = runBlocking { worker().uploadOnce() }

    @Test
    fun aGoodUploadSignsInWithTheKeptSignInAndRecordsItsTime() {
        login.save(email, password)
        once()
        assertEquals(listOf(email to password), signIns)
        assertEquals(1, uploads)
        assertEquals(at, login.state.value.lastUpload)
        assertNull(login.state.value.failure)
    }

    @Test
    fun nothingIsSentWhenUploadsAreOffOrNoSignInIsKept() {
        once()
        login.save(email, password)
        prefs.setTandemSourceUploadEnabled(false)
        once()
        assertEquals(emptyList<Pair<String, String>>(), signIns)
    }

    @Test
    fun aRefusedPasswordIsForgottenAndNotTriedAgain() {
        login.save(email, password)
        signInAnswer = TandemSourceAuthException.InvalidCredentials("made up")
        once()
        assertTrue(login.state.value.refused)
        assertNull(login.password)
        once()
        assertEquals(1, signIns.size)
    }

    @Test
    fun aFailureIsRecordedAndTheLastGoodUploadKept() {
        login.save(email, password)
        once()
        uploadAnswer = TandemSourceUploadException("made up", problem = UploadProblem.NO_ANSWER)
        once()
        assertEquals(UploadFailure.CantReach, login.state.value.failure)
        assertEquals(at, login.state.value.lastUpload)
        // Still signed in: the next hour tries again.
        uploadAnswer = null
        once()
        assertNull(login.state.value.failure)
    }

    @Test
    fun eachFailureHasItsPlainWords() {
        val cases = mapOf(
            TandemSourceAuthException.Network(IOException("made up")) to UploadFailure.CantReach,
            TandemSourceAuthException.UnexpectedResponse("made up", 500) to UploadFailure.SignInFailed,
            TandemSourceUploadException("made up", 500, UploadProblem.REFUSED) to UploadFailure.Refused,
            TandemSourceUploadException("made up", problem = UploadProblem.PUMP) to UploadFailure.Pump,
            PumpReadException("made up") to UploadFailure.Pump,
            TandemSourceUploadException("made up") to UploadFailure.Other,
            IllegalStateException("made up") to UploadFailure.Other,
        )
        cases.forEach { (e, failure) -> assertEquals(e.toString(), failure, TandemSourceUploadWorker.failureOf(e)) }
    }

    @Test
    fun theSignInIsNeverLogged() {
        login.save(email, password)
        once()
        uploadAnswer = TandemSourceUploadException("made up", problem = UploadProblem.REFUSED)
        once()
        signInAnswer = TandemSourceAuthException.InvalidCredentials("made up")
        once()
        assertTrue(logged.isNotEmpty())
        logged.forEach {
            assertFalse(it, password in it)
            assertFalse(it, email in it)
        }
    }
}
