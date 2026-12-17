package com.harmonichq.bolus

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption

/** An id the log can hold: printable, no spaces, at most 64 characters. */
internal val REQUEST_ID = Regex("[\\x21-\\x7E]{1,64}")

/** The log could not be written; nothing more is written to it in this process. */
internal class RequestLogBroken(cause: Throwable?) : IOException("the request log cannot be written", cause)

/** Makes a new file's entry in [dir] survive a crash. */
internal fun syncFolder(dir: File) {
    FileChannel.open(dir.toPath(), StandardOpenOption.READ).use { it.force(true) }
}

internal enum class Kind { BOLUS, CHECK, CANCEL, CARBS }

/**
 * One request and what came of it. A bolus's record is also the bolus's state,
 * which moves on after its own request is answered: a cancel or a check can
 * change it.
 */
internal data class Record(
    val id: String,
    val kind: Kind,
    val sentAt: Long,
    val outcome: Outcome,
    /** A bolus's units, in hundredths. */
    val hundredths: Int = 0,
    /** Logged carbs, or the bolus's carbs. */
    val grams: Int = 0,
    /** The bolus a check or cancel names. */
    val target: String? = null,
    /** The id the pump gave this bolus. */
    val pumpBolusId: Int? = null,
    /** True once the message that delivers insulin may have left for the pump. */
    val asked: Boolean = false,
    val delivered: Long? = null,
    val running: Boolean = false,
    /** The serial of the pump [pumpBolusId] belongs to. */
    val pumpSid: Int? = null,
    /** An unresolved bolus the pump has since read idle twice, 10 seconds apart: no longer in progress. */
    val released: Boolean = false,
)

/**
 * Every request the phone has seen, kept in one append-only file. Each write
 * reaches the disk (fsync) before it returns, so a record is never lost to a
 * restart once the code after it runs. A later line for an id replaces an
 * earlier one. A line cut short by a crash mid-write is dropped on load: its
 * write never returned, so nothing acted on it. After a failed write the log
 * is [broken] and takes no more writes, rather than add to a broken line.
 */
internal class RequestLog(dir: File, syncDir: (File) -> Unit) {
    private val file = File(dir, "requests.log")
    private val records = LinkedHashMap<String, Record>()

    @Volatile
    var broken = false
        private set

    init {
        if (!dir.exists()) {
            dir.mkdirs()
            // The new folder's own entry, in the app's files folder.
            dir.absoluteFile.parentFile?.let(syncDir)
        }
        if (file.exists()) {
            load()
        } else {
            file.createNewFile()
            syncDir(dir)
        }
    }

    @Synchronized
    operator fun get(id: String): Record? = records[id]

    @Synchronized
    fun all(): List<Record> = records.values.toList()

    @Synchronized
    fun write(record: Record): Record {
        require(REQUEST_ID.matches(record.id) && (record.target == null || REQUEST_ID.matches(record.target))) {
            "a request record the log cannot hold: $record"
        }
        if (broken) throw RequestLogBroken(null)
        val line = (encode(record) + "\n").toByteArray()
        try {
            FileOutputStream(file, true).use {
                it.write(line)
                it.fd.sync()
            }
        } catch (e: IOException) {
            broken = true
            throw RequestLogBroken(e)
        }
        records[record.id] = record
        return record
    }

    private fun load() {
        val bytes = file.readBytes()
        val end = bytes.lastIndexOf('\n'.code.toByte()) + 1
        if (end < bytes.size) RandomAccessFile(file, "rw").use { it.setLength(end.toLong()) }
        String(bytes, 0, end).lineSequence().filter { it.isNotEmpty() }.forEach {
            val record = decode(it)
            records[record.id] = record
        }
    }

    private fun encode(r: Record) = listOf(
        VERSION, r.id, r.kind.name, r.sentAt, r.outcome.name, r.hundredths, r.grams,
        r.target ?: "", r.pumpBolusId ?: "", r.asked, r.delivered ?: "", r.running,
        r.pumpSid ?: "", r.released,
    ).joinToString("\t")

    private fun decode(line: String): Record {
        val f = line.split("\t")
        check(f.size == 14 && (f[0] == VERSION || f[0] == TENTHS)) { "unreadable request record: $line" }
        return Record(
            id = f[1],
            kind = Kind.valueOf(f[2]),
            sentAt = f[3].toLong(),
            outcome = Outcome.valueOf(f[4]),
            hundredths = f[5].toInt() * if (f[0] == TENTHS) 10 else 1,
            grams = f[6].toInt(),
            target = f[7].ifEmpty { null },
            pumpBolusId = f[8].ifEmpty { null }?.toInt(),
            asked = f[9].toBoolean(),
            delivered = f[10].ifEmpty { null }?.toLong(),
            running = f[11].toBoolean(),
            pumpSid = f[12].ifEmpty { null }?.toInt(),
            released = f[13].toBoolean(),
        )
    }

    private companion object {
        const val VERSION = "3"
        /** The version before units were hundredths: its units are tenths. */
        const val TENTHS = "2"
    }
}
