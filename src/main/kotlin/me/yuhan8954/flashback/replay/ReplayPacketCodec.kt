package me.yuhan8954.flashback.replay

import cpw.mods.fml.common.network.internal.FMLProxyPacket
import cpw.mods.fml.relauncher.Side
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import net.minecraft.network.Packet
import net.minecraft.network.PacketBuffer

/**
 * Converts Minecraft packets to and from bytes. The IO layer handles record lengths and CRCs.
 *
 * Minecraft 패킷과 녹화용 바이트 사이의 변환. 파일 레코드의 길이와 CRC는 io에서 처리한다.
 */
internal object ReplayPacketCodec {
    fun encode(packet: Packet): ByteArray {
        if (packet is FMLProxyPacket) return copyPayload(packet.payload())

        val buffer = Unpooled.buffer()
        try {
            packet.writePacketData(PacketBuffer(buffer))
            return copyPayload(buffer)
        } finally {
            buffer.release()
        }
    }

    // The live handler still needs the same FML buffer. Copy without advancing its reader index.
    // 녹화 후에도 원래 핸들러가 같은 FML 버퍼를 읽는다. readBytes로 읽기 위치를 바꾸면 안 된다.
    private fun copyPayload(buffer: ByteBuf): ByteArray = ByteArray(buffer.readableBytes()).also { buffer.getBytes(buffer.readerIndex(), it) }

    fun decode(recorded: RecordedPacket): Packet {
        if (recorded.packetClass == FMLProxyPacket::class.java.name) {
            val channel = requireNotNull(recorded.channel) { "FMLProxyPacket missing channel" }
            // FML keeps the buffer until the handler processes the packet.
            // 일반 패킷과 달리 FML은 처리 시점까지 버퍼 자체를 보관한다.
            return FMLProxyPacket(Unpooled.wrappedBuffer(recorded.payload), channel).apply { target = Side.CLIENT }
        }

        val constructor = Class.forName(recorded.packetClass).getDeclaredConstructor()
        constructor.isAccessible = true
        val packet = constructor.newInstance() as Packet
        val buffer = Unpooled.wrappedBuffer(recorded.payload)
        try {
            packet.readPacketData(PacketBuffer(buffer))
            return packet
        } finally {
            buffer.release()
        }
    }
}
