package me.yuhan8954.flashback.io

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.CRC32

/** Position counts consumed bytes, independent of read-ahead. Frame limits also apply to nested decoders. */
internal class ReplayInput private constructor(private val stream: FileInputStream) : BufferedInputStream(stream, 65536) {
    constructor(file: File) : this(FileInputStream(file))

    val data = DataInputStream(this)
    val size = stream.channel.size()
    var offset = 0L
        private set
    private val crc = CRC32()
    private var limit = Long.MAX_VALUE
    val remaining: Long get() = minOf(limit, size) - offset
    private val scratch = ByteArray(16384)

    fun seek(target: Long) {
        limit = Long.MAX_VALUE
        val delta = target - offset
        if (delta in -pos.toLong()..(count - pos).toLong()) {
            pos += delta.toInt()
        } else {
            stream.channel.position(target)
            pos = 0
            count = 0
        }
        offset = target
    }

    fun begin(type: Int, length: Int) {
        limit = offset + length
        crc.reset()
        crc.update(type)
    }

    fun verify(expected: Int) {
        require(offset == limit && crc.value.toInt() == expected) { "Invalid replay frame at $offset" }
        limit = Long.MAX_VALUE
    }

    fun discard(bytes: Int) {
        var left = bytes
        while (left > 0) {
            val n = minOf(left, scratch.size)
            data.readFully(scratch, 0, n)
            left -= n
        }
    }

    override fun read(): Int {
        if (offset >= limit) return -1
        val value = super.read()
        if (value >= 0) {
            offset++
            if (limit != Long.MAX_VALUE) crc.update(value)
        }
        return value
    }

    override fun read(bytes: ByteArray, start: Int, len: Int): Int {
        if (len == 0) return 0
        if (offset >= limit) return -1
        val n = super.read(bytes, start, minOf(len.toLong(), limit - offset).toInt())
        if (n > 0) {
            offset += n
            if (limit != Long.MAX_VALUE) crc.update(bytes, start, n)
        }
        return n
    }
}
