package me.yuhan8954.flashback.io

import me.yuhan8954.flashback.replay.RecordedPacket
import me.yuhan8954.flashback.replay.ReplayPacketCursor
import me.yuhan8954.flashback.replay.ReplaySegmentIndex
import me.yuhan8954.flashback.snapshot.ReplayChunkSnapshot
import me.yuhan8954.flashback.snapshot.ReplayInventorySnapshot
import me.yuhan8954.flashback.snapshot.ReplayPlayerSnapshot
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotDelta
import me.yuhan8954.flashback.snapshot.SnapshotDeltaWriter
import me.yuhan8954.flashback.snapshot.SnapshotWriter
import java.io.DataOutputStream
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplayLazyReaderTest {
    private val file = Files.createTempFile("index", ".fbr").toFile().apply { deleteOnExit() }
    private val initial = ReplaySnapshot(
        0, 1, 0, 0, false, false, 0f, 0f,
        ReplayPlayerSnapshot(1, null, "Test", 0.0, 64.0, 0.0, 0f, 0f, 0.0, 0.0, 0.0, ReplayInventorySnapshot(0, emptyList(), emptyList())),
        listOf(ReplayChunkSnapshot(0, 0, IntArray(65536) { 1 }, ByteArray(65536), ByteArray(256))),
        emptyList(), emptyList(),
    )

    @Test
    fun randomReadsAndSequentialCursorUseMetadataOnlyForLookahead() {
        ReplayWriter(file, initial).use { writer ->
            repeat(128) { i ->
                writer.write(RecordedPacket(i.toLong(), "Packet", ByteArray(2048) { i.toByte() }))
            }
        }
        val reader = ReplayReader(file, packetCacheBytes = 3000)
        reader.use {
            assertEquals(127L, it.packetTimes.last())
            val cursor = ReplayPacketCursor(it.packets)
            assertEquals(0, reader.packetLoads)
            cursor.processThrough(2) { packet -> assertEquals(cursor.index, packet.payload.first().toInt()) }
            assertEquals(3, reader.packetLoads)
            assertEquals(2L, it.packets[2].timestampNanos)
            assertEquals(3, reader.packetLoads)
            for (i in listOf(127, 64, 1, 65, 0, 2)) assertEquals(i, it.packets[i].payload.last().toInt())
            assertEquals(9, reader.packetLoads)
        }
        assertFailsWith<IllegalStateException> { reader.packets[2] }
    }

    @Test
    fun resolveOnlySelectedAnchorAndDeltas() {
        ReplayWriter.recording(file, initial, 1024).use { writer ->
            repeat(6) { i ->
                val time = i + 1L
                writer.checkpoint(time, 0, initial.copy(worldTime = time), full = i % 3 == 0)
            }
        }
        ReplayReader(file).use { reader ->
            val index = ReplaySegmentIndex(reader.snapshot, reader.checkpoints, reader.packets, 6, cacheBytes = 400000)
            assertEquals(6, reader.checkpointTimes.size)
            assertEquals(0, reader.checkpointLoads)
            assertEquals(6L, index.find(6).snapshot.worldTime)
            assertEquals(3, reader.checkpointLoads)
            index.find(6)
            assertEquals(3, reader.checkpointLoads)
            assertEquals(1L, index.find(1).snapshot.worldTime)
            assertEquals(4, reader.checkpointLoads)
            assertEquals(6L, index.find(6).snapshot.worldTime)
            assertEquals(7, reader.checkpointLoads)
        }
    }

    @Test
    fun legacyUnframedCheckpointOffsets() {
        DataOutputStream(file.outputStream()).use {
            it.writeInt(ReplayWriter.MAGIC)
            it.writeInt(7)
            SnapshotWriter.write(it, initial)
            it.writeByte(ReplayWriter.RECORD_FULL_CHECKPOINT)
            it.writeLong(1)
            it.writeInt(0)
            SnapshotWriter.write(it, initial)
            it.writeByte(ReplayWriter.RECORD_DELTA_CHECKPOINT)
            it.writeLong(2)
            it.writeInt(0)
            SnapshotDeltaWriter.write(it, SnapshotDelta.create(initial, initial.copy(worldTime = 7)))
        }
        ReplayReader(file).use {
            assertEquals(ReplayReadStatus.LEGACY, it.status)
            assertEquals(0, it.checkpointLoads)
            assertEquals(7L, ReplaySegmentIndex(it.snapshot, it.checkpoints, it.packets, 2).find(2).snapshot.worldTime)
        }
    }

    @Test
    fun validChecksumCannotHideAnIncompleteCheckpoint() {
        ReplayWriter(file, initial).use {
            it.write(RecordedPacket(1, "ok", byteArrayOf(1)))
            it.writeFullCheckpoint(2, 1, initial)
            it.write(RecordedPacket(3, "unreachable", byteArrayOf(2)))
        }
        val bytes = file.readBytes()
        val raw = java.io.ByteArrayInputStream(bytes)
        val input = java.io.DataInputStream(raw)
        input.skipBytes(16)
        repeat(4) { input.skipBytes(input.readInt().coerceAtLeast(0)) }
        me.yuhan8954.flashback.snapshot.SnapshotReader.read(input)
        input.readByte()
        input.skipBytes(input.readInt() + 4)
        val offset = bytes.size - raw.available()
        val header = java.nio.ByteBuffer.wrap(bytes)
        val length = header.getInt(offset + 1) - 1
        header.putInt(offset + 1, length)
        val crc = java.util.zip.CRC32().apply {
            update(ReplayWriter.RECORD_FULL_CHECKPOINT)
            update(bytes, offset + 9, length)
        }
        header.putInt(offset + 5, crc.value.toInt())
        file.writeBytes(bytes)
        ReplayReader(file).use {
            assertEquals(ReplayReadStatus.CORRUPT, it.status)
            assertTrue(it.checkpoints.isEmpty())
            assertEquals("ok", it.packets.single().packetClass)
        }
    }

    @Test
    fun byteLruEvictsLeastRecentlyUsedAndBypassesOversize() {
        val cache = ReplayCache<String>(10)
        cache.put(1, "a", 5)
        cache.put(2, "b", 5)
        assertEquals("a", cache[1])
        cache.put(3, "c", 5)
        cache.put(4, "d", 11)
        assertNull(cache[2])
        assertNull(cache[4])
        assertTrue(cache.bytes <= 10)
        assertEquals("a", cache[1])
    }
}
