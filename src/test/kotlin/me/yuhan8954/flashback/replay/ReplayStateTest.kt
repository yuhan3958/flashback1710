package me.yuhan8954.flashback.replay

import me.yuhan8954.flashback.snapshot.ReplayChunkSnapshot
import me.yuhan8954.flashback.snapshot.ReplayInventorySnapshot
import me.yuhan8954.flashback.snapshot.ReplayPlayerSnapshot
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.ReplayTileEntitySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotDelta
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class ReplayStateTest {
    private fun snapshot(reverse: Boolean = false): ReplaySnapshot {
        val nested = NBTTagCompound()
        // Colliding HashMap keys expose iteration-order dependence.
        for (key in if (reverse) listOf("Aa", "BB") else listOf("BB", "Aa")) nested.setString(key, key)
        val tag = NBTTagCompound()
        tag.setTag("items", NBTTagList().apply { appendTag(nested) })
        val chunks = List(2) { ReplayChunkSnapshot(it, 0, intArrayOf(3), byteArrayOf(1), byteArrayOf(2)) }
        return ReplaySnapshot(
            0, 1, 10, 20, false, false, 0f, 0f,
            ReplayPlayerSnapshot(1, null, "Test", 0.0, 64.0, 0.0, 0f, 0f, 0.0, 0.0, 0.0, ReplayInventorySnapshot(0, listOf(tag), emptyList())),
            if (reverse) chunks.reversed() else chunks,
            listOf(ReplayTileEntitySnapshot(1, 2, 3, tag)), emptyList(),
        )
    }

    @Test
    fun canonicalPathsAndNestedTags() {
        val expected = ReplayState.from(snapshot(), 10, 1)
        val other = snapshot(true)
        assertEquals(expected.hash, ReplayState.from(other, 10, 1).hash)
        other.chunks.first().metadata[0]++
        other.tileEntities.single().nbt.setInteger("power", 3)
        val actual = ReplayState.from(other, 10, 2)
        assertNotEquals(expected.hash, actual.hash)
        assertEquals(expected.branches["world"], actual.branches["world"])
        val paths = expected.differences(actual).map { it.substringBefore(':') }
        assertTrue(paths.containsAll(listOf("chunks/1,0/0/meta", "tiles/1,2,3/power", "player/main/0/power", "replay/packet")))
    }

    @Test
    fun inclusiveCursorMatchesRepeatedSeekAndReverseBetweenFrames() {
        val initial = snapshot()
        val packets = listOf(0L, 5L, 5L, 7L, 9L).map { RecordedPacket(it, "add", byteArrayOf(1)) }
        val cursor = ReplayPacketCursor(packets)
        var world = initial
        val journal = ReplayMutationTimeline<ReplaySnapshot>(100)
        journal.start(0)
        fun advance(time: Long): String {
            cursor.processThrough(time) {
                journal.append(it.timestampNanos, world)
                world = world.copy(worldTime = world.worldTime + it.payload.single())
            }
            return ReplayState.from(world, time, cursor.index).hash
        }
        advance(0)
        val full = ReplayCheckpoint.Full(5, 2, initial.copy(worldTime = 12))
        advance(5)
        val delta = ReplayCheckpoint.Delta(5, 3, SnapshotDelta.create(full.snapshot, world))
        val expected = advance(8)
        val end = advance(9)
        journal.removeAfter(5).forEach { world = it }
        cursor.reset(3)
        assertEquals(expected, advance(8))
        assertEquals(end, advance(9))
        repeat(2) {
            val checkpoint = ReplayCheckpointResolver.resolve(initial, listOf(full, delta), 8)
            world = checkpoint.snapshot
            cursor.reset(checkpoint.packetIndex)
            journal.start(checkpoint.timestampNanos)
            assertEquals(expected, advance(8))
        }
        assertFailsWith<IllegalArgumentException> { journal.append(6, initial) }
    }

    @Test
    fun checkpointAndFrozenClockKeepTheirOwnEpoch() {
        val tick = ReplayClock.MINECRAFT_TICK_NANOS
        val base = ReplayTimeBase(20 * tick, 4, 42)
        assertEquals(4L, base.dayAt(20 * tick))
        assertEquals(43L, base.totalAt(21 * tick))
        assertEquals(4L, base.copy(worldTime = -4).dayAt(22 * tick))
    }
}
