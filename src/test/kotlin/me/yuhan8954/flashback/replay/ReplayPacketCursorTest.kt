package me.yuhan8954.flashback.replay

import cpw.mods.fml.common.network.internal.FMLProxyPacket
import kotlin.test.Test
import kotlin.test.assertEquals

class ReplayPacketCursorTest {
    private fun packet(time: Long, type: String) = RecordedPacket(time, type, byteArrayOf())

    @Test
    fun includesTargetAndConsumesEqualTimestampsOnceInFileOrder() {
        val packets = listOf(packet(10, "first"), packet(10, "second"), packet(11, "third"))
        val cursor = ReplayPacketCursor(packets)
        val seen = mutableListOf<String>()
        for (time in listOf(9L, 10L, 10L)) cursor.processThrough(time) { seen += it.packetClass }
        assertEquals(listOf("first", "second"), seen)
        assertEquals(2, cursor.index)

        cursor.reset(1)
        cursor.processThrough(11) { seen += it.packetClass }
        assertEquals(listOf("first", "second", "second", "third"), seen)
        assertEquals(3, cursor.index)
        cursor.reset(100)
        assertEquals(3, cursor.index)
        cursor.reset(-1)
        assertEquals(0, cursor.index)
    }

    @Test
    fun bootstrapReplaysOnlyInboundModPacketsInHalfOpenRangeWithoutAdvancing() {
        val fml = packet(0, FMLProxyPacket::class.java.name)
        val packets = listOf(
            fml,
            fml.copy(timestampNanos = 1),
            packet(2, "other"),
            fml.copy(timestampNanos = 3, flow = PacketFlow.SERVERBOUND),
            fml.copy(timestampNanos = 4),
        )
        val cursor = ReplayPacketCursor(packets)
        cursor.reset(4)
        val times = mutableListOf<Long>()
        cursor.bootstrap(ReplayBootstrapBundle(1, 4)) { times += it.timestampNanos }
        assertEquals(listOf(1L), times)
        assertEquals(4, cursor.index)
    }
}
