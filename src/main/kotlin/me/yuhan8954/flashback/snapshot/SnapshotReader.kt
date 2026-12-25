package me.yuhan8954.flashback.snapshot

import net.minecraft.nbt.CompressedStreamTools
import net.minecraft.nbt.NBTTagCompound
import java.io.ByteArrayInputStream
import java.io.DataInput

object SnapshotReader {

    private const val BLOCKS_PER_CHUNK =
        16 * 16 * 256

    private const val BIOMES_PER_CHUNK =
        16 * 16

    private const val MAX_CHUNKS = 16384
    private const val MAX_TILE_ENTITIES = 1_000_000
    private const val MAX_ENTITIES = 1_000_000
    private const val MAX_NBT_BYTES = 64 * 1024 * 1024

    fun read(input: DataInput): ReplaySnapshot = parse(input, true)

    // Validate counts, RLE and individual NBT blobs during indexing without expanding the world.
    internal fun scan(input: DataInput) {
        parse(input, false)
    }

    private fun parse(input: DataInput, materialize: Boolean): ReplaySnapshot {
        val dimensionId =
            input.readInt()

        val seed =
            input.readLong()

        val worldTime =
            input.readLong()

        val totalWorldTime =
            input.readLong()

        val raining =
            input.readBoolean()

        val thundering =
            input.readBoolean()

        val rainStrength =
            input.readFloat()

        val thunderStrength =
            input.readFloat()

        val player =
            readPlayer(
                input,
            )

        val chunkCount =
            input.readInt()

        require(
            chunkCount in 0..MAX_CHUNKS,
        ) {
            "Invalid snapshot chunk count: $chunkCount"
        }

        val chunks = ArrayList<ReplayChunkSnapshot>()
        repeat(chunkCount) { readChunk(input, materialize)?.let(chunks::add) }

        val tileEntityCount =
            input.readInt()

        require(
            tileEntityCount in
                0..MAX_TILE_ENTITIES,
        ) {
            "Invalid snapshot tile entity count: " +
                tileEntityCount
        }

        val tileEntities = ArrayList<ReplayTileEntitySnapshot>()
        repeat(tileEntityCount) {
            val tile = ReplayTileEntitySnapshot(input.readInt(), input.readInt(), input.readInt(), readNbt(input))
            if (materialize) tileEntities.add(tile)
        }

        val entityCount =
            input.readInt()

        require(
            entityCount in 0..MAX_ENTITIES,
        ) {
            "Invalid snapshot entity count: " +
                entityCount
        }

        val entities = ArrayList<ReplayEntitySnapshot>()
        repeat(entityCount) {
            val entity = readEntity(input)
            if (materialize) entities.add(entity)
        }

        return ReplaySnapshot(
            dimensionId = dimensionId,
            seed = seed,
            worldTime = worldTime,
            totalWorldTime = totalWorldTime,
            raining = raining,
            thundering = thundering,
            rainStrength = rainStrength,
            thunderStrength = thunderStrength,
            player = player,
            chunks = chunks,
            tileEntities = tileEntities,
            entities = entities,
        )
    }

    private fun readPlayer(
        input: DataInput,
    ): ReplayPlayerSnapshot {
        val entityId =
            input.readInt()

        val profileId =
            readNullableString(
                input,
            )

        val profileName =
            input.readUTF()

        val x =
            input.readDouble()

        val y =
            input.readDouble()

        val z =
            input.readDouble()

        val yaw =
            input.readFloat()

        val pitch =
            input.readFloat()

        val motionX =
            input.readDouble()

        val motionY =
            input.readDouble()

        val motionZ =
            input.readDouble()

        return ReplayPlayerSnapshot(
            entityId = entityId,
            profileId = profileId,
            profileName = profileName,
            x = x,
            y = y,
            z = z,
            yaw = yaw,
            pitch = pitch,
            motionX = motionX,
            motionY = motionY,
            motionZ = motionZ,
            inventory =
            readInventory(
                input,
            ),
        )
    }

