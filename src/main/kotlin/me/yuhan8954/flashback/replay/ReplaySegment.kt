package me.yuhan8954.flashback.replay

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

/**
 * Apply deltas once in time order when opening the file. A seek then uses the last checkpoint
 * at or before its target and processes the remaining packets. The first segment starts at zero.
 *
 * 파일을 열 때 델타를 시간순으로 한 번만 적용한다. 탐색할 때는 목표 시각 이하의
 * 마지막 체크포인트를 찾아 그 뒤의 패킷만 처리할 수 있다. 첫 구간은 항상 0에서 시작한다.
 */
class ReplaySegmentIndex(
    initialSnapshot: ReplaySnapshot,
    checkpoints: List<ReplayCheckpoint>,
    packets: List<RecordedPacket>,
    durationNanos: Long,
) {
    private val segments: List<ReplaySegment>
    val size: Int get() = segments.size

    init {
        val sorted = checkpoints.sortedBy { it.timestampNanos }
        var snapshot = initialSnapshot
        var anchorIndex = 0
        segments = buildList {
            add(ReplaySegment(0L, sorted.firstOrNull()?.timestampNanos ?: durationNanos, 0, snapshot, ReplayBootstrapBundle(0, 0)))
            sorted.forEachIndexed { index, checkpoint ->
                // Deltas build on the previous state. Only a full checkpoint resets the start of the mod packet range.
                // 델타는 직전 상태에 누적하지만, 모드 패킷의 재적용 시작점은 Full에서만 바뀐다.
                snapshot = when (checkpoint) {
                    is ReplayCheckpoint.Full -> {
                        anchorIndex = checkpoint.packetIndex.coerceIn(0, packets.size)
                        checkpoint.snapshot
                    }
                    is ReplayCheckpoint.Delta -> SnapshotDelta.apply(snapshot, checkpoint.delta)
                }
                add(
                    ReplaySegment(
                        startTimeNanos = checkpoint.timestampNanos,
                        endTimeNanos = sorted.getOrNull(index + 1)?.timestampNanos ?: durationNanos,
                        packetIndex = checkpoint.packetIndex,
                        snapshot = snapshot,
                        bootstrap = ReplayBootstrapBundle(anchorIndex, checkpoint.packetIndex.coerceIn(0, packets.size)),
                    ),
                )
            }
        }
    }

    fun find(targetTimeNanos: Long): ReplaySegment {
        // For equal timestamps, include every checkpoint through the last one.
        // 같은 시각의 체크포인트가 여러 개면 마지막 것까지 반영한다.
        var low = 0
        var high = segments.size
        while (low < high) {
            val middle = (low + high).ushr(1)
            if (segments[middle].startTimeNanos <= targetTimeNanos) low = middle + 1 else high = middle
        }
        return segments[(low - 1).coerceAtLeast(0)]
    }
}

object ReplayBootstrapPolicy {
    fun shouldReplay(packet: RecordedPacket): Boolean = packet.flow == PacketFlow.CLIENTBOUND && packet.packetClass == FMLProxyPacket::class.java.name
}
