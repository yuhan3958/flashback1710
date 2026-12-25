package me.yuhan8954.flashback.replay

import java.util.ArrayDeque

/**
 * Keeps recent frames in order. Immediate rewind requires both frame and journal coverage.
 *
 * 최근 프레임을 시간순으로 보관한다. 저널과 이 프레임이 모두 있는 구간만 즉시 역재생할 수 있다.
 */
class ReplayReverseHistory {
    private val frames = ArrayDeque<ReplayReverseFrame>()

    val earliestTimeNanos: Long? get() = frames.peekFirst()?.timestampNanos
    val latestTimeNanos: Long? get() = frames.peekLast()?.timestampNanos
    val coverage: ReplayReverseCoverage?
        get() = if (frames.isEmpty()) null else ReplayReverseCoverage(frames.first.timestampNanos, frames.last.timestampNanos)

    fun clear() = frames.clear()

    fun capture(session: ReplaySession, timestampNanos: Long, packetIndex: Int) {
        // After a rewind, replace the frame at this time and discard frames from the old future.
        // 되감고 다시 진행하면 같은 시각과 그 이후의 프레임은 이전 경로에 속한다.
        while (frames.isNotEmpty() && frames.last.timestampNanos >= timestampNanos) {
            frames.removeLast()
        }
        frames.addLast(ReplayReverseFrame.capture(session, timestampNanos, packetIndex))

        val minimumTime = (timestampNanos - HISTORY_DURATION_NANOS).coerceAtLeast(0L)
        while (frames.size > 1 && frames.first.timestampNanos < minimumTime) {
            frames.removeFirst()
        }
    }

    fun restoreAtOrBefore(session: ReplaySession, targetTimeNanos: Long): ReplayReverseFrame? {
        // Reverse playback usually starts near the newest frame, so search backwards.
        // 역재생은 보통 최신 프레임 근처에서 시작하므로 뒤에서 찾는다.
        val iterator = frames.descendingIterator()
        var newer: ReplayReverseFrame? = null
        while (iterator.hasNext()) {
            val frame = iterator.next()
            if (frame.timestampNanos <= targetTimeNanos) {
                val fraction = if (newer == null) {
                    0.0
                } else {
                    (targetTimeNanos - frame.timestampNanos).toDouble() / (newer.timestampNanos - frame.timestampNanos)
                }
                frame.restore(session, newer, fraction)
                // Interpolate motion only. Use the packet index from the last frame at or before the target.
                // 위치만 보간한다. 패킷 인덱스는 목표를 넘지 않은 프레임에서 가져온다.
                return frame
            }
            newer = frame
        }
        return null
    }

    fun memoryStats(): ReplayReverseMemoryStats {
        val count = frames.sumOf { it.entityTransformCount }
        return ReplayReverseMemoryStats(frames.size, count, ReplayReverseMemoryEstimator.estimate(frames.size, count))
    }

    companion object {
        const val HISTORY_DURATION_NANOS = 30_000_000_000L
    }
}

data class ReplayReverseMemoryStats(
    val frameCount: Int,
    val entityTransformCount: Int,
    val estimatedBytes: Long,
)

object ReplayReverseMemoryEstimator {

    fun estimate(
        frameCount: Int,
        entityTransformCount: Int,
    ): Long = frameCount.toLong() *
        FRAME_BYTES +
        entityTransformCount.toLong() *
        ENTITY_TRANSFORM_BYTES

    private const val FRAME_BYTES =
        128L

    private const val ENTITY_TRANSFORM_BYTES =
        128L
}
