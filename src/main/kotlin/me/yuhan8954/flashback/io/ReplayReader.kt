package me.yuhan8954.flashback.io

import me.yuhan8954.flashback.replay.PacketFlow
import me.yuhan8954.flashback.replay.RecordedPacket
import me.yuhan8954.flashback.replay.ReplayCheckpoint
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotDeltaReader
import me.yuhan8954.flashback.snapshot.SnapshotReader
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream

/**
 * Reads packets and checkpoints in one pass. See docs/FORMAT.md for the binary layout.
 *
 * 파일을 한 번 읽어 패킷과 체크포인트 목록을 만든다. 바이너리 규격은 docs/FORMAT.md 참조.
 */
class ReplayReader(file: File) {
    val snapshot: ReplaySnapshot
    val packets: List<RecordedPacket>
    val checkpoints: List<ReplayCheckpoint>
    val durationNanos: Long
    val metadata: ReplayMetadata?
    val status: ReplayReadStatus
    val cleanClose: Boolean get() = status == ReplayReadStatus.CLEAN

    init {
        val records = Records()
        DataInputStream(BufferedInputStream(FileInputStream(file))).use { input ->
            require(input.readInt() == ReplayWriter.MAGIC) { "Invalid Flashback replay" }
            val version = input.readInt()
            require(version == 6 || version == ReplayWriter.LEGACY_FORMAT_VERSION || version == ReplayWriter.FORMAT_VERSION) {
                "Unsupported replay version: $version"
            }

            // Propagate header and snapshot errors. Without a starting world, later packets cannot be applied.
            // 헤더나 최초 스냅샷이 없으면 이후 패킷을 적용할 기준 월드가 없다. 이 단계의 오류는 호출자에게 전달한다.
            metadata = if (version == ReplayWriter.FORMAT_VERSION) readMetadata(input) else null
            snapshot = SnapshotReader.read(input)
            status = if (version == ReplayWriter.FORMAT_VERSION) {
                readVersion8(input, records)
            } else {
                readLegacy(input, version, records)
            }
        }
        packets = records.packets
        checkpoints = records.checkpoints
        durationNanos = maxOf(packets.lastOrNull()?.timestampNanos ?: 0L, checkpoints.lastOrNull()?.timestampNanos ?: 0L)
    }

    private class Records {
        val packets = mutableListOf<RecordedPacket>()
        val checkpoints = mutableListOf<ReplayCheckpoint>()
    }

    private fun readLegacy(input: DataInputStream, version: Int, records: Records): ReplayReadStatus {
        // Both legacy formats end at EOF. Only v7 prefixes each record with a type byte.
        // v6은 패킷만 연속 저장하고 v7부터 종류 바이트가 있다. 두 형식 모두 EOF로 끝난다.
        while (true) {
            try {
                val type = if (version == 6) ReplayWriter.RECORD_PACKET else input.readUnsignedByte()
                readRecord(input, type, records, framed = false)
            } catch (_: EOFException) {
                return ReplayReadStatus.LEGACY
            }
        }
    }

    private fun readVersion8(input: DataInputStream, records: Records): ReplayReadStatus {
        while (true) {
            val type: Int
            val expectedCrc: Int
            val payload: ByteArray
            try {
                type = input.readUnsignedByte()
                val length = input.readInt()
                expectedCrc = input.readInt()
                if (length !in 0..ReplayWriter.MAX_RECORD_BYTES) return ReplayReadStatus.CORRUPT
                payload = ByteArray(length)
                input.readFully(payload)
            } catch (_: EOFException) {
                return ReplayReadStatus.TRUNCATED
            }

            if (ReplayWriter.recordCrc(type, payload) != expectedCrc) return ReplayReadStatus.CORRUPT
            if (type == ReplayWriter.RECORD_CLEAN_CLOSE) {
                return if (payload.isEmpty()) ReplayReadStatus.CLEAN else ReplayReadStatus.CORRUPT
            }

            // The whole frame is already in memory. EOF here means a length inside the frame is invalid.
            // 위에서 프레임 전체를 확보했다. 여기서 발생하는 EOF는 파일 잘림이 아니라 내부 길이 오류다.
            try {
                readRecord(DataInputStream(ByteArrayInputStream(payload)), type, records, framed = true)
            } catch (failure: Throwable) {
                if (failure is VirtualMachineError) throw failure
                return ReplayReadStatus.CORRUPT
            }
        }
    }

    private fun readRecord(input: DataInputStream, type: Int, records: Records, framed: Boolean) {
        // Only check available() on the byte array for one frame. Validate before appending
        // so a corrupt record can never become a packet or seek point.
        // available()은 단일 프레임의 ByteArrayInputStream에만 사용한다. 검증 전에 목록을 바꾸면
        // 손상된 마지막 레코드까지 재생하거나 탐색 기준으로 사용하는 문제가 생긴다.
        fun requireEndOfFrame() {
            if (framed) require(input.available() == 0) { "Unexpected replay record data" }
        }

        when (type) {
            ReplayWriter.RECORD_PACKET -> {
                val packet = readPacket(input)
                requireEndOfFrame()
                records.packets += packet
            }
            ReplayWriter.RECORD_FULL_CHECKPOINT, ReplayWriter.RECORD_DELTA_CHECKPOINT -> {
                val timestamp = input.readLong()
                val index = input.readInt()
                val checkpoint = if (type == ReplayWriter.RECORD_FULL_CHECKPOINT) {
                    ReplayCheckpoint.Full(timestamp, index, SnapshotReader.read(input))
                } else {
                    ReplayCheckpoint.Delta(timestamp, index, SnapshotDeltaReader.read(input))
                }
                requireEndOfFrame()
                records.checkpoints += checkpoint
            }
            else -> error("Unknown replay record type: $type")
        }
    }

    private fun readMetadata(input: DataInputStream) = ReplayMetadata(
        createdAtEpochMillis = input.readLong(),
        minecraftVersion = readString(input),
        flashbackVersion = readString(input),
        gtnhVersion = readNullableString(input),
        modFingerprint = readNullableString(input),
    )

    private fun readPacket(input: DataInputStream): RecordedPacket {
        val timestamp = input.readLong()
        val flowIndex = input.readUnsignedByte()
        require(flowIndex < PacketFlow.entries.size) { "Invalid packet flow: $flowIndex" }
        val packetClass = readString(input)
        require(packetClass.isNotEmpty()) { "Empty packet class" }
        val channel = readNullableString(input)
        val length = input.readInt()
        require(length in 0..ReplayWriter.MAX_PACKET_BYTES) { "Invalid packet length: $length" }
        val payload = ByteArray(length)
        input.readFully(payload)
        return RecordedPacket(timestamp, packetClass, payload, channel, PacketFlow.entries[flowIndex])
    }

    private fun readNullableString(input: DataInputStream): String? {
        val length = input.readInt()
        return if (length < 0) null else readString(input, length)
    }

    private fun readString(input: DataInputStream, length: Int = input.readInt()): String {
        require(length in 0..ReplayWriter.MAX_TEXT_BYTES) { "Invalid replay text length: $length" }
        val bytes = ByteArray(length)
        input.readFully(bytes)
        return bytes.toString(Charsets.UTF_8)
    }
}
