package me.yuhan8954.flashback.io

import me.yuhan8954.flashback.replay.RecordedPacket
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.ReplaySnapshotDelta
import me.yuhan8954.flashback.snapshot.SnapshotDelta
import me.yuhan8954.flashback.snapshot.SnapshotDeltaWriter
import me.yuhan8954.flashback.snapshot.SnapshotWriter
import me.yuhan8954.flashback.snapshot.detached
import me.yuhan8954.flashback.snapshot.estimatedBytes
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.util.ArrayDeque
import java.util.zip.CRC32

class ReplayWriter private constructor(
    private val file: File,
    initial: ReplaySnapshot,
    metadata: ReplayMetadata,
    private val queueBytes: Long,
    private val keepBaseline: Boolean,
) : Closeable {
    constructor(
        file: File,
        snapshot: ReplaySnapshot,
        metadata: ReplayMetadata = ReplayMetadata.current(),
        queueBytes: Long = 64L shl 20,
    ) : this(file, snapshot.detached(), metadata, queueBytes, false)

    private class Job(val bytes: Long, val write: () -> Unit)

    private val monitor = Object()
    private val queue = ArrayDeque<Job>()
    private var queued = 0L
    private var idle = false
    private var committed = false
    private var closing = false

    @Volatile
    private var failure: Throwable? = null

    @Volatile
    var peakQueueBytes = 0L
        private set

    // Owned exclusively by the worker.
    private val frame = Frame()
    private lateinit var output: DataOutputStream
    private lateinit var baseline: ReplaySnapshot
    private val worker = Thread(::runWriter, "Flashback replay writer").apply { isDaemon = true }

    init {
        require(queueBytes > 0)
        // The initial world goes directly to the worker, outside the pending record budget.
        queue.add(Job(0L) {
            writeHeader(initial, metadata)
            if (keepBaseline) baseline = initial
        })
        worker.start()
    }

    fun write(packet: RecordedPacket) = submit(
        192L + packet.payload.size + 2L * (packet.packetClass.length + (packet.channel?.length ?: 0)),
    ) {
        val detached = packet.copy(payload = packet.payload.copyOf())
        return@submit { writePacket(detached) }
    }

    fun writeFullCheckpoint(timestampNanos: Long, packetIndex: Int, snapshot: ReplaySnapshot) =
        submit(snapshot.estimatedBytes()) {
            val detached = snapshot.detached()
            return@submit { writeFull(timestampNanos, packetIndex, detached) }
        }

    fun writeDeltaCheckpoint(timestampNanos: Long, packetIndex: Int, delta: ReplaySnapshotDelta) =
        submit(delta.snapshot.estimatedBytes() + delta.removedEntityIds.size * 4L +
            48L * (delta.removedChunks.size + delta.removedTileEntities.size)) {
            val detached = ReplaySnapshotDelta(
                delta.snapshot.detached(), delta.removedChunks.toList(),
                delta.removedTileEntities.toList(), delta.removedEntityIds.copyOf(),
            )
            return@submit { writeDelta(timestampNanos, packetIndex, detached) }
        }

    // SnapshotCapture allocates fresh chunk arrays. Transfer those once, copying any shared NBT.
    internal fun checkpoint(time: Long, index: Int, snapshot: ReplaySnapshot, full: Boolean) {
        check(keepBaseline)
        submit(snapshot.estimatedBytes()) {
            val next = snapshot.detached(copyChunks = false)
            return@submit {
                if (full) writeFull(time, index, next) else writeDelta(time, index, SnapshotDelta.create(baseline, next))
                baseline = next
            }
        }
    }

    fun checkHealthy() {
        failure?.let { throw IOException("Replay recording failed", it) }
    }

    // Serialize producers even when one is blocked. The consumer never takes the producer lock.
    @Synchronized
    private fun submit(bytes: Long, detach: () -> () -> Unit) {
        try {
            synchronized(monitor) {
                fun full() = if (bytes > queueBytes) !idle || queue.isNotEmpty() else bytes > queueBytes - queued
                while (!closing && full()) {
                    monitor.wait()
                }
                checkHealthy()
                check(!closing) { "ReplayWriter is already closed" }
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                val job = Job(bytes, detach())
                queue.addLast(job)
                queued += bytes
                monitor.notifyAll()
                // One indivisible oversize record may only be handed directly to the worker.
                if (bytes > queueBytes) {
                    while (queue.isNotEmpty() && failure == null) monitor.wait()
                    checkHealthy()
                } else {
                    peakQueueBytes = maxOf(peakQueueBytes, queued)
                }
            }
        } catch (interrupted: InterruptedException) {
            abort(interrupted)
            Thread.currentThread().interrupt()
            throw IOException("Interrupted while recording", interrupted)
        }
    }

    private fun next(): Job? = synchronized(monitor) {
        while (queue.isEmpty() && !closing) {
            idle = true
            monitor.notifyAll()
            monitor.wait()
        }
        idle = false
        val job = queue.pollFirst() ?: return null
        queued -= job.bytes
        monitor.notifyAll()
        job
    }

    private fun runWriter() {
        try {
            file.parentFile?.mkdirs()
            output = DataOutputStream(BufferedOutputStream(FileOutputStream(file), 65536))
            output.use {
                while (true) {
                    val job = next() ?: break
                    job.write()
                }
            }
            // Finish and close the data stream successfully before committing a marker.
            synchronized(monitor) {
                if (failure != null) return
                val end = file.length()
                try {
                    output = DataOutputStream(FileOutputStream(file, true))
                    output.use { writeRecord(RECORD_CLEAN_CLOSE) }
                    committed = true
                } catch (error: Throwable) {
                    runCatching { RandomAccessFile(file, "rw").use { it.setLength(end) } }
                        .onFailure { error.addSuppressed(it) }
                    throw error
                }
            }
        } catch (error: Throwable) {
            synchronized(monitor) {
                queue.clear()
                abort(error)
            }
        }
    }

    internal fun abort(error: Throwable) = synchronized(monitor) {
        if (!committed && failure == null) failure = error
        closing = true
        monitor.notifyAll()
    }

    @Synchronized
    override fun close() {
        var interrupted = Thread.interrupted()
        synchronized(monitor) {
            if (interrupted && !closing) abort(InterruptedException())
            closing = true
            monitor.notifyAll()
        }
        while (worker.isAlive) {
            try {
                worker.join()
            } catch (error: InterruptedException) {
                interrupted = true
                abort(error)
            }
        }
        if (interrupted) Thread.currentThread().interrupt()
        checkHealthy()
    }

    private fun writeHeader(snapshot: ReplaySnapshot, metadata: ReplayMetadata) {
        output.writeInt(MAGIC)
        output.writeInt(FORMAT_VERSION)
        output.writeLong(metadata.createdAtEpochMillis)
        writeString(output, metadata.minecraftVersion)
        writeString(output, metadata.flashbackVersion)
        writeNullableString(output, metadata.gtnhVersion)
        writeNullableString(output, metadata.modFingerprint)
        SnapshotWriter.write(output, snapshot)
    }

    private fun writePacket(packet: RecordedPacket) {
        writeRecord(RECORD_PACKET) { record ->
            require(packet.packetClass.isNotEmpty()) { "Empty packet class" }
            require(packet.payload.size <= MAX_PACKET_BYTES) { "Packet payload is too large: ${packet.payload.size}" }
            record.writeLong(packet.timestampNanos)
            record.writeByte(packet.flow.ordinal)
            writeString(record, packet.packetClass)
            writeNullableString(record, packet.channel)
            record.writeInt(packet.payload.size)
            record.write(packet.payload)
        }
    }

    private fun writeFull(timestampNanos: Long, packetIndex: Int, snapshot: ReplaySnapshot) {
        writeRecord(RECORD_FULL_CHECKPOINT) { record ->
            record.writeLong(timestampNanos)
            record.writeInt(packetIndex)
            SnapshotWriter.write(record, snapshot)
        }
    }

    private fun writeDelta(timestampNanos: Long, packetIndex: Int, delta: ReplaySnapshotDelta) {
        writeRecord(RECORD_DELTA_CHECKPOINT) { record ->
            record.writeLong(timestampNanos)
            record.writeInt(packetIndex)
            SnapshotDeltaWriter.write(record, delta)
        }
    }

    private class Frame : ByteArrayOutputStream(4096) {
        val data = DataOutputStream(this)
        private val crc = CRC32()

        override fun write(bytes: ByteArray, off: Int, len: Int) {
            require(len <= MAX_RECORD_BYTES - count) { "Oversized replay frame" }
            super.write(bytes, off, len)
        }

        override fun write(value: Int) {
            require(count < MAX_RECORD_BYTES) { "Oversized replay frame" }
            super.write(value)
        }

        fun emit(output: DataOutputStream, type: Int) {
            crc.reset()
            crc.update(type)
            crc.update(buf, 0, count)
            output.writeByte(type)
            output.writeInt(count)
            output.writeInt(crc.value.toInt())
            writeTo(output)
            reset()
            if (buf.size > 1024 * 1024) buf = ByteArray(4096)
        }
    }

    private fun writeRecord(type: Int, writer: (DataOutputStream) -> Unit = {}) {
        writer(frame.data)
        frame.emit(output, type)
    }

    companion object {
        internal fun recording(file: File, snapshot: ReplaySnapshot, budget: Long) =
            ReplayWriter(file, snapshot.detached(copyChunks = false), ReplayMetadata.current(), budget, true)

        const val MAGIC = 0x46425231

        const val FORMAT_VERSION = 8
        const val LEGACY_FORMAT_VERSION = 7

        const val RECORD_PACKET = 0
        const val RECORD_FULL_CHECKPOINT = 1
        const val RECORD_DELTA_CHECKPOINT = 2
        const val RECORD_CLEAN_CLOSE = 3

        const val MAX_RECORD_BYTES = 64 * 1024 * 1024
        const val MAX_PACKET_BYTES = 64 * 1024 * 1024
        const val MAX_TEXT_BYTES = 4096

        internal fun recordCrc(type: Int, payload: ByteArray): Int = CRC32().apply {
            update(type)
            update(payload)
        }.value.toInt()

        internal fun writeString(output: DataOutputStream, value: String) {
            val bytes = value.toByteArray(Charsets.UTF_8)
            require(bytes.size <= MAX_TEXT_BYTES) { "Replay text field is too large: ${bytes.size}" }
            output.writeInt(bytes.size)
            output.write(bytes)
        }

        internal fun writeNullableString(output: DataOutputStream, value: String?) {
            if (value == null) output.writeInt(-1) else writeString(output, value)
        }
    }
}
