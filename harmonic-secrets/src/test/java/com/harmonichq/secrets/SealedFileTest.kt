package com.harmonichq.secrets

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** A sealed file against a plain AES key: the Android Keystore is not there off a phone. */
class SealedFileTest {
    @get:Rule
    val dir = TemporaryFolder()

    private fun key(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private val plain = "made-up-password".toByteArray()

    @Test
    fun readsBackWhatItWrote() {
        val key = key()
        val file = File(dir.root, "login.bin")
        SealedFile(file) { key }.write(plain)
        assertArrayEquals(plain, SealedFile(file) { key }.read())
    }

    @Test
    fun theFileHoldsNoPlainText() {
        val key = key()
        val file = File(dir.root, "login.bin")
        SealedFile(file) { key }.write(plain)
        assertFalse(String(file.readBytes(), Charsets.ISO_8859_1).contains("made-up-password"))
    }

    @Test
    fun nothingWrittenReadsAsNothing() {
        assertNull(SealedFile(File(dir.root, "login.bin")) { key() }.read())
    }

    @Test
    fun anotherKeyReadsAsNothing() {
        // A restored copy: the key that sealed it stayed on the old phone.
        val file = File(dir.root, "login.bin")
        SealedFile(file) { key() }.write(plain)
        assertNull(SealedFile(file) { key() }.read())
    }

    @Test
    fun deleteRemovesIt() {
        val key = key()
        val file = File(dir.root, "login.bin")
        val sealed = SealedFile(file) { key }
        sealed.write(plain)
        sealed.delete()
        assertFalse(file.exists())
        assertNull(sealed.read())
    }

    @Test
    fun aWriteThatCannotLandThrowsAndKeepsTheOldOne() {
        val key = key()
        val file = File(dir.root, "login.bin")
        SealedFile(file) { key }.write(plain)
        // The temporary file's name is taken by a folder, so the new copy cannot be written.
        File(dir.root, "login.bin.tmp").mkdir()
        File(dir.root, "login.bin.tmp/x").writeText("x")
        val threw = runCatching { SealedFile(file) { key }.write("other".toByteArray()) }.exceptionOrNull()
        assertTrue(threw is IOException)
        assertArrayEquals(plain, SealedFile(file) { key }.read())
    }
}
