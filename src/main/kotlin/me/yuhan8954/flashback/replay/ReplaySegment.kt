package me.yuhan8954.flashback.replay

import me.yuhan8954.flashback.io.ReplayCache
import me.yuhan8954.flashback.snapshot.estimatedBytes
import cpw.mods.fml.common.network.internal.FMLProxyPacket
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotDelta

data class ReplayBootstrapBundle(
    val startPacketIndex: Int,
    val endPacketIndex: Int,
)

data class ReplaySegment(
    val startTimeNanos: Long,
    val endTimeNanos: Long,
    val packetIndex: Int,
    val snapshot: ReplaySnapshot,
    val bootstrap: ReplayBootstrapBundle,
)

internal interface PacketSource : List<RecordedPacket> {
    fun timestamp(index: Int): Long
    fun bootstrap(index: Int): Boolean
}

internal data class CheckpointLocation(val timestamp: Long, val cursor: Int, val full: Boolean)

internal interface CheckpointSource : List<ReplayCheckpoint> {
    fun location(index: Int): CheckpointLocation
}

/** Search metadata only. Materialize a chain from the nearest full anchor or cached result. */
class ReplaySegmentIndex(
    private val initialSnapshot: ReplaySnapshot,
    private val checkpoints: List<ReplayCheckpoint>,
    packets: List<RecordedPacket>,
    private val durationNanos: Long,
    cacheBytes: Long = 32L shl 20,
) {
    private val packetCount = packets.size
    private val cache = ReplayCache<ReplaySnapshot>(cacheBytes)
    private val locations = checkpoints.indices.map { i ->
        val location = (checkpoints as? CheckpointSource)?.location(i) ?: checkpoints[i].let {
            CheckpointLocation(it.timestampNanos, it.packetIndex, it is ReplayCheckpoint.Full)
        }
        IndexedValue(i, location)
    }.sortedBy { it.value.timestamp }
    private val anchors = IntArray(locations.size)
    val size: Int get() = locations.size + 1

    init {
        var anchor = -1
        locations.forEachIndexed { i, entry ->
            if (entry.value.full) anchor = i
            anchors[i] = anchor
        }
    }

    private fun upperBound(targetTimeNanos: Long): Int {
        var low = 0
        var high = locations.size
        while (low < high) {
            val middle = (low + high).ushr(1)
            if (locations[middle].value.timestamp <= targetTimeNanos) low = middle + 1 else high = middle
        }
        return low
    }

    internal fun needsRestore(position: Long, target: Long) =
        target < position || upperBound(position) != upperBound(target)

    fun find(targetTimeNanos: Long): ReplaySegment {
        val low = upperBound(targetTimeNanos)
        val end = locations.getOrNull(low)?.value?.timestamp ?: durationNanos
        if (low == 0) return ReplaySegment(0L, end, 0, initialSnapshot, ReplayBootstrapBundle(0, 0))
        val index = low - 1
        val location = locations[index].value
        val anchor = locations.getOrNull(anchors[index])?.value?.cursor ?: 0
        return ReplaySegment(
            location.timestamp, end, location.cursor, resolve(index),
            ReplayBootstrapBundle(anchor.coerceIn(0, packetCount), location.cursor.coerceIn(0, packetCount)),
        )
    }

    private fun resolve(index: Int): ReplaySnapshot {
        val anchor = anchors[index].coerceAtLeast(0)
        var start = index
        while (start >= anchor && cache[start] == null) start--
        if (start == index) return checkNotNull(cache[index])
        var snapshot = cache[start] ?: initialSnapshot
        for (i in start + 1..index) {
            snapshot = when (val checkpoint = checkpoints[locations[i].index]) {
                is ReplayCheckpoint.Full -> checkpoint.snapshot
                is ReplayCheckpoint.Delta -> SnapshotDelta.apply(snapshot, checkpoint.delta)
            }
        }
        cache.put(index, snapshot, snapshot.estimatedBytes())
        return snapshot
    }
}

object ReplayBootstrapPolicy {
    fun shouldReplay(packet: RecordedPacket): Boolean = packet.flow == PacketFlow.CLIENTBOUND && packet.packetClass == FMLProxyPacket::class.java.name
}
