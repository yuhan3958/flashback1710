package me.yuhan8954.flashback.replay

import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotCapture
import net.minecraft.nbt.NBTBase
import net.minecraft.nbt.NBTTagByteArray
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.nbt.NBTTagIntArray
import net.minecraft.nbt.NBTTagList
import net.minecraft.nbt.NBTTagString
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64

/** Debug-only tree. Keep paths and scalar values for diffs, digest dense arrays per section. */
internal class ReplayState private constructor(private val fields: Map<String, String>) {
    val branches = fields.entries.groupBy { it.key.substringBefore('/') }.mapValues { (_, leaves) ->
        digest(leaves.associate { it.toPair() })
    }
    val hash = digest(branches)

    fun differences(other: ReplayState): List<String> {
        if (hash == other.hash) return emptyList()
        return (fields.keys + other.fields.keys).sorted().mapNotNull { path ->
            if (fields[path] == other.fields[path]) null else "$path: ${fields[path]} -> ${other.fields[path]}"
        }
    }

    companion object {
        fun capture(session: ReplaySession, time: Long, cursor: Int): ReplayState {
            val world = session.world
            val player = session.recordedPlayer
            val snapshot = SnapshotCapture.capture(session.minecraft, player).copy(worldTime = world.logicalWorldTime)
            return from(snapshot, time, cursor) {
                put("world/daylight", (world.timeBase.worldTime >= 0).toString())
                val nbt = NBTTagCompound()
                player.writeToNBT(nbt)
                tag("player/nbt", nbt, entity = true)
                for (entity in world.loadedEntityList + player) {
                    if (entity === session.player || entity.isDead && entity !== player) continue
                    val path = if (entity === player) "player" else "entities/${entity.entityId}"
                    put("$path/runtime", listOf(
                        entity.dimension, entity.isDead, entity.onGround, entity.isSneaking, entity.isSprinting,
                        entity.ridingEntity?.entityId, entity.riddenByEntity?.entityId,
                    ).joinToString())
                }
            }
        }

        fun from(
            state: ReplaySnapshot,
            time: Long,
            cursor: Int,
            extra: MutableMap<String, String>.() -> Unit = {},
        ): ReplayState {
            val fields = sortedMapOf<String, String>()
            with(fields) {
                put("replay/nanos", time.toString())
                put("replay/packet", cursor.toString())
                put("world/dimension", state.dimensionId.toString())
                put("world/seed", state.seed.toString())
                put("world/day", state.worldTime.toString())
                put("world/total", state.totalWorldTime.toString())
                put("world/weather", listOf(state.raining, state.thundering, state.rainStrength, state.thunderStrength).joinToString())
                with(state.player) {
                    fields["player/id"] = entityId.toString()
                    fields["player/name"] = profileName
                    profileId?.let { fields["player/profile"] = it }
                    fields["player/pose"] = listOf(x, y, z, yaw, pitch).joinToString()
                    fields["player/motion"] = listOf(motionX, motionY, motionZ).joinToString()
                    fields["player/selected"] = inventory.selectedSlot.toString()
                    inventory.mainInventory.forEachIndexed { i, item -> fields.tag("player/main/$i", item) }
                    inventory.armorInventory.forEachIndexed { i, item -> fields.tag("player/armor/$i", item) }
                }
                for (chunk in state.chunks) {
                    val path = "chunks/${chunk.chunkX},${chunk.chunkZ}"
                    check(put("$path/biomes", hashBytes(chunk.biomes)) == null)
                    for (i in chunk.blockIds.indices step 4096) {
                        val end = minOf(i + 4096, chunk.blockIds.size)
                        put("$path/${i / 4096}/ids", hashInts(chunk.blockIds, i, end))
                        put("$path/${i / 4096}/meta", hashBytes(chunk.metadata.copyOfRange(i, end)))
                    }
                }
                for (tile in state.tileEntities) {
                    tag("tiles/${tile.x},${tile.y},${tile.z}", tile.nbt)
                }
                for (e in state.entities) {
                    val path = "entities/${e.entityId}"
                    check(put("$path/class", e.entityClass) == null)
                    e.entityType?.let { put("$path/type", it) }
                    e.playerProfileId?.let { put("$path/profile", it) }
                    e.playerProfileName?.let { put("$path/name", it) }
                    put("$path/server", listOf(e.serverPosX, e.serverPosY, e.serverPosZ).joinToString())
                    put("$path/pose", listOf(e.x, e.y, e.z, e.yaw, e.pitch).joinToString())
                    put("$path/motion", listOf(e.motionX, e.motionY, e.motionZ).joinToString())
                    tag("$path/nbt", e.nbt, entity = true)
                }
                extra()
            }
            return ReplayState(fields)
        }

        // Ignore generated identities only on the entity itself. Item and owner UUIDs are significant.
        private val ignored = setOf("UUIDMost", "UUIDLeast", "Pos", "Motion", "Rotation", "HurtTime", "HurtByTimestamp")

        private fun MutableMap<String, String>.tag(path: String, value: NBTBase?, entity: Boolean = false) {
            check(path !in this) { "Duplicate replay key $path" }
            this[path] = when (value) {
                null -> "empty"
                is NBTTagCompound -> {
                    for (key in value.func_150296_c().sorted()) {
                        if (entity && key in ignored) continue
                        val escaped = key.replace("~", "~0").replace("/", "~1")
                        tag("$path/$escaped", value.getTag(key))
                    }
                    "compound"
                }
                is NBTTagList -> {
                    // 1.7.10 exposes no generic indexed getter.
                    val copy = value.copy() as NBTTagList
                    for (i in copy.tagCount() - 1 downTo 0) tag("$path/$i", copy.removeTag(i))
                    "list"
                }
                is NBTTagByteArray -> "bytes:" + hashBytes(value.func_150292_c())
                is NBTTagIntArray -> "ints:" + hashInts(value.func_150302_c())
                is NBTTagString -> "string:" + value.func_150285_a_()
                else -> "${value.id}:$value"
            }
        }

        private fun hashInts(values: IntArray, start: Int = 0, end: Int = values.size): String {
            val bytes = ByteBuffer.allocate((end - start) * 4)
            bytes.asIntBuffer().put(values, start, end - start)
            return hashBytes(bytes.array())
        }

        private fun hashBytes(bytes: ByteArray) = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes))

        private fun digest(values: Map<String, String>): String {
            val digest = MessageDigest.getInstance("SHA-256")
            for ((path, value) in values.toSortedMap()) {
                for (part in listOf(path, value)) {
                    val bytes = part.toByteArray()
                    digest.update(ByteBuffer.allocate(4).putInt(bytes.size).array())
                    digest.update(bytes)
                }
            }
            return Base64.getEncoder().encodeToString(digest.digest())
        }
    }
}
