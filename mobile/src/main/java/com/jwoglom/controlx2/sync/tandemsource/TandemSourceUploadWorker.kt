package com.jwoglom.controlx2.sync.tandemsource

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.harmonichq.android.TandemSourceLogin
import com.harmonichq.ui.tandemsource.UploadFailure
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.sync.tandemsource.api.TandemSourceAuthException
import com.jwoglom.controlx2.sync.tandemsource.upload.HttpUploaderApi
import com.jwoglom.controlx2.sync.tandemsource.upload.PumpReadException
import com.jwoglom.controlx2.sync.tandemsource.upload.TandemSourceUploadException
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadOutcome
import com.jwoglom.controlx2.sync.tandemsource.upload.UploadProblem
import com.jwoglom.controlx2.sync.tandemsource.upload.UploaderApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import timber.log.Timber
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Periodic Tandem Source upload of the connected pump's history and settings, modeled on
 * NightscoutSyncWorker: CommService starts it when the pump connects, if
 * [Prefs.tandemSourceUploadEnabled] is on (off by default), and it uploads once an hour. Each run
 * signs in afresh with [login]'s sign-in and runs one upload session, then records in [login] when
 * it went through or why it failed. A refused password is forgotten, and nothing is sent again
 * until he signs in on the Tandem Source page.
 */
class TandemSourceUploadWorker(
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    private val login: TandemSourceLogin,
    private val upload: suspend (UploaderApi) -> UploadOutcome,
    private val signIn: suspend (email: String, password: String) -> UploaderApi = ::httpUploader,
    private val clock: () -> Instant = Instant::now,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var uploadRunnable: Runnable? = null
    private var isRunning = false
    private val uploading = AtomicBoolean(false)

    fun start() {
        if (isRunning) {
            Timber.w("TandemSourceUploadWorker already running")
            return
        }
        if (!prefs.tandemSourceUploadEnabled()) {
            Timber.i("Tandem Source upload is disabled, not starting worker")
            return
        }
        isRunning = true
        Timber.i("Starting TandemSourceUploadWorker with ${UPLOAD_INTERVAL_MINUTES}min interval")
        scheduleNextUpload()
    }

    fun stop() {
        if (!isRunning) return
        isRunning = false
        uploadRunnable?.let { handler.removeCallbacks(it) }
        Timber.i("Stopped TandemSourceUploadWorker")
    }

    /** Run one upload now (does not affect the periodic schedule). */
    fun uploadNow() {
        scope.launch { uploadOnce() }
    }

    private fun scheduleNextUpload() {
        if (!isRunning) return
        val runnable = Runnable {
            scope.launch {
                uploadOnce()
                scheduleNextUpload()
            }
        }
        uploadRunnable = runnable
        handler.postDelayed(runnable, UPLOAD_INTERVAL_MINUTES * 60 * 1000L)
    }

    /**
     * One upload, when uploads are on and a sign-in is kept; otherwise nothing. Its outcome is
     * recorded in [login]. Never throws, except to cancel.
     */
    suspend fun uploadOnce() {
        if (!prefs.tandemSourceUploadEnabled()) {
            Timber.d("Tandem Source upload is disabled, skipping")
            return
        }
        val email = login.email
        val password = login.password
        if (email.isNullOrBlank() || password.isNullOrBlank()) {
            Timber.w("Tandem Source upload skipped: no sign-in stored")
            return
        }
        if (!uploading.compareAndSet(false, true)) {
            Timber.i("Tandem Source upload already in progress, skipping")
            return
        }
        try {
            val api = signIn(email, password)
            val outcome = upload(api)
            Timber.i("Tandem Source upload ${outcome.uploadId} done: ${outcome.historyRecords} records in ${outcome.rounds} rounds")
            login.uploaded(clock())
        } catch (e: CancellationException) {
            throw e
        } catch (e: TandemSourceAuthException.InvalidCredentials) {
            Timber.w("Tandem Source refused the sign-in; uploads wait for a new one")
            login.refuse()
        } catch (e: Exception) {
            Timber.e(e, "Tandem Source upload failed")
            login.failed(failureOf(e))
        } finally {
            uploading.set(false)
        }
    }

    companion object {
        /**
         * Our choice, not Tandem's: the web uploader runs only when its user starts it, and Tandem's
         * phone app uploads through another path every few minutes (docs/tandem-source-upload.md).
         */
        const val UPLOAD_INTERVAL_MINUTES = 60

        private var instance: TandemSourceUploadWorker? = null

        /** The US host: the only one an upload has been seen on. */
        private val ENDPOINTS = TandemSourceEndpoints.US

        private suspend fun httpUploader(email: String, password: String): UploaderApi {
            val auth = TandemSourceAuth.signIn(email, password, ENDPOINTS)
            return HttpUploaderApi(ENDPOINTS.sourceUrl, auth::bearerToken)
        }

        /** What the page says about [e], the reason an upload failed. */
        fun failureOf(e: Exception): UploadFailure = when (e) {
            is TandemSourceAuthException.Network -> UploadFailure.CantReach
            is TandemSourceAuthException -> UploadFailure.SignInFailed
            is PumpReadException -> UploadFailure.Pump
            is TandemSourceUploadException -> when (e.problem) {
                UploadProblem.NO_ANSWER -> UploadFailure.CantReach
                UploadProblem.REFUSED -> UploadFailure.Refused
                UploadProblem.PUMP -> UploadFailure.Pump
                UploadProblem.OTHER -> UploadFailure.Other
            }
            else -> UploadFailure.Other
        }

        /** The running worker, made with the pump connection when uploads are on. */
        fun startIfEnabled(runtime: TandemSourceUploadRuntime, context: Context) {
            val prefs = Prefs(context)
            if (!prefs.tandemSourceUploadEnabled()) return
            val worker = synchronized(this) {
                instance ?: TandemSourceUploadWorker(runtime.scope, prefs, TandemSourceLogin.of(context), upload = { runtime.newSession(it).run() })
                    .also { instance = it }
            }
            worker.start()
        }

        /**
         * Starts the worker if the pump service is running and uploads are on, and uploads once now:
         * for the Tandem Source page, after a sign-in or turning uploads on.
         */
        fun startAndUploadNow(context: Context) {
            val runtime = TandemSourceUploadRuntime.current ?: return
            startIfEnabled(runtime, context)
            synchronized(this) { instance }?.uploadNow()
        }

        fun stopIfRunning() {
            synchronized(this) {
                instance?.stop()
                instance = null
            }
        }
    }
}
