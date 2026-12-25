package me.yuhan8954.flashback.io

import me.yuhan8954.flashback.replay.RecordedPacket
import me.yuhan8954.flashback.replay.ReplayCheckpoint
import me.yuhan8954.flashback.snapshot.ReplayInventorySnapshot
import me.yuhan8954.flashback.snapshot.ReplayPlayerSnapshot
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import net.minecraft.nbt.NBTTagCompound
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ReplayWriterTest {
    private val item = NBTTagCompound().apply { setInteger("count", 2) }
    private val world = ReplaySnapshot(
        0, 1, 0, 0, false, false, 0f, 0f,
        ReplayPlayerSnapshot(1, null, "Test", 0.0, 64.0, 0.0, 0f, 0f, 0.0, 0.0, 0.0, ReplayInventorySnapshot(0, listOf(item), emptyList())),
        emptyList(), emptyList(), emptyList(),
    )
    private val file = Files.createTempFile("writer", ".fbr").toFile().apply { deleteOnExit() }

    @Test
    fun concurrentProducersDrainWithinBudget() {
        val pool = Executors.newFixedThreadPool(4)
        val gate = CountDownLatch(1)
        val writer = ReplayWriter(file, world, queueBytes = 512)
        try {
            writer.use {
                val tasks = List(4) { id ->
                    pool.submit {
                        gate.await()
                        repeat(256) { i ->
                            val payload = ByteArray(128) { i.toByte() }
                            writer.write(RecordedPacket(1, "sender$id", payload))
                            payload.fill(0)
                        }
                    }
                }
                gate.countDown()
                tasks.forEach { it.get(30, TimeUnit.SECONDS) }
                writer.writeFullCheckpoint(1, 1024, world)
                item.setInteger("count", 9)
                writer.write(RecordedPacket(2, "end", ByteArray(1024)))
            }
        } finally {
            pool.shutdownNow()
        }
        assertTrue(writer.peakQueueBytes in 1..512L)
        val reader = ReplayReader(file)
        assertTrue(reader.cleanClose)
        assertEquals(1025, reader.packets.size)
        val grouped = reader.packets.groupBy { it.packetClass }
        repeat(4) { id ->
            assertEquals((0..255).toList(), grouped.getValue("sender$id").map { it.payload.first().toInt() and 255 })
        }
        val full = reader.checkpoints.single() as ReplayCheckpoint.Full
        assertEquals(1024, full.packetIndex)
        assertEquals(2, full.snapshot.player.inventory.mainInventory.single()!!.getInteger("count"))
        reader.close()
    }

    @Test
    fun ioAndSerializationFailuresReachClose() {
        val directory = Files.createTempDirectory("not-a-file").toFile().apply { deleteOnExit() }
        assertFailsWith<IOException> { ReplayWriter(directory, world).close() }
        val writer = ReplayWriter(file, world)
        writer.write(RecordedPacket(1, "good", ByteArray(1)))
        writer.write(RecordedPacket(2, "", ByteArray(1)))
        assertFailsWith<IOException> { writer.close() }
        assertFailsWith<IOException> { writer.checkHealthy() }
        val prefix = ReplayReader(file)
        assertEquals(ReplayReadStatus.TRUNCATED, prefix.status)
        assertEquals("good", prefix.packets.single().packetClass)
        prefix.close()
    }

    @Test
    fun interruptedProducerAbortsAndWakesConsumer() {
        val writer = ReplayWriter(file, world, queueBytes = 1)
        Thread.currentThread().interrupt()
        try {
            assertFailsWith<IOException> { writer.write(RecordedPacket(1, "data", ByteArray(1))) }
            assertTrue(Thread.currentThread().isInterrupted)
        } finally {
            Thread.interrupted()
        }
        assertFailsWith<IOException> { writer.close() }
        assertEquals(ReplayReadStatus.TRUNCATED, ReplayReader(file).use { it.status })
    }
}
