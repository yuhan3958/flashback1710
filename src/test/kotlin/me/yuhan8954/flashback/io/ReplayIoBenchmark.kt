package me.yuhan8954.flashback.io

import me.yuhan8954.flashback.replay.RecordedPacket
import me.yuhan8954.flashback.replay.ReplaySegmentIndex
import me.yuhan8954.flashback.snapshot.ReplayChunkSnapshot
import me.yuhan8954.flashback.snapshot.ReplayInventorySnapshot
import me.yuhan8954.flashback.snapshot.ReplayPlayerSnapshot
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotDelta
import java.lang.management.ManagementFactory
import java.lang.management.MemoryType
import java.nio.file.Files
import java.util.Random
import kotlin.system.measureNanoTime
import kotlin.test.Test

class ReplayIoBenchmark {
    @Test
    fun compare() {
        if (System.getenv("FBR_BENCH") != "1") return
        run(100)
        repeat(3) { run(1000) }
    }

    private fun run(ticks: Int) {
        val file = Files.createTempFile("bench", ".fbr").toFile()
        val world = ReplaySnapshot(
            0, 1, 0, 0, false, false, 0f, 0f,
            ReplayPlayerSnapshot(1, null, "Test", 0.0, 64.0, 0.0, 0f, 0f, 0.0, 0.0, 0.0, ReplayInventorySnapshot(0, emptyList(), emptyList())),
            List(8) { x -> ReplayChunkSnapshot(x, 0, IntArray(65536) { it / 512 }, ByteArray(65536), ByteArray(256)) },
            emptyList(), emptyList(),
        )
        val packet = RecordedPacket(0L, "bench.Packet", ByteArray(2048) { it.toByte() })
        val costs = LongArray(ticks)
        val writer = ReplayWriter(file, world)
        val write = measureNanoTime {
            writer.use {
                repeat(ticks) { tick ->
                    costs[tick] = measureNanoTime {
                        repeat(32) { i -> writer.write(packet.copy(timestampNanos = tick * 32L + i)) }
                        if (tick % 25 == 24) {
                            val index = (tick + 1) * 32
                            if (tick % 100 == 99) writer.writeFullCheckpoint(index - 1L, index, world)
                            else writer.writeDeltaCheckpoint(index - 1L, index, SnapshotDelta.create(world, world))
                        }
                    }
                }
            }
        }
        costs.sort()
        val peak = writer.javaClass.methods.find { it.name == "getPeakQueueBytes" }?.invoke(writer)
        System.gc()
        val pools = ManagementFactory.getMemoryPoolMXBeans().filter { it.type == MemoryType.HEAP }
        pools.forEach { it.resetPeakUsage() }
        lateinit var reader: ReplayReader
        lateinit var segments: ReplaySegmentIndex
        val open = measureNanoTime {
            reader = ReplayReader(file)
            segments = ReplaySegmentIndex(reader.snapshot, reader.checkpoints, reader.packets, reader.durationNanos)
        }
        var check = 0L
        val play = measureNanoTime {
            for (p in reader.packets) check += p.payload.size
        }
        val random = Random(42)
        val seek = LongArray(200) {
            val index = random.nextInt(reader.packets.size)
            measureNanoTime {
                val base = segments.find(index.toLong())
                check += base.snapshot.chunks.size
                for (i in base.packetIndex..index) check += reader.packets[i].payload.size
            }
        }.sorted()
        val heap = pools.sumOf { it.peakUsage.used } / 1048576
        println("BENCH ticks=$ticks p50us=${costs[ticks / 2] / 1000} p99us=${costs[ticks * 99 / 100] / 1000} maxus=${costs.last() / 1000} queue=$peak writeMs=${write / 1000000} openMs=${open / 1000000} playUs=${play / 1000} seekUs=${seek[100] / 1000},${seek[190] / 1000} peakMiB=$heap sum=$check")
        (reader as? java.io.Closeable)?.close()
        file.delete()
    }
}
