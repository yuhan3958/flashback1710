package me.yuhan8954.flashback.replay

/**
 * [index] points to the next packet. Packets with equal timestamps retain file order.
 *
 * index는 처리할 다음 패킷의 위치다. 같은 시각에 기록된 패킷도 파일 순서를 유지한다.
 */
internal class ReplayPacketCursor(private val packets: List<RecordedPacket>) {
    private val source = packets as? PacketSource
    var index = 0
        private set

    fun reset(packetIndex: Int) {
        index = packetIndex.coerceIn(0, packets.size)
    }

    fun processThrough(targetNanos: Long, process: (RecordedPacket) -> Unit) {
        while (index < packets.size && (source?.timestamp(index) ?: packets[index].timestampNanos) <= targetNanos) {
            process(packets[index])
            index++
        }
    }

    // Rebuild mod state from earlier packets without advancing the normal playback cursor.
    // 체크포인트 이전의 모드 상태만 보충한다. 일반 재생 위치에는 영향을 주지 않는다.
    fun bootstrap(bundle: ReplayBootstrapBundle, process: (RecordedPacket) -> Unit) {
        val start = bundle.startPacketIndex.coerceIn(0, packets.size)
        val end = bundle.endPacketIndex.coerceIn(start, packets.size)
        for (i in start until end) {
            if (source?.bootstrap(i) == false) continue
            val packet = packets[i]
            if (ReplayBootstrapPolicy.shouldReplay(packet)) process(packet)
        }
    }
}
