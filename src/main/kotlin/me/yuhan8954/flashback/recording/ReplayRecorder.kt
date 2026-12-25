package me.yuhan8954.flashback.recording

import cpw.mods.fml.common.network.internal.FMLProxyPacket
import me.yuhan8954.flashback.Flashback1710
import me.yuhan8954.flashback.config.ReplayConfig
import me.yuhan8954.flashback.io.ReplayLibrary
import me.yuhan8954.flashback.io.ReplayWriter
import me.yuhan8954.flashback.recording.CheckpointSchedule.Kind
import me.yuhan8954.flashback.replay.PacketFlow
import me.yuhan8954.flashback.replay.RecordedPacket
import me.yuhan8954.flashback.replay.ReplayPacketCodec
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotCapture
import net.minecraft.client.Minecraft
import net.minecraft.network.Packet
import net.minecraft.network.play.client.C03PacketPlayer
import net.minecraft.network.play.client.C09PacketHeldItemChange
import net.minecraft.network.play.client.C0APacketAnimation
import net.minecraft.network.play.client.C0BPacketEntityAction
import java.io.File

/**
 * Network callbacks and client ticks write to one file. The same lock guards writes, start and stop
 * so the packet count in each checkpoint always points to the next packet in the file.
 *
 * 네트워크 콜백과 클라이언트 틱이 같은 파일에 쓴다. 모든 쓰기와 시작·종료를 같은 잠금으로
 * 직렬화해야 체크포인트에 기록한 packetCount가 파일에서 다음에 읽을 패킷 위치와 일치한다.
 */
object ReplayRecorder {
    private var recording: Recording? = null

    val currentFile: File?
        @Synchronized get() = recording?.file

    @JvmStatic
    @Synchronized
    fun startNew(directory: File): File = ReplayLibrary.createRecordingFile(directory).also(::start)

    @JvmStatic
    @Synchronized
    fun start(file: File) {
        stop()
        val snapshot = SnapshotCapture.capture(Minecraft.getMinecraft())
        recording = Recording(file, snapshot)
    }

    @JvmStatic
    @Synchronized
    fun toggle(directory: File): File? {
        if (recording == null) return startNew(directory)
        stop()
        return null
    }

    @JvmStatic
    @Synchronized
    fun stop() {
        val current = recording ?: return
        recording = null
        current.writer.close()
    }

    @JvmStatic
    @Synchronized
    fun tick() {
        val current = recording ?: return
        try {
            current.writer.checkHealthy()
            if (dispatches == 0) current.writeCheckpointIfDue()
        } catch (failure: Exception) {
            current.writer.abort(failure)
            recording = null
            runCatching { current.writer.close() }
            Flashback1710.LOG.error("Recording stopped without a clean marker", failure)
            Minecraft.getMinecraft().thePlayer?.addChatMessage(
                net.minecraft.util.ChatComponentText(me.yuhan8954.flashback.ReplayLang.text("key.recording_failed")),
            )
        }
    }

    private var dispatches = 0

    @JvmStatic
    @Synchronized
    fun beginDispatch(packet: Packet) {
        dispatches++
        recording?.writePacket(packet, PacketFlow.CLIENTBOUND)
    }

    @JvmStatic
    @Synchronized
    fun endDispatch(applied: Boolean) {
        dispatches--
        if (!applied) recording?.writer?.abort(IllegalStateException("Inbound packet handler failed"))
    }

    @JvmStatic
    @Synchronized
    fun recordOutbound(packet: Packet) {
        // Capture actions the server may never echo to this player. Keep this list in sync with ReplayPacketProcessor.
        // 서버가 본인에게 다시 보내지 않는 행동만 보완한다. ReplayPacketProcessor와 함께 관리한다.
        when (packet) {
            is C03PacketPlayer, is C09PacketHeldItemChange, is C0APacketAnimation, is C0BPacketEntityAction ->
                recording?.writePacket(packet, PacketFlow.SERVERBOUND)
        }
    }

    private class Recording(val file: File, initial: ReplaySnapshot) {
        val writer = ReplayWriter.recording(file, initial, ReplayConfig.writerQueueMiB.toLong() shl 20)
        private val startedAt = System.nanoTime()
        private var packetCount = 0
        private val schedule = CheckpointSchedule(
            ReplayConfig.checkpointIntervalSeconds,
            ReplayConfig.checkpointAnchorIntervalSeconds,
        )

        fun writeCheckpointIfDue() {
            val elapsed = System.nanoTime() - startedAt
            val kind = schedule.due(elapsed) ?: return
            val applied = packetCount
            val snapshot = SnapshotCapture.capture(Minecraft.getMinecraft())
            // A reentrant mod callback during capture invalidates the boundary. Retry next tick.
            if (packetCount != applied) return
            writer.checkpoint(elapsed, applied, snapshot, kind == Kind.FULL)
            schedule.written(kind, elapsed)
        }

        fun writePacket(packet: Packet, flow: PacketFlow) {
            try {
                val payload = ReplayPacketCodec.encode(packet)
                writer.write(
                    RecordedPacket(
                        timestampNanos = System.nanoTime() - startedAt,
                        packetClass = packet.javaClass.name,
                        payload = payload,
                        channel = (packet as? FMLProxyPacket)?.channel(),
                        flow = flow,
                    ),
                )
                packetCount++
            } catch (failure: Exception) {
                writer.abort(failure)
                Flashback1710.LOG.error("Failed to record packet {}", packet.javaClass.name, failure)
            }
        }
    }
}
