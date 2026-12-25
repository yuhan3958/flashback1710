package me.yuhan8954.flashback.replay

import me.yuhan8954.flashback.Flashback1710
import net.minecraft.network.Packet
import net.minecraft.network.play.client.C03PacketPlayer
import net.minecraft.network.play.client.C09PacketHeldItemChange
import net.minecraft.network.play.client.C0APacketAnimation
import net.minecraft.network.play.client.C0BPacketEntityAction

/**
 * Applies one packet to the replay world and saves the prior state for reverse playback.
 *
 * 패킷 하나를 현재 리플레이 월드에 적용하고 역재생에 필요한 이전 상태를 남긴다.
 */
internal class ReplayPacketProcessor(private val session: ReplaySession) {
    fun process(recorded: RecordedPacket) {
        // A seek can replace the world and its journal. Fetch the current journal from the session.
        // 탐색하면 월드와 저널이 교체되므로 세션에서 매번 가져온다.
        val journal = session.world.mutationJournal
        journal.timestampNanos = recorded.timestampNanos
        val beforePlayer = if (journal.recording) ReplayReversePlayerState.capture(session.recordedPlayer) else null
        val beforeWorld = if (journal.recording) ReplayWorldMutationState.capture(session.world) else null

        try {
            val packet = ReplayPacketCodec.decode(recorded)
            when (recorded.flow) {
                PacketFlow.CLIENTBOUND -> session.processClientboundPacket(packet)
                PacketFlow.SERVERBOUND -> applyPlayerAction(packet)
            }
        } catch (failure: Throwable) {
            Flashback1710.LOG.error("Failed to replay packet {}", recorded.packetClass, failure)
        } finally {
            // A handler can change state before throwing. Those changes must still be reversible.
            // 핸들러가 도중에 실패해도 이미 바뀐 상태는 되돌릴 수 있어야 한다.
            if (beforePlayer != null && beforeWorld != null) {
                journal.recordPacketState(session, beforePlayer, beforeWorld)
                journal.advanceTo(session.world, recorded.timestampNanos)
            }
        }
    }

    // Apply the actions selected by ReplayRecorder.recordOutbound only to the recorded player.
    // ReplayRecorder.recordOutbound가 고른 행동을 녹화된 캐릭터에만 적용한다.
    private fun applyPlayerAction(packet: Packet) {
        val player = session.recordedPlayer
        when (packet) {
            is C03PacketPlayer -> applyMovement(player, packet)
            is C09PacketHeldItemChange -> {
                val slot = packet.func_149614_c()
                if (slot in 0..8) player.inventory.currentItem = slot
            }
            is C0APacketAnimation -> player.swingItem()
            is C0BPacketEntityAction -> when (packet.func_149513_d()) {
                1 -> player.setSneaking(true)
                2 -> player.setSneaking(false)
                4 -> player.setSprinting(true)
                5 -> player.setSprinting(false)
            }
        }
    }

    private fun applyMovement(player: EntityReplayPlayer, packet: C03PacketPlayer) {
        player.prevPosX = player.posX
        player.prevPosY = player.posY
        player.prevPosZ = player.posZ
        player.prevRotationYaw = player.rotationYaw
        player.prevRotationPitch = player.rotationPitch

        // C03 variants can omit position or rotation. Preserve the current value of each missing field.
        // C03 하위 패킷은 위치와 회전을 각각 생략할 수 있다. 없는 값을 0으로 덮어쓰지 않는다.
        if (packet.func_149466_j()) {
            player.setPosition(packet.func_149464_c(), packet.func_149471_f(), packet.func_149472_e())
        }
        if (packet.func_149463_k()) {
            player.rotationYaw = packet.func_149462_g()
            player.rotationPitch = packet.func_149470_h()
        }
        player.onGround = packet.func_149465_i()
    }
}
