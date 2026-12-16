package com.jwoglom.controlx2.sync.tandemsource.upload.records

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater

/**
 * The pump's USB serial frame, as the Tandem Source web uploader relays it, and the `received`
 * string that carries a run of frames to the cloud.
 *
 * Frame layout:
 *  - 0: sync 0x55
 *  - 1: opcode
 *  - 2: cargo length N
 *  - 3: cargo (N bytes)
 *  - 3+N: pump time the frame was sent, big-endian u32 seconds since 2008-01-01 (pump local)
 *  - 7+N: 16-bit sum of bytes 1 through 6+N, big-endian
 */
object UsbFrame {
    const val SYNC = 0x55

    fun encode(opcode: Int, cargo: ByteArray, pumpTimeSec: Long): ByteArray {
        require(opcode in 0..0xFF) { "opcode $opcode does not fit in a byte" }
        require(cargo.size <= 0xFF) { "cargo of ${cargo.size} bytes does not fit a one-byte length" }
        val frame = ByteArray(cargo.size + 9)
        frame[0] = SYNC.toByte()
        frame[1] = opcode.toByte()
        frame[2] = cargo.size.toByte()
        cargo.copyInto(frame, 3)
        val t = 3 + cargo.size
        frame[t] = (pumpTimeSec ushr 24).toByte()
        frame[t + 1] = (pumpTimeSec ushr 16).toByte()
        frame[t + 2] = (pumpTimeSec ushr 8).toByte()
        frame[t + 3] = pumpTimeSec.toByte()
        var sum = 0
        for (i in 1 until t + 4) sum += frame[i].toInt() and 0xFF
        frame[t + 4] = (sum ushr 8).toByte()
        frame[t + 5] = sum.toByte()
        return frame
    }

    /** base64 of the frames back to back, raw DEFLATE (no zlib or gzip header). */
    fun received(frames: List<ByteArray>): String {
        val stream = ByteArrayOutputStream()
        frames.forEach { stream.write(it) }
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        try {
            deflater.setInput(stream.toByteArray())
            deflater.finish()
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!deflater.finished()) {
                out.write(buf, 0, deflater.deflate(buf))
            }
            return Base64.getEncoder().encodeToString(out.toByteArray())
        } finally {
            deflater.end()
        }
    }
}
