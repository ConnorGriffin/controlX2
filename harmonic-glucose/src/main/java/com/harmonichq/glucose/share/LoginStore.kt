package com.harmonichq.glucose.share

import android.security.keystore.KeyGenParameterSpec
import com.harmonichq.glucose.FeedState
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** A Dexcom sign-in and what Dexcom handed back for it. */
internal data class Login(
    val server: ShareServer,
    val username: String,
    val password: String,
    /** Dexcom's id for the account, found from the username at the first sign-in. */
    val accountId: String? = null,
    /** The current session, renewed when Dexcom says it expired. */
    val sessionId: String? = null,
    /** Set when Dexcom refused the sign-in: the feed stops until the next sign-in. */
    val refused: Refusal? = null,
) {
    /** Keeps the password out of logs and crash reports that print this object. */
    override fun toString() = "Login(server=$server, refused=$refused)"
}

internal enum class Refusal(val state: FeedState) {
    WRONG_PASSWORD(FeedState.WRONG_PASSWORD),
    ACCOUNT_LOCKED(FeedState.ACCOUNT_LOCKED),
    SIGN_IN_REFUSED(FeedState.SIGN_IN_REFUSED),
}

/**
 * Keeps the sign-in encrypted with a key that never leaves the phone, in the
 * app's no-backup folder, so it is not copied into backups. A restored copy
 * could not be read anyway: the key stays behind.
 */
internal class LoginStore(private val file: File, private val key: () -> SecretKey) {

    @Synchronized
    fun load(): Login? {
        if (!file.exists()) return null
        return try {
            val json = JSONObject(String(decrypt(file.readBytes()), Charsets.UTF_8))
            Login(
                server = ShareServer.valueOf(json.getString("server")),
                username = json.getString("username"),
                password = json.getString("password"),
                accountId = json.optString("accountId").ifEmpty { null },
                sessionId = json.optString("sessionId").ifEmpty { null },
                refused = json.optString("refused").ifEmpty { null }?.let { Refusal.valueOf(it) },
            )
        } catch (e: Exception) {
            // The key is gone (a restore, or a cleared keystore): sign in again.
            null
        }
    }

    /** Replaces the stored sign-in. Throws [IOException] when it could not be written. */
    @Synchronized
    fun save(login: Login) {
        val json = JSONObject()
            .put("server", login.server.name)
            .put("username", login.username)
            .put("password", login.password)
            .put("accountId", login.accountId ?: "")
            .put("sessionId", login.sessionId ?: "")
            .put("refused", login.refused?.name ?: "")
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(encrypt(json.toString().toByteArray(Charsets.UTF_8)))
        if (!tmp.renameTo(file)) {
            tmp.delete()
            throw IOException("could not replace the stored sign-in")
        }
    }

    @Synchronized
    fun clear() {
        file.delete()
    }

    private fun encrypt(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun decrypt(data: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, IV_BYTES))
        return cipher.doFinal(data, IV_BYTES, data.size - IV_BYTES)
    }

    companion object {
        const val FILE_NAME = "dexcom-share-login.bin"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_BYTES = 12
        private const val KEY_ALIAS = "harmonic-dexcom-share-login"

        /** The AES key in the Android Keystore, made on first use. */
        fun keystoreKey(): SecretKey {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (keyStore.getKey(KEY_ALIAS, null) as SecretKey?)?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey()
        }
    }
}
