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

    fun start() {
        session.world.startMutationJournal(0L)
        captureFrame(0L)
    }

    fun advanceFrom(previousTimeNanos: Long) {
        val target = clock.currentTimeNanos
        if (target < previousTimeNanos) {
            reverseTo(target)
        } else {
            cursor.processThrough(target, processor::process)
        }
        session.world.beginReplayTick(clock.currentTimeNanos)
    }

    fun captureIfDue() {
        val now = clock.currentTimeNanos
        if (clock.effectiveSpeed >= 0.0 && now - lastCaptureNanos >= ReplayClock.MINECRAFT_TICK_NANOS) {
            captureFrame(now)
        }
    }

    fun seek(target: Long) {
        val segment = segments.find(target)
        withReconstruction {
            // Seeking forward in the same segment only requires the remaining packets.
            // 같은 구간에서 앞으로만 이동하면 이미 적용한 패킷을 다시 처리할 필요가 없다.
            if (target < clock.currentTimeNanos || segment.startTimeNanos > clock.currentTimeNanos) {
                restoreSegment(segment)
            }
            fastForwardTo(target)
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
        alignTime(segment.startTimeNanos)
        session.world.startMutationJournal(segment.startTimeNanos)
    }

    private fun fastForwardTo(target: Long) {
        cursor.processThrough(target) { packet ->
            // S03 time updates read the clock during processing. Expose each packet's timestamp while seeking.
            // 예를 들어 S03 시간 보정은 처리 시점의 시계를 읽는다. 탐색 중에는 패킷 시각을 보여 준다.
            clock.seek(packet.timestampNanos)
            processor.process(packet)
        }
        alignTime(target)
    }

    private fun alignTime(target: Long) {
        clock.seek(target)
        session.world.seekReplayTime(target)
    }

    private fun reverseTo(target: Long) {
        val path = ReplayReversePlanner.choose(target, session.world.mutationJournal.coverage, history.coverage)
        if (path == ReplayReversePath.IN_PLACE) {
            session.world.undoMutationsTo(session, target)
        } else {
            rebuildHistory(target)
        }

        var frame = restoreFrame(target)
        if (frame == null && path == ReplayReversePath.IN_PLACE) {
            rebuildHistory(target)
            frame = restoreFrame(target)
        }
        if (frame == null) {
            clock.pause()
            return
        }

        cursor.reset(frame.packetIndex)
        alignTime(target)
    }

    // Suspend the current world's journal so restoring a frame does not create another change.
    // 다시 만든 월드의 저널에서 기록을 막아야 복원 자체가 새 변경으로 남지 않는다.
    private fun restoreFrame(target: Long): ReplayReverseFrame? = session.world.mutationJournal.withoutRecording { history.restoreAtOrBefore(session, target) }

    private fun rebuildHistory(target: Long) {
        val end = target.coerceIn(0L, durationNanos)
        val start = (end - ReplayReverseHistory.HISTORY_DURATION_NANOS).coerceAtLeast(0L)

        // Start before the target so the next reverse tick can reuse this history.
        // 목표 시점보다 앞에서 시작해야 다음 역재생 틱도 같은 이력을 사용할 수 있다.
        withReconstruction {
            restoreSegment(segments.find(start))
            history.clear()
            fastForwardTo(start)
        }
        captureFrame(start)

        var next = start + ReplayClock.MINECRAFT_TICK_NANOS
        while (next < end) {
            fastForwardTo(next)
            captureFrame(next)
            next += ReplayClock.MINECRAFT_TICK_NANOS
        }
        // Keep the exact target as the final frame even when it falls between ticks.
        // 틱 경계 사이에 있는 목표도 마지막 프레임으로 남긴다.
        if (start < end) {
            fastForwardTo(end)
            captureFrame(end)
        }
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