    private fun readInventory(
        input: DataInput,
    ): ReplayInventorySnapshot {
        val selectedSlot =
            input.readInt()

        require(
            selectedSlot in 0..8,
        ) {
            "Invalid selected hotbar slot: $selectedSlot"
        }

        val mainSize =
            input.readInt()

        require(
            mainSize in 0..64,
        ) {
            "Invalid main inventory size: $mainSize"
        }

        val mainInventory =
            List(
                mainSize,
            ) {
                readNullableNbt(
                    input,
                )
            }

        val armorSize =
            input.readInt()

        require(
            armorSize in 0..16,
        ) {
            "Invalid armor inventory size: $armorSize"
        }

        val armorInventory =
            List(
                armorSize,
            ) {
                readNullableNbt(
                    input,
                )
            }

        return ReplayInventorySnapshot(
            selectedSlot =
            selectedSlot,

            mainInventory =
            mainInventory,

            armorInventory =
            armorInventory,
        )
    }

    private fun readNullableNbt(
        input: DataInput,
    ): NBTTagCompound? = if (
        input.readBoolean()
    ) {
        readNbt(
            input,
        )
    } else {
        null
    }

    private fun readChunk(input: DataInput, materialize: Boolean): ReplayChunkSnapshot? {
        val chunkX =
            input.readInt()

        val chunkZ =
            input.readInt()

        val runCount =
            input.readInt()

        require(
            runCount in 1..BLOCKS_PER_CHUNK,
        ) {
            "Invalid snapshot block run count: $runCount"
        }

        val blockIds = if (materialize) IntArray(BLOCKS_PER_CHUNK) else null
        val metadata = if (materialize) ByteArray(BLOCKS_PER_CHUNK) else null

        var blockIndex = 0

        repeat(
            runCount,
        ) {
            val blockId =
                input.readInt()

            val blockMetadata =
                input.readByte()

            val runLength =
                input.readInt()

            require(
                runLength > 0 &&
                    runLength <= BLOCKS_PER_CHUNK - blockIndex,
            ) {
                "Invalid snapshot block run length: " +
                    runLength
            }

            blockIds?.fill(blockId, blockIndex, blockIndex + runLength)
            metadata?.fill(blockMetadata, blockIndex, blockIndex + runLength)
            blockIndex +=
                runLength
        }

        require(
            blockIndex == BLOCKS_PER_CHUNK,
        ) {
            "Incomplete snapshot chunk block data"
        }

        val biomeCount =
            input.readInt()

        require(
            biomeCount == BIOMES_PER_CHUNK,
        ) {
            "Invalid snapshot biome count: $biomeCount"
        }

        val biomes =
            ByteArray(
                biomeCount,
            )

        input.readFully(
            biomes,
        )

        if (blockIds == null || metadata == null) return null
        return ReplayChunkSnapshot(
            chunkX = chunkX,
            chunkZ = chunkZ,
            blockIds = blockIds,
            metadata = metadata,
            biomes = biomes,
        )
    }

    private fun readEntity(
        input: DataInput,
    ): ReplayEntitySnapshot {
        val entityId =
            input.readInt()

        val entityType =
            if (
                input.readBoolean()
            ) {
                input.readUTF()
            } else {
                null
            }

        return ReplayEntitySnapshot(
            entityId = entityId,
            entityType = entityType,
            entityClass = input.readUTF(),
            playerProfileId = readNullableString(
                input,
            ),
            playerProfileName = readNullableString(
                input,
            ),
            serverPosX = input.readInt(),
            serverPosY = input.readInt(),
            serverPosZ = input.readInt(),
            x = input.readDouble(),
            y = input.readDouble(),
            z = input.readDouble(),
            yaw = input.readFloat(),
            pitch = input.readFloat(),
            motionX = input.readDouble(),
            motionY = input.readDouble(),
            motionZ = input.readDouble(),
            nbt = readNbt(
                input,
            ),
        )
    }

    private fun readNullableString(input: DataInput): String? = if (
        input.readBoolean()
    ) {
        input.readUTF()
    } else {
        null
    }

    private fun readNbt(
        input: DataInput,
    ): NBTTagCompound {
        val length =
            input.readInt()

        require(
            length in 1..MAX_NBT_BYTES,
        ) {
            "Invalid snapshot NBT length: $length"
        }

        val bytes =
            ByteArray(
                length,
            )

        input.readFully(
            bytes,
        )

        return CompressedStreamTools.readCompressed(
            ByteArrayInputStream(
                bytes,
            ),
        )
    }
}
