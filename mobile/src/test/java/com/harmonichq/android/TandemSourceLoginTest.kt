package com.harmonichq.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.harmonichq.ui.tandemsource.UploadFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File
import java.time.Instant
import javax.crypto.KeyGenerator

/** The Tandem Source sign-in kept on the phone, against a plain AES key. Every value is made up. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TandemSourceLoginTest {
    @get:Rule
    val dir = TemporaryFolder()

    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private fun login() = TandemSourceLogin(dir.root) { key }

    private val email = "pat@example.invalid"
    private val password = "made-up-password"

    private fun everyFile() = dir.root.walk().filter { it.isFile }.joinToString("\n") { String(it.readBytes(), Charsets.ISO_8859_1) }

    @Test
    fun nothingStoredIsSignedOut() {
        val login = login()
        assertNull(login.email)
        assertNull(login.password)
        assertNull(login.state.value.email)
    }

    @Test
    fun aSavedSignInReadsBackAfterARestart() {
        login().save(email, password)
        val again = login()
        assertEquals(email, again.email)
        assertEquals(password, again.password)
    }

    @Test
    fun thePasswordIsNeverStoredInPlainText() {
        login().save(email, password)
        assertFalse(password in everyFile())
    }

    @Test
    fun theEmailReadsWithoutTheKey() {
        login().save(email, password)
        // A key that cannot open the password: the email still shows.
        val other = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val elsewhere = TandemSourceLogin(dir.root) { other }
        assertEquals(email, elsewhere.state.value.email)
        assertNull(elsewhere.password)
    }

    @Test
    fun aRefusedPasswordIsForgottenAndTheEmailKept() {
        val login = login()
        login.save(email, password)
        login.refuse()
        assertTrue(login.state.value.refused)
        assertEquals(email, login.state.value.email)
        assertNull(login.password)
        assertFalse(password in everyFile())
        assertTrue(login().state.value.refused)
    }

    @Test
    fun uploadsAndFailuresAreRecorded() {
        val login = login()
        login.save(email, password)
        val at = Instant.parse("2026-12-17T21:05:00Z")
        login.uploaded(at)
        assertEquals(at, login.state.value.lastUpload)
        login.failed(UploadFailure.CantReach)
        assertEquals(UploadFailure.CantReach, login.state.value.failure)
        assertEquals(at, login().state.value.lastUpload)
        login.uploaded(at.plusSeconds(3600))
        assertNull(login().state.value.failure)
    }

    @Test
    fun anUploadEndingAfterSignOutRecordsNothing() {
        val login = login()
        login.save(email, password)
        login.clear()
        login.uploaded(Instant.parse("2026-12-17T21:05:00Z"))
        login.failed(UploadFailure.Other)
        assertEquals(TandemSourceLogin.Stored(), login.state.value)
        assertEquals(TandemSourceLogin.Stored(), login().state.value)
    }

    @Test
    fun signingOutDeletesEverything() {
        val login = login()
        login.save(email, password)
        login.uploaded(Instant.parse("2026-12-17T21:05:00Z"))
        login.clear()
        assertNull(login.email)
        assertEquals("", everyFile())
    }

    @Test
    fun theOldPlainPrefsAreMovedInAndRemoved() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("WearX2", Context.MODE_PRIVATE)
        prefs.edit().putString("tandem-source-email", email).putString("tandem-source-password", password).commit()
        val login = login()
        login.moveFrom(prefs)
        assertEquals(email, login.email)
        assertEquals(password, login.password)
        assertFalse(prefs.contains("tandem-source-email"))
        assertFalse(prefs.contains("tandem-source-password"))
    }

    @Test
    fun oldPrefsDoNotReplaceANewerSignIn() {
        val prefs = ApplicationProvider.getApplicationContext<Context>().getSharedPreferences("WearX2", Context.MODE_PRIVATE)
        prefs.edit().putString("tandem-source-email", "old@example.invalid").putString("tandem-source-password", "old-made-up").commit()
        val login = login()
        login.save(email, password)
        login.moveFrom(prefs)
        assertEquals(email, login.email)
        assertFalse(prefs.contains("tandem-source-password"))
    }
}
