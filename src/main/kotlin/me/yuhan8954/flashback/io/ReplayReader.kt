package me.yuhan8954.flashback.io

import me.yuhan8954.flashback.replay.CheckpointLocation
import me.yuhan8954.flashback.replay.CheckpointSource
import me.yuhan8954.flashback.replay.PacketFlow
import me.yuhan8954.flashback.replay.PacketSource
import me.yuhan8954.flashback.replay.RecordedPacket
import me.yuhan8954.flashback.replay.ReplayBootstrapPolicy
import me.yuhan8954.flashback.replay.ReplayCheckpoint
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotDeltaReader
import me.yuhan8954.flashback.snapshot.SnapshotReader
import java.io.Closeable
import java.io.DataInputStream
import java.io.EOFException
import java.io.File

/** One buffered cursor per reader. Lists are read-only views, valid until close. */
class ReplayReader(file: File, packetCacheBytes: Long = 2L shl 20) : Closeable {
    private class Record(
        val offset: Long,
        val length: Long,
        val type: Int,
        val crc: Int?,
        val timestamp: Long,
        val packetIndex: Int,
        val bootstrap: Boolean,
    )

    private val packetIndex = ArrayList<Record>()
    private val checkpointIndex = ArrayList<Record>()
    private val cache = ReplayCache<RecordedPacket>(packetCacheBytes)
    private val input = ReplayInput(file)
    private var closed = false
    internal var packetLoads = 0
        private set
    internal var checkpointLoads = 0
        private set

    val snapshot: ReplaySnapshot
    val durationNanos: Long
    val metadata: ReplayMetadata?
    val status: ReplayReadStatus
    val cleanClose: Boolean get() = status == ReplayReadStatus.CLEAN

    val packets: List<RecordedPacket> = object : AbstractList<RecordedPacket>(), PacketSource {
        override val size get() = packetIndex.size
        override fun get(index: Int) = loadPacket(index)
        override fun timestamp(index: Int) = packetIndex[index].timestamp
        override fun bootstrap(index: Int) = packetIndex[index].bootstrap
    }

    val checkpoints: List<ReplayCheckpoint> = object : AbstractList<ReplayCheckpoint>(), CheckpointSource {
        override val size get() = checkpointIndex.size
        override fun get(index: Int) = loadCheckpoint(index)
        override fun location(index: Int): CheckpointLocation {
            val entry = checkpointIndex[index]
            return CheckpointLocation(entry.timestamp, entry.packetIndex, entry.type == ReplayWriter.RECORD_FULL_CHECKPOINT)
        }
    }

    val packetTimes: List<Long> = times(packetIndex)
    val checkpointTimes: List<Long> = times(checkpointIndex)

    private fun times(records: List<Record>) = object : AbstractList<Long>() {
        override val size get() = records.size
        override fun get(index: Int) = records[index].timestamp
    }

    init {
        try {
            val data = input.data
            require(data.readInt() == ReplayWriter.MAGIC) { "Invalid Flashback replay" }
            val version = data.readInt()
            require(version in 6..ReplayWriter.FORMAT_VERSION) { "Unsupported replay version: $version" }
            metadata = if (version == 8) readMetadata(data) else null
            snapshot = SnapshotReader.read(data)
            status = scan(version)
            durationNanos = maxOf(packetTimes.lastOrNull() ?: 0L, checkpointTimes.lastOrNull() ?: 0L)
        } catch (error: Throwable) {
            input.close()
            throw error
        }
    }

