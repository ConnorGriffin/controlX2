package com.jwoglom.controlx2.sync.tandemsource

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.jwoglom.controlx2.sync.tandemsource.upload.DryRunUploaderApi
import kotlinx.coroutines.launch
import timber.log.Timber
import java.io.File

/**
 * Debug builds only. Runs one Tandem Source upload session with no network: the script is
 * synthesized by [DryRunUploaderApi], the pump reads are live (read-only allowlist), history comes
 * from storage. Writes the upload and transceive request bodies to the app's files dir.
 *
 *   adb shell am broadcast -n com.jwoglom.controlx2/.sync.tandemsource.TandemSourceDryRunReceiver --ei records 50
 *   adb logcat -s TandemSourceDryRun
 *   adb exec-out run-as com.jwoglom.controlx2 cat files/tandem-source-dry-run/upload.json > upload.json
 *   adb exec-out run-as com.jwoglom.controlx2 cat files/tandem-source-dry-run/transceive.json > transceive.json
 *
 * The receiver is exported but guarded by android.permission.DUMP, which adb's shell holds and
 * ordinary apps cannot.
 */
class TandemSourceDryRunReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val records = intent.getIntExtra(EXTRA_RECORDS, DEFAULT_RECORDS)
        val runtime = TandemSourceUploadRuntime.current
        if (runtime == null) {
            Timber.tag(TAG).w("CommService is not running; start ControlX2 and connect the pump first")
            return
        }
        val dir = File(context.filesDir, "tandem-source-dry-run")
        Timber.tag(TAG).i("starting dry run with the newest $records records")
        runtime.scope.launch {
            try {
                val api = DryRunUploaderApi(records)
                val outcome = runtime.newSession(api).run()
                dir.mkdirs()
                File(dir, "upload.json").writeText(api.uploadBody.orEmpty())
                File(dir, "transceive.json").writeText(api.transceiveBodies.joinToString("\n"))
                Timber.tag(TAG).i(
                    "done: ${outcome.historyRecords} history records; wrote ${dir.absolutePath}/upload.json and transceive.json"
                )
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "dry run failed")
            }
        }
    }

    private companion object {
        const val TAG = "TandemSourceDryRun"
        const val EXTRA_RECORDS = "records"
        const val DEFAULT_RECORDS = 50
    }
}
