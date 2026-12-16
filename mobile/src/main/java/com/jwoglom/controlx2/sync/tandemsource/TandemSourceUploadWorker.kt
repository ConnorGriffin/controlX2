package com.jwoglom.controlx2.sync.tandemsource

import android.os.Handler
import android.os.Looper
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.sync.tandemsource.upload.HttpUploaderApi
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean

/** [TandemSourceCredentials] kept in ControlX2's prefs. */
class PrefsTandemSourceCredentials(private val prefs: Prefs) : TandemSourceCredentials {
    override val email: String? get() = prefs.tandemSourceEmail()
    override val password: String? get() = prefs.tandemSourcePassword()
}

/**
 * Periodic Tandem Source upload of the connected pump's history and settings, modeled on
 * NightscoutSyncWorker: CommService starts it when the pump connects, if
 * [Prefs.tandemSourceUploadEnabled] is on (off by default). Each run signs in afresh with
 * [credentials] and runs one upload session.
 */
class TandemSourceUploadWorker(
    private val runtime: TandemSourceUploadRuntime,
    private val prefs: Prefs,
    private val credentials: TandemSourceCredentials,
    private val endpoints: TandemSourceEndpoints = TandemSourceEndpoints.US,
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
        runtime.scope.launch { performUpload() }
    }

    private fun scheduleNextUpload() {
        if (!isRunning) return
        val runnable = Runnable {
            runtime.scope.launch {
                performUpload()
                scheduleNextUpload()
            }
        }
        uploadRunnable = runnable
        handler.postDelayed(runnable, UPLOAD_INTERVAL_MINUTES * 60 * 1000L)
    }

    private suspend fun performUpload() {
        if (!prefs.tandemSourceUploadEnabled()) {
            Timber.d("Tandem Source upload is disabled, skipping")
            return
        }
        val email = credentials.email
        val password = credentials.password
        if (email.isNullOrBlank() || password.isNullOrBlank()) {
            Timber.w("Tandem Source upload skipped: no credentials stored")
            return
        }
        if (!uploading.compareAndSet(false, true)) {
            Timber.i("Tandem Source upload already in progress, skipping")
            return
        }
        try {
            val auth = TandemSourceAuth.signIn(email, password, endpoints)
            val outcome = runtime.newSession(HttpUploaderApi(endpoints.sourceUrl, auth::bearerToken)).run()
            Timber.i("Tandem Source upload ${outcome.uploadId} done: ${outcome.historyRecords} records in ${outcome.rounds} rounds")
        } catch (e: Exception) {
            Timber.e(e, "Tandem Source upload failed")
        } finally {
            uploading.set(false)
        }
    }

    companion object {
        /** Unverified choice: Tandem's own uploaders' cadence is not established here. */
        const val UPLOAD_INTERVAL_MINUTES = 60

        private var instance: TandemSourceUploadWorker? = null

        fun startIfEnabled(runtime: TandemSourceUploadRuntime, prefs: Prefs) {
            if (!prefs.tandemSourceUploadEnabled()) return
            val worker = synchronized(this) {
                instance ?: TandemSourceUploadWorker(runtime, prefs, PrefsTandemSourceCredentials(prefs)).also { instance = it }
            }
            worker.start()
        }

        fun stopIfRunning() {
            synchronized(this) {
                instance?.stop()
                instance = null
            }
        }
    }
}
