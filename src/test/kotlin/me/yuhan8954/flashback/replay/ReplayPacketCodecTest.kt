package me.yuhan8954.flashback.replay

import cpw.mods.fml.common.network.internal.FMLProxyPacket
import io.netty.buffer.Unpooled
import net.minecraft.network.play.client.C09PacketHeldItemChange
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class ReplayPacketCodecTest {
    @Test
    fun ordinaryPacketRoundTripsThroughMinecraftSerialization() {
        val packet = C09PacketHeldItemChange(7)
        val payload = ReplayPacketCodec.encode(packet)
        val recorded = RecordedPacket(1L, packet.javaClass.name, payload, flow = PacketFlow.SERVERBOUND)
        val decoded = ReplayPacketCodec.decode(recorded) as C09PacketHeldItemChange
        assertEquals(7, decoded.func_149614_c())
    }

    @Test
    fun fmlCopiesOnlyUnreadBytesAndLeavesNetworkBufferIntact() {
        val buffer = Unpooled.wrappedBuffer(byteArrayOf(1, 2, 3))
        try {
            buffer.readByte()
            val packet = FMLProxyPacket(buffer, "test")
            val bytes = ReplayPacketCodec.encode(packet)
            assertContentEquals(byteArrayOf(2, 3), bytes)
            assertEquals(1, buffer.readerIndex())
            val recorded = RecordedPacket(0L, packet.javaClass.name, bytes)
            assertFailsWith<IllegalArgumentException> { ReplayPacketCodec.decode(recorded) }
            val decoded = ReplayPacketCodec.decode(recorded.copy(channel = "test")) as FMLProxyPacket
            try {
                assertEquals("test", decoded.channel())
                assertContentEquals(bytes, ReplayPacketCodec.encode(decoded))
            } finally {
                decoded.payload().release()
            }
        } finally {
            buffer.release()
        }
    }
}
