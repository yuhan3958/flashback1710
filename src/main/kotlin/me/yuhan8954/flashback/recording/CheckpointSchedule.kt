package me.yuhan8954.flashback.recording

/**
 * Schedules both checkpoint intervals from recording time zero. A zero interval disables that kind.
 *
 * 녹화 시작(0ns)을 기준으로 두 주기를 관리한다. 0초로 설정한 주기는 비활성화한다.
 */
internal class CheckpointSchedule(deltaSeconds: Int, fullSeconds: Int) {
    enum class Kind { FULL, DELTA }

    private val deltaInterval = deltaSeconds * 1_000_000_000L
    private val fullInterval = fullSeconds * 1_000_000_000L
    private var nextDelta = nextAfter(0L, deltaInterval)
    private var nextFull = nextAfter(0L, fullInterval)

    // When both intervals expire on the same tick, one full snapshot covers both.
    // 같은 틱에 둘 다 도래하면 전체 스냅샷 하나로 두 주기를 충족한다.
    fun due(elapsedNanos: Long): Kind? = when {
        elapsedNanos >= nextFull -> Kind.FULL
        elapsedNanos >= nextDelta -> Kind.DELTA
        else -> null
    }

    /**
     * Call only after a successful write. Skip missed intervals because past world states are unavailable.
     *
     * 쓰기에 성공한 뒤에만 호출한다. 느린 틱으로 놓친 시점의 월드는 복원할 수 없으므로 건너뛴다.
     */
    fun written(kind: Kind, elapsedNanos: Long) {
        if (kind == Kind.FULL) nextFull = nextAfter(elapsedNanos, fullInterval)
        nextDelta = nextAfter(elapsedNanos, deltaInterval)
    }

    private fun nextAfter(time: Long, interval: Long): Long = if (interval <= 0L) Long.MAX_VALUE else (time / interval + 1) * interval
}
