package me.yuhan8954.flashback.snapshot

import me.yuhan8954.flashback.mixin.AccessorChunkProviderClient
import net.minecraft.block.Block
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityClientPlayerMP
import net.minecraft.client.entity.EntityOtherPlayerMP
import net.minecraft.client.multiplayer.WorldClient
import net.minecraft.entity.EntityList
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.world.chunk.Chunk

object SnapshotCapture {

    private const val CHUNK_WIDTH = 16
    private const val CHUNK_HEIGHT = 256
    private const val BLOCKS_PER_CHUNK =
        CHUNK_WIDTH *
            CHUNK_WIDTH *
            CHUNK_HEIGHT

    fun capture(minecraft: Minecraft, recorded: EntityClientPlayerMP? = null): ReplaySnapshot {
        val world =
            requireNotNull(
                minecraft.theWorld,
            ) {
                "Cannot record without a client world"
            }

        val player =
            requireNotNull(
                recorded ?: minecraft.thePlayer,
            ) {
                "Cannot record without a client player"
            }

        val loaded = loadedChunks(world)
        val chunks = loaded.map(::captureChunk)
        val tileEntities = loaded.flatMap { captureTiles(it, strict = recorded != null) }

        val entities =
            world.loadedEntityList
                .asSequence()
                .filter {
                    it !== player && it !== minecraft.thePlayer && !it.isDead
                }.mapNotNull { entity ->
                    try {
                        val nbt =
                            NBTTagCompound()

                        entity.writeToNBT(
                            nbt,
                        )

                        val entityType =
                            EntityList.getEntityString(
                                entity,
                            )

                        if (entityType != null) {
                            nbt.setString(
                                "id",
                                entityType,
                            )
                        }

                        ReplayEntitySnapshot(
                            entityId = entity.entityId,
                            entityType = entityType,
                            entityClass = entity.javaClass.name,
                            playerProfileId =
                            if (entity is EntityOtherPlayerMP) {
                                entity.gameProfile.id
                                    ?.toString()
                            } else {
                                null
                            },
                            playerProfileName =
                            if (entity is EntityOtherPlayerMP) {
                                entity.gameProfile.name
                            } else {
                                null
                            },
                            serverPosX = entity.serverPosX,
                            serverPosY = entity.serverPosY,
                            serverPosZ = entity.serverPosZ,
                            x = entity.posX,
                            y = entity.posY,
                            z = entity.posZ,
                            yaw = entity.rotationYaw,
                            pitch = entity.rotationPitch,
                            motionX = entity.motionX,
                            motionY = entity.motionY,
                            motionZ = entity.motionZ,
                            nbt = nbt,
                        )
                    } catch (
                        throwable: Throwable,
                    ) {
                        if (recorded != null) throw throwable
                        System.err.println(
                            "[Flashback] Failed to snapshot entity: " +
                                entity.javaClass.name,
                        )

                        throwable.printStackTrace()
                        null
                    }
                }.toList()

        return ReplaySnapshot(
            dimensionId = world.provider.dimensionId,
            seed = world.seed,
            worldTime = world.worldTime,
            totalWorldTime = world.totalWorldTime,
            raining = world.worldInfo.isRaining,
            thundering = world.worldInfo.isThundering,
            rainStrength = world.rainingStrength,
            thunderStrength = world.thunderingStrength,
            player = ReplayPlayerSnapshot(
                entityId = player.entityId,
                profileId = player.gameProfile.id?.toString(),
                profileName = player.gameProfile.name,
                x = player.posX,
                y = player.posY,
                z = player.posZ,
                yaw = player.rotationYaw,
                pitch = player.rotationPitch,
                motionX = player.motionX,
                motionY = player.motionY,
                motionZ = player.motionZ,
                inventory = captureInventory(
                    selectedSlot = player.inventory.currentItem,
                    mainInventory = player.inventory.mainInventory,
                    armorInventory = player.inventory.armorInventory,
                ),
            ),
            chunks = chunks,
            tileEntities = tileEntities,
            entities = entities,
        )
    }

    // Client chunkExists always returns true, including for the shared EmptyChunk.
    internal fun loadedChunks(world: WorldClient): List<Chunk> {
        val provider = world.chunkProvider
        return (provider as AccessorChunkProviderClient).replayChunks.filter {
            provider.provideChunk(it.xPosition, it.zPosition) === it
        }
    }

    // Forge omits tiles with canUpdate() == false from World.loadedTileEntityList.
    internal fun captureTiles(chunk: Chunk, strict: Boolean = false): List<ReplayTileEntitySnapshot> =
        chunk.chunkTileEntityMap.values.toList().filterNot { it.isInvalid }.mapNotNull { tile ->
            captureTileEntity(tile).also { check(!strict || it != null) { "Cannot validate tile " + tile.javaClass.name } }
        }

    internal fun captureChunk(
        chunk: Chunk,
    ): ReplayChunkSnapshot {
        val blockIds =
            IntArray(
                BLOCKS_PER_CHUNK,
            )

        val metadata =
            ByteArray(
                BLOCKS_PER_CHUNK,
            )

        chunk.blockStorageArray
            .filterNotNull()
            .forEach { storage ->
                for (localY in 0 until CHUNK_WIDTH) {
                    val y =
                        storage.yLocation +
                            localY

                    for (z in 0 until CHUNK_WIDTH) {
                        for (x in 0 until CHUNK_WIDTH) {
                            val index =
                                blockIndex(
                                    x,
                                    y,
                                    z,
                                )

                            blockIds[index] =
                                Block.getIdFromBlock(
                                    storage.getBlockByExtId(
                                        x,
                                        localY,
                                        z,
                                    ),
                                )

                            metadata[index] =
                                storage.getExtBlockMetadata(
                                    x,
                                    localY,
                                    z,
                                ).toByte()
                        }
                    }
                }
            }

        return ReplayChunkSnapshot(
            chunkX = chunk.xPosition,
            chunkZ = chunk.zPosition,
            blockIds = blockIds,
            metadata = metadata,
            biomes = chunk.biomeArray.copyOf(),
        )
    }

    internal fun captureTileEntity(
        tileEntity: net.minecraft.tileentity.TileEntity,
    ): ReplayTileEntitySnapshot? = try {
        val nbt =
            NBTTagCompound()

        tileEntity.writeToNBT(
            nbt,
        )

        ReplayTileEntitySnapshot(
            x = tileEntity.xCoord,
            y = tileEntity.yCoord,
            z = tileEntity.zCoord,
            nbt = nbt,
        )
    } catch (
        throwable: Throwable,
    ) {
        System.err.println(
            "[Flashback] Failed to snapshot tile entity: " +
                tileEntity.javaClass.name,
        )

        throwable.printStackTrace()
        null
    }

    private fun captureInventory(
        selectedSlot: Int,
        mainInventory: Array<ItemStack?>,
        armorInventory: Array<ItemStack?>,
    ): ReplayInventorySnapshot = ReplayInventorySnapshot(
        selectedSlot = selectedSlot,
        mainInventory = mainInventory.map(::captureItemStack),
        armorInventory = armorInventory.map(::captureItemStack),
    )

    private fun captureItemStack(
        stack: ItemStack?,
    ): NBTTagCompound? {
        if (stack == null) {
            return null
        }

        val nbt = NBTTagCompound()

        stack.writeToNBT(
            nbt,
        )

        return nbt
    }

    private fun blockIndex(
        x: Int,
        y: Int,
        z: Int,
    ): Int = (y * CHUNK_WIDTH + z) *
        CHUNK_WIDTH +
        x
}
