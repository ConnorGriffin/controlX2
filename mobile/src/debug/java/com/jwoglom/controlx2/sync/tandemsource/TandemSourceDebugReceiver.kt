package com.jwoglom.controlx2.sync.tandemsource

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jwoglom.controlx2.Prefs
import com.jwoglom.controlx2.sync.tandemsource.upload.HttpUploaderApi
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Debug builds only, until a sign-in screen exists. Two adb-triggered actions:
 *
 * Store the Tandem Source sign-in (kept in ControlX2's prefs, plain text):
 *   read -r "EMAIL?Email: "; read -rs "PW?Password: "; echo
 *   adb shell am broadcast -n com.jwoglom.controlx2/.sync.tandemsource.TandemSourceDebugReceiver \
 *     --es action credentials --es email "'$EMAIL'" --es password "'$PW'"; unset PW
 *
 * Run one live upload now (the hourly upload stays off):
 *   adb shell am broadcast -n com.jwoglom.controlx2/.sync.tandemsource.TandemSourceDebugReceiver --es action upload
 *   adb logcat -s TandemSourceDebug
 *
 * Guarded by android.permission.DUMP, which adb's shell holds and ordinary apps cannot.
 */
class TandemSourceDebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = Prefs(context)
        when (intent.getStringExtra(EXTRA_ACTION)) {
            ACTION_CREDENTIALS -> {
                val email = intent.getStringExtra(EXTRA_EMAIL)
                val password = intent.getStringExtra(EXTRA_PASSWORD)
                if (email.isNullOrBlank() || password.isNullOrBlank()) {
                    Timber.tag(TAG).w("credentials not stored: email and password are both required")
                    return
                }
                prefs.setTandemSourceEmail(email)
                prefs.setTandemSourcePassword(password)
                Timber.tag(TAG).i("credentials stored")
            }
            ACTION_UPLOAD -> upload(prefs)
            else -> Timber.tag(TAG).w("unknown action; use --es action credentials|upload")
        }
    }

    private fun upload(prefs: Prefs) {
        val runtime = TandemSourceUploadRuntime.current
        if (runtime == null) {
            Timber.tag(TAG).w("CommService is not running; start ControlX2 and connect the pump first")
            return
        }
        val email = prefs.tandemSourceEmail()
        val password = prefs.tandemSourcePassword()
        if (email.isNullOrBlank() || password.isNullOrBlank()) {
            Timber.tag(TAG).w("no credentials stored; run the credentials action first")
            return
        }
        Timber.tag(TAG).i("starting live upload")
        runtime.scope.launch {
            try {
                val endpoints = TandemSourceEndpoints.US
                val auth = TandemSourceAuth.signIn(email, password, endpoints)
                Timber.tag(TAG).i("signed in")
                val outcome = runtime.newSession(HttpUploaderApi(endpoints.sourceUrl, auth::bearerToken)).run()
                Timber.tag(TAG).i("upload ${outcome.uploadId} done: ${outcome.historyRecords} history records in ${outcome.rounds} rounds")
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "upload failed")
            }
        }
    }

    private companion object {
        const val TAG = "TandemSourceDebug"
        const val EXTRA_ACTION = "action"
        const val EXTRA_EMAIL = "email"
        const val EXTRA_PASSWORD = "password"
        const val ACTION_CREDENTIALS = "credentials"
        const val ACTION_UPLOAD = "upload"
    }
}
