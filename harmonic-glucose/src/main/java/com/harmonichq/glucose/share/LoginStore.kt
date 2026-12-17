package com.harmonichq.glucose.share

import com.harmonichq.glucose.FeedState
import com.harmonichq.secrets.SealedFile
import org.json.JSONObject
import java.io.File
import java.io.IOException
import javax.crypto.SecretKey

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
 * Keeps the sign-in in a [SealedFile] in the app's no-backup folder: encrypted with a key that
 * never leaves the phone, and not copied into backups.
 */
internal class LoginStore(file: File, key: () -> SecretKey) {
    private val sealed = SealedFile(file, key)

    @Synchronized
    fun load(): Login? {
        val plain = sealed.read() ?: return null
        return try {
            val json = JSONObject(String(plain, Charsets.UTF_8))
            Login(
                server = ShareServer.valueOf(json.getString("server")),
                username = json.getString("username"),
                password = json.getString("password"),
                accountId = json.optString("accountId").ifEmpty { null },
                sessionId = json.optString("sessionId").ifEmpty { null },
                refused = json.optString("refused").ifEmpty { null }?.let { Refusal.valueOf(it) },
            )
        } catch (e: Exception) {
            // Unreadable: sign in again.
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
        sealed.write(json.toString().toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun clear() = sealed.delete()

    companion object {
        const val FILE_NAME = "dexcom-share-login.bin"
        private const val KEY_ALIAS = "harmonic-dexcom-share-login"

        /** The AES key in the Android Keystore, made on first use. */
        fun keystoreKey(): SecretKey = SealedFile.keystoreKey(KEY_ALIAS)
    }
}
