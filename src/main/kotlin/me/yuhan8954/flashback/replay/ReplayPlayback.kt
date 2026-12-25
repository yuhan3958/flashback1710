package me.yuhan8954.flashback.replay

import me.yuhan8954.flashback.io.ReplayReader

/**
 * Tracks playback position and reverse history for one file. As [ReplayPlayer] advances the clock,
 * this class aligns the world and packet cursor. [ReplaySession.reset] replaces the world within the session.
 *
 * 한 파일의 재생 위치와 역재생 이력. [ReplayPlayer]가 시계를 움직이면 이 클래스가
 * 월드와 패킷 위치를 맞춘다. [ReplaySession.reset]은 같은 세션 안에서 월드를 교체한다.
 */
internal class ReplayPlayback(
    reader: ReplayReader,
    private val session: ReplaySession,
    private val clock: ReplayClock,
) {
    val durationNanos = reader.durationNanos
    val packetCount = reader.packets.size
    private val segments = ReplaySegmentIndex(reader.snapshot, reader.checkpoints, reader.packets, durationNanos)
    private val cursor = ReplayPacketCursor(reader.packets)
    private val processor = ReplayPacketProcessor(session)
    private val history = ReplayReverseHistory()
    private var lastCaptureNanos = Long.MIN_VALUE

    val processedPacketCount: Int get() = cursor.index
    var reconstructing = false
        private set

    private var position = 0L

    fun start() {
        session.world.startMutationJournal(0L)
        forward(0L)
        captureFrame(0L)
        System.getProperty("flashback.validateNanos")?.toLongOrNull()?.let(::validate)
    }

    fun advance() {
        val target = clock.currentTimeNanos
        if (target < position) reverseTo(target) else forward(target)
    }

    // Advance the same tick boundaries regardless of client FPS, speed or seek granularity.
    // Consume simulation here and clear the pending count before vanilla calls updateEntities/tick.
    private fun forward(target: Long) {
        val world = session.world
        val tick = ReplayClock.MINECRAFT_TICK_NANOS
        while (position / tick < target / tick) {
            val boundary = (position / tick + 1) * tick
            cursor.processThrough(boundary, processor::process)
            world.beginReplayTick(boundary)
            world.updateEntities()
            world.tick()
            world.mutationJournal.advanceTo(world, boundary)
            position = boundary
        }
        cursor.processThrough(target, processor::process)
        world.mutationJournal.advanceTo(world, target)
        world.seekReplayTime(target)
        position = target
    }

    fun captureIfDue() {
        val now = position
        if (clock.effectiveSpeed >= 0.0 && now - lastCaptureNanos >= ReplayClock.MINECRAFT_TICK_NANOS) {
            captureFrame(now)
        }
    }

    fun seek(target: Long) {
        withReconstruction {
            // Seeking forward in the same segment only requires the remaining packets.
            // 같은 구간에서 앞으로만 이동하면 이미 적용한 패킷을 다시 처리할 필요가 없다.
            if (segments.needsRestore(position, target)) {
                restoreSegment(segments.find(target))
            }
            forward(target)
            clock.seek(target)
        }
        history.clear()
        captureFrame(target)
    }

    private fun restoreSegment(segment: ReplaySegment) {
        session.world.suspendMutationJournal()
        session.reset(segment.snapshot)
        // Reset creates a new journal. Exclude packets that establish the baseline from its undo history.
        // reset 전후의 저널은 서로 다르다. 초기 상태를 만드는 패킷은 취소 대상에서 제외한다.
        session.world.suspendMutationJournal()
        cursor.bootstrap(segment.bootstrap, processor::process)
        cursor.reset(segment.packetIndex)
        position = segment.startTimeNanos
        session.world.correctReplayTime(segment.snapshot.worldTime, segment.snapshot.totalWorldTime, position)
        session.world.seekReplayTime(position)
        session.world.startMutationJournal(segment.startTimeNanos)
    }

    private fun reverseTo(target: Long) = withReconstruction {
        val frame = history.atOrBefore(target)
        val world = session.world
        if (frame == null ||
            ReplayReversePlanner.choose(frame.timestampNanos, world.mutationJournal.coverage, history.coverage) == ReplayReversePath.REBUILD
        ) {
            rebuildHistory(target)
        } else {
            // Undo to the exact same boundary as the saved transforms and cursor. Interpolating
            // toward the future here would leak packet effects across the target.
            world.undoMutationsTo(session, frame.timestampNanos)
            world.mutationJournal.withoutRecording { frame.restore(session, null, 0.0) }
            cursor.reset(frame.packetIndex)
            position = frame.timestampNanos
            lastCaptureNanos = position
            forward(target)
        }
    }

    private fun rebuildHistory(target: Long) {
        val end = target.coerceIn(0L, durationNanos)
        val start = (end - ReplayReverseHistory.HISTORY_DURATION_NANOS).coerceAtLeast(0L)

        // Start before the target so the next reverse tick can reuse this history.
        // 목표 시점보다 앞에서 시작해야 다음 역재생 틱도 같은 이력을 사용할 수 있다.
        withReconstruction {
            restoreSegment(segments.find(start))
            history.clear()
            forward(start)
        }
        captureFrame(start)

        var next = start + ReplayClock.MINECRAFT_TICK_NANOS
        while (next < end) {
            forward(next)
            captureFrame(next)
            next += ReplayClock.MINECRAFT_TICK_NANOS
        }
        // Keep the exact target as the final frame even when it falls between ticks.
        // 틱 경계 사이에 있는 목표도 마지막 프레임으로 남긴다.
        if (start < end) {
            forward(end)
            captureFrame(end)
        }
    }

    // Explicit, intrusive integration probe for a real Forge client. Leave playback paused at zero.
    private fun validate(requested: Long) {
        val target = requested.coerceIn(0L, durationNanos)
        val tick = ReplayClock.MINECRAFT_TICK_NANOS
        fun move(time: Long) {
            clock.seek(time)
            advance()
            captureIfDue()
        }
        fun state() = ReplayState.capture(session, position, cursor.index)
        fun compare(path: String, baseline: ReplayState) {
            val actual = state()
            val diff = baseline.differences(actual)
            val log = me.yuhan8954.flashback.Flashback1710.LOG
            if (diff.isEmpty()) log.info("Replay validation {} matched {}", path, baseline.hash)
            else log.error("Replay validation {} failed ({} differences): {}", path, diff.size, diff.take(64).joinToString("\n"))
        }

        while (target - position > tick) move(position + tick)
        move(target)
        val baseline = state()
        if (durationNanos > target) {
            move(minOf(durationNanos, target + tick))
            move(target)
            compare("reverse", baseline)
        }
        if (target > 0L) {
            move((target - tick).coerceAtLeast(0L))
            move(target)
            compare("forward-reverse-forward", baseline)
        }
        repeat(2) {
            withReconstruction { restoreSegment(segments.find(target)) }
            seek(target)
            compare("checkpoint seek " + it, baseline)
        }
        seek(0L)
    }

    private fun captureFrame(timeNanos: Long) {
        history.capture(session, timeNanos, cursor.index)
        lastCaptureNanos = timeNanos
    }

    private inline fun withReconstruction(action: () -> Unit) {
        val previous = reconstructing
        reconstructing = true
        try {
            action()
        } finally {
            reconstructing = previous
        }
    }
}
