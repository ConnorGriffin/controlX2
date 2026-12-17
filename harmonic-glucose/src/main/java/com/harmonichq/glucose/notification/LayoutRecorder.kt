package com.harmonichq.glucose.notification

import android.content.Context
import java.io.File

/**
 * Keeps the layout of a Dexcom notification with every digit replaced by `#`,
 * so it can be shared without sharing a reading.
 */
class LayoutRecorder(context: Context) {
    private val dir = File(context.filesDir, "dexcom-layouts").apply { mkdirs() }

    fun record(snapshot: NotificationSnapshot, why: String): File {
        val file = File(dir, "layout-${System.currentTimeMillis()}.txt")
        file.writeText(describe(snapshot, why))
        dir.listFiles()?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
        return file
    }

    /** All recorded layouts, newest first, joined for sharing. */
    fun allText(): String =
        dir.listFiles().orEmpty().sortedByDescending { it.name }.joinToString("\n\n") { it.readText() }

    fun count(): Int = dir.listFiles()?.size ?: 0

    fun clear() {
        dir.listFiles()?.forEach { it.delete() }
    }

    companion object {
        const val KEEP = 20

        private val DIGIT = Regex("\\d")

        /** The notification's package, then its flags and parts with no digit left in them. */
        fun describe(s: NotificationSnapshot, why: String): String = buildString {
            appendLine("package: ${s.packageName}")
            appendLine("ongoing: ${s.ongoing}")
            appendLine("parser: ${redact(why)}")
            s.parts.forEach { appendLine("${redact(it.where)} = ${redact(it.text)}") }
        }

        fun redact(text: String) = text.replace(DIGIT, "#")
    }
}
