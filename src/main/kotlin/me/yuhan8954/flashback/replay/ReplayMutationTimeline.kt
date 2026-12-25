package me.yuhan8954.flashback.replay

import java.util.ArrayDeque

/**
 * Tracks time coverage separately from changes so even uneventful periods can be rewound.
 *
 * 기록 가능한 시간 범위와 실제 변경 내역을 따로 관리한다. 변경이 없던 구간도 되감을 수 있다.
 */
class ReplayMutationTimeline<T>(private val historyDurationNanos: Long) {
    private val entries = ArrayDeque<TimestampedValue<T>>()
    private var active = false
    private var currentTimeNanos = 0L
    private var retainedStartTimeNanos = 0L

    val coverage: ReplayReverseCoverage?
        get() = if (active) ReplayReverseCoverage(retainedStartTimeNanos, currentTimeNanos) else null

    fun start(timestampNanos: Long) {
        entries.clear()
        active = true
        currentTimeNanos = timestampNanos
        retainedStartTimeNanos = timestampNanos
    }

    fun clear() {
        entries.clear()
        active = false
        currentTimeNanos = 0L
        retainedStartTimeNanos = 0L
    }

    fun advanceTo(timestampNanos: Long) {
        check(active) { "Mutation timeline is not active" }
        currentTimeNanos = timestampNanos
        trim()
    }

    fun append(timestampNanos: Long, value: T) {
        check(active) { "Mutation timeline is not active" }
        require(timestampNanos >= retainedStartTimeNanos) { "Cannot append mutation before retained history" }
        currentTimeNanos = maxOf(currentTimeNanos, timestampNanos)
        entries.addLast(TimestampedValue(timestampNanos, value))
        trim()
    }

    fun removeAfter(targetTimeNanos: Long): List<T> {
        check(coverage?.contains(targetTimeNanos) == true) {
            "Target is outside retained mutation history: $targetTimeNanos"
        }
        // Forward playback includes the target timestamp. Undo only later changes, newest first.
        // 정방향은 목표 시각의 패킷까지 적용한다. 그보다 늦은 변경만 적용의 역순으로 취소한다.
        val removed = mutableListOf<T>()
        while (entries.isNotEmpty() && entries.last.timestampNanos > targetTimeNanos) {
            removed += entries.removeLast().value
        }
        currentTimeNanos = targetTimeNanos
        return removed
    }

    private fun trim() {
        // Rewinding cannot bring back discarded history.
        // 되감더라도 이미 버린 기록이 다시 생기지는 않는다.
        val minimum = (currentTimeNanos - historyDurationNanos).coerceAtLeast(0L)
        retainedStartTimeNanos = maxOf(retainedStartTimeNanos, minimum)
        while (entries.isNotEmpty() && entries.first.timestampNanos < retainedStartTimeNanos) {
            entries.removeFirst()
        }
    }
}

data class TimestampedValue<T>(val timestampNanos: Long, val value: T)
