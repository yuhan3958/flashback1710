package me.yuhan8954.flashback.replay

import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.ReplaySnapshotDelta

sealed class ReplayCheckpoint {

    abstract val timestampNanos: Long
    abstract val packetIndex: Int

    data class Full(
        override val timestampNanos: Long,
        override val packetIndex: Int,
        val snapshot: ReplaySnapshot,
    ) : ReplayCheckpoint()

    data class Delta(
        override val timestampNanos: Long,
        override val packetIndex: Int,
        val delta: ReplaySnapshotDelta,
    ) : ReplayCheckpoint()
}

data class ResolvedReplayCheckpoint(
    val timestampNanos: Long,
    val packetIndex: Int,
    val snapshot: ReplaySnapshot,
)

object ReplayCheckpointResolver {

    fun resolve(
        initialSnapshot: ReplaySnapshot,
        checkpoints: List<ReplayCheckpoint>,
        targetTimeNanos: Long,
    ): ResolvedReplayCheckpoint {
        val index = ReplaySegmentIndex(initialSnapshot, checkpoints, emptyList(), targetTimeNanos)
        val segment = index.find(targetTimeNanos)
        return ResolvedReplayCheckpoint(segment.startTimeNanos, segment.packetIndex, segment.snapshot)
    }
}
