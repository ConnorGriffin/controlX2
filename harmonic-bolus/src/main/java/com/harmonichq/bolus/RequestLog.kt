package com.harmonichq.bolus

import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile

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
    /** A bolus's units, in tenths. */
    val tenths: Int = 0,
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
)

/**
 * Every request the phone has seen, kept in one append-only file. Each write
 * reaches the disk (fsync) before it returns, so a record is never lost to a
 * restart once the code after it runs. A later line for an id replaces an
 * earlier one. A line cut short by a crash mid-write is dropped on load: its
 * write never returned, so nothing acted on it.
 */
internal class RequestLog(dir: File) {
    private val file = File(dir, "requests.log")
    private val records = LinkedHashMap<String, Record>()

    init {
        dir.mkdirs()
        if (file.exists()) load()
    }

    @Synchronized
    operator fun get(id: String): Record? = records[id]

    @Synchronized
    fun all(): List<Record> = records.values.toList()

    @Synchronized
    fun write(record: Record): Record {
        FileOutputStream(file, true).use {
            it.write((encode(record) + "\n").toByteArray())
            it.fd.sync()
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
        VERSION, r.id, r.kind.name, r.sentAt, r.outcome.name, r.tenths, r.grams,
        r.target ?: "", r.pumpBolusId ?: "", r.asked, r.delivered ?: "", r.running,
    ).joinToString("\t")

    private fun decode(line: String): Record {
        val f = line.split("\t")
        check(f.size == 12 && f[0] == VERSION) { "unreadable request record: $line" }
        return Record(
            id = f[1],
            kind = Kind.valueOf(f[2]),
            sentAt = f[3].toLong(),
            outcome = Outcome.valueOf(f[4]),
            tenths = f[5].toInt(),
            grams = f[6].toInt(),
            target = f[7].ifEmpty { null },
            pumpBolusId = f[8].ifEmpty { null }?.toInt(),
            asked = f[9].toBoolean(),
            delivered = f[10].ifEmpty { null }?.toLong(),
            running = f[11].toBoolean(),
        )
    }

    private companion object {
        const val VERSION = "1"
    }
}
