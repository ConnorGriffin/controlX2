package com.harmonichq.android

import android.content.Context
import android.content.SharedPreferences
import com.harmonichq.secrets.SealedFile
import com.harmonichq.ui.tandemsource.UploadFailure
import com.jwoglom.controlx2.sync.tandemsource.TandemSourceCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.Instant
import javax.crypto.SecretKey

/**
 * Harmonic's Tandem Source sign-in and what its uploads did, one per process ([of]), in the app's
 * no-backup folder so neither is copied into backups.
 *
 * The password is kept in a [SealedFile]: encrypted with a key in the Android Keystore that never
 * leaves the phone. The email, the refusal and the last upload sit beside it in plain JSON, so the
 * screens show them without decrypting anything. Nothing here is logged, and the printed form of
 * [Stored] holds no password.
 */
class TandemSourceLogin internal constructor(dir: File, key: () -> SecretKey) : TandemSourceCredentials {
    /** What the screens show. [refused] means Tandem Source refused the password, which is then forgotten. */
    data class Stored(
        val email: String? = null,
        val refused: Boolean = false,
        val lastUpload: Instant? = null,
        val failure: UploadFailure? = null,
    )

    private val sealed = SealedFile(File(dir, PASSWORD_FILE), key)
    private val account = File(dir, ACCOUNT_FILE)
    private val stored = MutableStateFlow(read())

    val state: StateFlow<Stored> = stored

    /** The email, unless Tandem Source refused the password. */
    override val email: String? get() = stored.value.takeUnless { it.refused }?.email

    /** Decrypts the password; null when none is kept or the key is gone. */
    override val password: String? get() = if (email == null) null else sealed.read()?.toString(Charsets.UTF_8)

    /** Keeps a sign-in Tandem Source accepted, replacing any other. */
    @Synchronized
    fun save(email: String, password: String) {
        sealed.write(password.toByteArray(Charsets.UTF_8))
        write(Stored(email = email))
    }

    /** Tandem Source refused the password: forget it, and keep the email for the sign-in boxes. */
    @Synchronized
    fun refuse() {
        val now = stored.value
        if (now.email == null) return
        sealed.delete()
        write(now.copy(refused = true, failure = null))
    }

    @Synchronized
    fun uploaded(at: Instant) = update { it.copy(lastUpload = at, failure = null) }

    @Synchronized
    fun failed(failure: UploadFailure) = update { it.copy(failure = failure) }

    /** Signs out: deletes the sign-in and the upload record. */
    @Synchronized
    fun clear() {
        sealed.delete()
        account.delete()
        stored.value = Stored()
    }

    /**
     * Moves a sign-in left in ControlX2's plain preferences (debug builds stored one there before this
     * page existed) into this store, unless one is kept here already, and deletes it from [prefs].
     */
    @Synchronized
    fun moveFrom(prefs: SharedPreferences) {
        if (!prefs.contains(OLD_EMAIL) && !prefs.contains(OLD_PASSWORD)) return
        val email = prefs.getString(OLD_EMAIL, null)
        val password = prefs.getString(OLD_PASSWORD, null)
        if (stored.value.email == null && !email.isNullOrBlank() && !password.isNullOrBlank()) save(email, password)
        prefs.edit().remove(OLD_EMAIL).remove(OLD_PASSWORD).commit()
    }

    /** Records against the signed-in account only: an upload that ends after sign-out records nothing. */
    private fun update(change: (Stored) -> Stored) {
        val now = stored.value
        if (now.email == null || now.refused) return
        write(change(now))
    }

    private fun write(value: Stored) {
        val json = JSONObject()
            .put("email", value.email)
            .put("refused", value.refused)
            .put("lastUploadMs", value.lastUpload?.toEpochMilli() ?: JSONObject.NULL)
            .put("failure", value.failure?.name ?: JSONObject.NULL)
        val tmp = File(account.parentFile, account.name + ".tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(account)) {
            tmp.delete()
            throw IOException("could not replace ${account.name}")
        }
        stored.value = value
    }

    private fun read(): Stored {
        if (!account.exists()) return Stored()
        return try {
            val json = JSONObject(account.readText())
            Stored(
                email = json.optString("email").ifEmpty { null },
                refused = json.optBoolean("refused"),
                lastUpload = if (json.isNull("lastUploadMs")) null else Instant.ofEpochMilli(json.getLong("lastUploadMs")),
                failure = if (json.isNull("failure")) null else UploadFailure.entries.firstOrNull { it.name == json.getString("failure") } ?: UploadFailure.Other,
            )
        } catch (e: Exception) {
            // Unreadable (a half-written file from an older build): sign in again.
            Stored()
        }
    }

    companion object {
        const val PASSWORD_FILE = "tandem-source-password.bin"
        const val ACCOUNT_FILE = "tandem-source-account.json"
        private const val KEY_ALIAS = "harmonic-tandem-source-login"
        private const val OLD_EMAIL = "tandem-source-email"
        private const val OLD_PASSWORD = "tandem-source-password"

        @Volatile private var one: TandemSourceLogin? = null

        fun of(context: Context): TandemSourceLogin = one ?: synchronized(this) {
            one ?: TandemSourceLogin(context.applicationContext.noBackupFilesDir) { SealedFile.keystoreKey(KEY_ALIAS) }.also {
                it.moveFrom(com.jwoglom.controlx2.Prefs(context.applicationContext).prefs())
                one = it
            }
        }
    }
}
