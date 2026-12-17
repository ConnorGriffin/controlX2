package com.harmonichq.android

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Send a problem report: the app's debug logs, zipped, offered through Android's share sheet to
 * whoever he picks. Nothing is addressed to anyone: ControlX2's own support email is not used.
 */
fun shareProblemReport(context: Context) {
    val uri = FileProvider.getUriForFile(context, context.packageName, problemReport(context))
    val send = Intent(Intent.ACTION_SEND)
        .setType("application/zip")
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, "Harmonic problem report")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    context.startActivity(Intent.createChooser(send, "Send a problem report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/**
 * The debug logs ControlX2 writes (`debugLog-*.txt`, as its support bundle lists them), zipped,
 * with secrets taken out on the way:
 * - every value the app stores under a name for a code, secret, password, token, login or
 *   serial, in any of its preferences (the pump's pairing code among them), wherever it appears;
 * - the rest of any line that names a pairing code, secret, password or token, since ControlX2
 *   logs the code it sends and a rejected code it has since cleared.
 */
internal fun problemReport(context: Context): File {
    val secrets = storedSecrets(context)
    val logs = context.filesDir.listFiles { f -> f.isFile && f.name.startsWith("debugLog-") && f.name.endsWith(".txt") }
        ?.sortedBy { it.name }.orEmpty()
    val report = File(context.filesDir, "harmonic-problem-report.zip")
    ZipOutputStream(report.outputStream()).use { zip ->
        logs.forEach { log ->
            zip.putNextEntry(ZipEntry(log.name))
            val out = zip.bufferedWriter()
            log.useLines { lines -> lines.forEach { out.write(scrub(it, secrets)); out.newLine() } }
            out.flush()
            zip.closeEntry()
        }
    }
    return report
}

private val SecretName = Regex("code|secret|nonce|password|token|login|email|user|serial|auth", RegexOption.IGNORE_CASE)
private val SecretLine = Regex("pairing.?code|secret|password|token|authorization|bearer", RegexOption.IGNORE_CASE)

/** Stored values under a secret's name, longest first so one inside another is still caught. */
private fun storedSecrets(context: Context): List<String> {
    val names = File(context.applicationInfo.dataDir, "shared_prefs").listFiles().orEmpty().map { it.name.removeSuffix(".xml") }
    return names.flatMap { name ->
        context.getSharedPreferences(name, Context.MODE_PRIVATE).all
            .filterKeys { SecretName.containsMatchIn(it) }
            .values.mapNotNull { v -> (v as? String ?: (v as? Number)?.toString())?.takeIf { it.length >= 4 } }
    }.distinct().sortedByDescending { it.length }
}

private fun scrub(line: String, secrets: List<String>): String {
    var out = secrets.fold(line) { l, secret -> l.replace(secret, "[removed]") }
    SecretLine.find(out)?.let { out = out.substring(0, it.range.last + 1) + " [removed]" }
    return out
}
