package com.harmonichq.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.harmonichq.ui.tandemsource.TandemSourceAccount
import com.harmonichq.ui.tandemsource.TandemSourceLink
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.sync.tandemsource.TandemSourceAuth
import com.jwoglom.controlx2.sync.tandemsource.TandemSourceEndpoints
import com.jwoglom.controlx2.sync.tandemsource.TandemSourceUploadWorker
import com.jwoglom.controlx2.sync.tandemsource.api.TandemSourceAuthException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Harmonic's Tandem Source page over [TandemSourceLogin], one per process ([of]). A sign-in is
 * checked with Tandem Source before it is kept; once kept, uploads turn on and one runs at once.
 * [account] follows the stored sign-in and upload record, which the screens read without
 * decrypting anything. This object never keeps the password.
 */
class TandemSourceAccountLink internal constructor(
    private val login: TandemSourceLogin,
    private val uploadsOn: () -> Boolean,
    private val setUploadsOn: (Boolean) -> Unit,
    /** Starts the upload worker if the pump service is running, and uploads once now. */
    private val uploadNow: () -> Unit,
    /** Signs in to Tandem Source and returns, or throws [TandemSourceAuthException]. */
    private val checkSignIn: suspend (email: String, password: String) -> Unit,
    private val scope: CoroutineScope,
    /** Runs a block on the main thread. */
    private val main: (() -> Unit) -> Unit,
    watch: CoroutineScope = scope,
) : TandemSourceLink {
    /** A sign-in from this page that did not go through, shown until the next sign-in or sign-out. */
    private var refusal: TandemSourceAccount.Refused? = null

    override var account by mutableStateOf(read())
        private set
    override var signingIn by mutableStateOf(false)
        private set

    init {
        watch.launch { login.state.collect { main { account = read() } } }
    }

    override fun signIn(email: String, password: String) {
        if (signingIn) return
        signingIn = true
        scope.launch {
            val refused = try {
                checkSignIn(email, password)
                login.save(email, password)
                null
            } catch (e: TandemSourceAuthException.InvalidCredentials) {
                TandemSourceAccount.WrongPassword(email)
            } catch (e: TandemSourceAuthException.Network) {
                TandemSourceAccount.CantReach(email)
            } catch (e: TandemSourceAuthException) {
                Timber.w("Tandem Source sign-in refused: ${e.message}")
                TandemSourceAccount.SignInRefused(email)
            } catch (e: java.io.IOException) {
                // The sign-in could not be stored: keep nothing, so he signs in again.
                Timber.e(e, "Tandem Source sign-in not stored")
                TandemSourceAccount.SignInRefused(email)
            }
            main {
                refusal = refused
                if (refused == null) {
                    setUploadsOn(true)
                    uploadNow()
                }
                account = read()
                signingIn = false
            }
        }
    }

    override fun signOut() {
        setUploadsOn(false)
        login.clear()
        refusal = null
        account = read()
    }

    override fun setUploads(on: Boolean) {
        setUploadsOn(on)
        if (on) uploadNow()
        account = read()
    }

    private fun read(): TandemSourceAccount {
        refusal?.let { return it }
        val stored = login.state.value
        val email = stored.email ?: return TandemSourceAccount.SignedOut()
        if (stored.refused) return TandemSourceAccount.WrongPassword(email)
        return TandemSourceAccount.SignedIn(email, uploadsOn(), stored.lastUpload, stored.failure)
    }

    companion object {
        @Volatile private var one: TandemSourceAccountLink? = null

        fun of(context: Context): TandemSourceAccountLink = one ?: synchronized(this) {
            one ?: make(context.applicationContext).also { one = it }
        }

        private fun make(app: Context): TandemSourceAccountLink {
            val prefs = Prefs(app)
            val handler = Handler(Looper.getMainLooper())
            return TandemSourceAccountLink(
                login = TandemSourceLogin.of(app),
                uploadsOn = prefs::tandemSourceUploadEnabled,
                setUploadsOn = { on ->
                    prefs.setTandemSourceUploadEnabled(on)
                    if (!on) TandemSourceUploadWorker.stopIfRunning()
                },
                uploadNow = { TandemSourceUploadWorker.startAndUploadNow(app) },
                // The US host: the only one an upload has been seen on.
                checkSignIn = { email, password -> TandemSourceAuth.signIn(email, password, TandemSourceEndpoints.US) },
                scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
                main = { handler.post(it) },
                watch = MainScope(),
            )
        }
    }
}