    private fun scan(version: Int): ReplayReadStatus {
        val data = input.data
        val framed = version == 8
        while (true) {
            var insideFrame = false
            try {
                val type = if (version == 6) ReplayWriter.RECORD_PACKET else data.readUnsignedByte()
                val crc = if (framed) {
                    val length = data.readInt()
                    val expected = data.readInt()
                    if (length !in 0..ReplayWriter.MAX_RECORD_BYTES) return ReplayReadStatus.CORRUPT
                    if (length > input.size - input.offset) return ReplayReadStatus.TRUNCATED
                    input.begin(type, length)
                    insideFrame = true
                    if (type == ReplayWriter.RECORD_CLEAN_CLOSE) {
                        input.verify(expected)
                        return ReplayReadStatus.CLEAN
                    }
                    expected
                } else {
                    null
                }
                val offset = input.offset
                val timestamp = data.readLong()
                var bootstrap = false
                val cursor = when (type) {
                    ReplayWriter.RECORD_PACKET -> {
                        bootstrap = ReplayBootstrapPolicy.shouldReplay(readPacket(timestamp, false))
                        packetIndex.size
                    }
                    ReplayWriter.RECORD_FULL_CHECKPOINT, ReplayWriter.RECORD_DELTA_CHECKPOINT -> {
                        val index = data.readInt()
                        if (type == ReplayWriter.RECORD_FULL_CHECKPOINT) SnapshotReader.scan(data) else SnapshotDeltaReader.scan(data)
                        index
                    }
                    else -> error("Unknown replay record type: $type")
                }
                if (crc != null) input.verify(crc)
                val index = if (type == ReplayWriter.RECORD_PACKET) packetIndex else checkpointIndex
                index.add(Record(offset, input.offset - offset, type, crc, timestamp, cursor, bootstrap))
            } catch (_: EOFException) {
                return when {
                    !framed -> ReplayReadStatus.LEGACY
                    insideFrame -> ReplayReadStatus.CORRUPT
                    else -> ReplayReadStatus.TRUNCATED
                }
            } catch (failure: Exception) {
                if (!framed) throw failure
                return ReplayReadStatus.CORRUPT
            }
        }
    }

    private inline fun <T> load(entry: Record, decode: (DataInputStream) -> T): T {
        check(!closed)
        input.seek(entry.offset)
        if (entry.crc != null) input.begin(entry.type, entry.length.toInt())
        val result = decode(input.data)
        require(input.offset - entry.offset == entry.length)
        if (entry.crc != null) input.verify(entry.crc)
        return result
    }

    @Synchronized
    private fun loadPacket(index: Int): RecordedPacket {
        cache[index]?.let { return it }
        val entry = packetIndex[index]
        val packet = load(entry) { readPacket(it.readLong(), true) }
        packetLoads++
        cache.put(index, packet, entry.length + 256 + 2L * (packet.packetClass.length + (packet.channel?.length ?: 0)))
        return packet
    }

    @Synchronized
    private fun loadCheckpoint(index: Int): ReplayCheckpoint {
        val entry = checkpointIndex[index]
        checkpointLoads++
        return load(entry) { data ->
            val timestamp = data.readLong()
            val cursor = data.readInt()
            if (entry.type == ReplayWriter.RECORD_FULL_CHECKPOINT) {
                ReplayCheckpoint.Full(timestamp, cursor, SnapshotReader.read(data))
            } else {
                ReplayCheckpoint.Delta(timestamp, cursor, SnapshotDeltaReader.read(data))
            }
        }
    }

    @Synchronized
    override fun close() {
        closed = true
        cache.clear()
        input.close()
    }

    private fun readMetadata(input: DataInputStream) = ReplayMetadata(
        createdAtEpochMillis = input.readLong(),
        minecraftVersion = readString(input),
        flashbackVersion = readString(input),
        gtnhVersion = readNullableString(input),
        modFingerprint = readNullableString(input),
    )

    private fun readPacket(timestamp: Long, materialize: Boolean): RecordedPacket {
        val input = this.input.data
        val flowIndex = input.readUnsignedByte()
        require(flowIndex < PacketFlow.entries.size) { "Invalid packet flow: $flowIndex" }
        val packetClass = readString(input)
        require(packetClass.isNotEmpty()) { "Empty packet class" }
        val channel = readNullableString(input)
        val length = input.readInt()
        require(length in 0..ReplayWriter.MAX_PACKET_BYTES) { "Invalid packet length: $length" }
        if (length > this.input.remaining) throw EOFException("Packet exceeds record boundary")
        val payload = if (materialize) {
            ByteArray(length).also(input::readFully)
        } else {
            this.input.discard(length)
            ByteArray(0)
        }
        return RecordedPacket(timestamp, packetClass, payload, channel, PacketFlow.entries[flowIndex])
    }

    private fun readNullableString(input: DataInputStream): String? {
        val length = input.readInt()
        return if (length < 0) null else readString(input, length)
    }

    private fun readString(input: DataInputStream, length: Int = input.readInt()): String {
        require(length in 0..ReplayWriter.MAX_TEXT_BYTES) { "Invalid replay text length: $length" }
        val bytes = ByteArray(length)
        input.readFully(bytes)
        return bytes.toString(Charsets.UTF_8)
    }
}
