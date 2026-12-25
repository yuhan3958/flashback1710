package me.yuhan8954.flashback.replay

import com.mojang.authlib.GameProfile
import net.minecraft.client.entity.EntityOtherPlayerMP
import net.minecraft.entity.Entity
import net.minecraft.entity.EntityList
import net.minecraft.entity.EntityLivingBase
import net.minecraft.item.ItemStack
import net.minecraft.nbt.NBTTagCompound
import net.minecraft.world.World
import java.util.UUID

/**
 * Compares player state across a packet. Motion alone needs no journal entry.
 *
 * 패킷 처리 전후에 비교할 플레이어 상태. 위치만 달라졌다면 별도 변경 기록이 필요 없다.
 */
data class ReplayReversePlayerState(
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
    val motionX: Double,
    val motionY: Double,
    val motionZ: Double,
    val onGround: Boolean,
    val currentItem: Int,
    val sneaking: Boolean,
    val sprinting: Boolean,
    val mainInventory: List<ItemStack?>,
    val armorInventory: List<ItemStack?>,
    val nbt: NBTTagCompound,
) {
    fun sameJournalState(other: ReplayReversePlayerState): Boolean = onGround == other.onGround && currentItem == other.currentItem &&
        sneaking == other.sneaking && sprinting == other.sprinting &&
        sameInventory(mainInventory, other.mainInventory) &&
        sameInventory(armorInventory, other.armorInventory) &&
        sameJournalNbt(nbt, other.nbt)

    private fun transform() = ReplayPlayerTransformState(x, y, z, yaw, pitch, motionX, motionY, motionZ)

    fun restoreTransform(player: EntityReplayPlayer, newerState: ReplayReversePlayerState?, interpolation: Double) {
        transform().restore(player, newerState?.transform(), interpolation)
    }

    fun restore(player: EntityReplayPlayer, newerState: ReplayReversePlayerState?, interpolation: Double) {
        player.preservePreviousPose {
            player.readFromNBT(nbt.copy() as NBTTagCompound)
            transform().applyMotion(player, newerState?.transform(), interpolation)
        }
        player.onGround = onGround
        player.setSneaking(sneaking)
        player.setSprinting(sprinting)
        player.inventory.currentItem = currentItem

        // Copy on capture and restore so later stack size changes cannot alter historical state.
        // 두 방향 모두 복사해야 이후 아이템 수량 변경이 과거 프레임에 섞이지 않는다.
        for (slot in player.inventory.mainInventory.indices) {
            player.inventory.mainInventory[slot] = mainInventory.getOrNull(slot)?.copy()
        }
        for (slot in player.inventory.armorInventory.indices) {
            player.inventory.armorInventory[slot] = armorInventory.getOrNull(slot)?.copy()
        }
        player.inventory.markDirty()
    }

    companion object {
        fun capture(player: EntityReplayPlayer): ReplayReversePlayerState {
            val nbt = NBTTagCompound()
            player.writeToNBT(nbt)
            return ReplayReversePlayerState(
                x = player.posX, y = player.posY, z = player.posZ,
                yaw = player.rotationYaw, pitch = player.rotationPitch,
                motionX = player.motionX, motionY = player.motionY, motionZ = player.motionZ,
                onGround = player.onGround,
                currentItem = player.inventory.currentItem,
                sneaking = player.isSneaking,
                sprinting = player.isSprinting,
                mainInventory = player.inventory.mainInventory.map { it?.copy() },
                armorInventory = player.inventory.armorInventory.map { it?.copy() },
                nbt = nbt,
            )
        }
    }
}

/**
 * Keeps the entity type and remote player profile needed to recreate a removed entity.
 *
 * 제거된 엔티티도 다시 만들 수 있도록 타입과 다른 플레이어의 프로필까지 보존한다.
 */
data class ReplayReverseEntityState(
    val entityId: Int,
    val entityType: String?,
    val entityClass: String,
    val playerProfileId: String?,
    val playerProfileName: String?,
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
    val motionX: Double,
    val motionY: Double,
    val motionZ: Double,
    val serverPosX: Int,
    val serverPosY: Int,
    val serverPosZ: Int,
    val onGround: Boolean,
    val sneaking: Boolean,
    val sprinting: Boolean,
    val rotationYawHead: Float?,
    val nbt: NBTTagCompound,
) {
    fun sameJournalState(other: ReplayReverseEntityState): Boolean = entityType == other.entityType && entityClass == other.entityClass &&
        playerProfileId == other.playerProfileId && playerProfileName == other.playerProfileName &&
        onGround == other.onGround && sneaking == other.sneaking && sprinting == other.sprinting &&
        sameJournalNbt(nbt, other.nbt)

    fun create(world: ReplayWorld): Entity? {
        val restoredNbt = nbt.copy() as NBTTagCompound
        entityType?.let { restoredNbt.setString("id", it) }
        val entity = when {
            playerProfileName != null -> {
                val profile = GameProfile(playerProfileId?.let(UUID::fromString), playerProfileName)
                EntityOtherPlayerMP(world, profile).also { it.readFromNBT(restoredNbt) }
            }
            entityType != null -> EntityList.createEntityFromNBT(restoredNbt, world)
            else -> createByClass(world, restoredNbt)
        }
        entity?.setEntityId(entityId)
        return entity
    }

    private fun transform() = ReplayEntityTransformState(
        entityId, entityClass, x, y, z, yaw, pitch, motionX, motionY, motionZ,
        serverPosX, serverPosY, serverPosZ, rotationYawHead,
    )

    fun restoreTransform(target: Entity, newerState: ReplayReverseEntityState?, interpolation: Double) {
        transform().restore(target, newerState?.transform(), interpolation)
    }

    fun restore(target: Entity, newerState: ReplayReverseEntityState?, interpolation: Double) {
        val motion = transform()
        val newer = newerState?.transform()
        target.preservePreviousPose {
            target.readFromNBT(nbt.copy() as NBTTagCompound)
            target.setEntityId(entityId)
            target.isDead = false
            motion.applyMotion(target, newer, interpolation)
        }
        target.onGround = onGround
        target.setSneaking(sneaking)
        target.setSprinting(sprinting)
        motion.applyHeadYaw(target, newer, interpolation)
    }

    private fun createByClass(world: ReplayWorld, restoredNbt: NBTTagCompound): Entity {
        val type = Class.forName(entityClass).asSubclass(Entity::class.java)
        val constructor = type.getDeclaredConstructor(World::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(world).also { it.readFromNBT(restoredNbt) }
    }

    companion object {
        fun capture(entity: Entity): ReplayReverseEntityState? = try {
            val nbt = NBTTagCompound()
            entity.writeToNBT(nbt)
            val type = EntityList.getEntityString(entity)
            if (type != null) nbt.setString("id", type)
            val profile = (entity as? EntityOtherPlayerMP)?.gameProfile
            ReplayReverseEntityState(
                entityId = entity.entityId,
                entityType = type,
                entityClass = entity.javaClass.name,
                playerProfileId = profile?.id?.toString(),
                playerProfileName = profile?.name,
                x = entity.posX, y = entity.posY, z = entity.posZ,
                yaw = entity.rotationYaw, pitch = entity.rotationPitch,
                motionX = entity.motionX, motionY = entity.motionY, motionZ = entity.motionZ,
                serverPosX = entity.serverPosX, serverPosY = entity.serverPosY, serverPosZ = entity.serverPosZ,
                onGround = entity.onGround,
                sneaking = entity.isSneaking,
                sprinting = entity.isSprinting,
                rotationYawHead = (entity as? EntityLivingBase)?.rotationYawHead,
                nbt = nbt,
            )
        } catch (failure: Throwable) {
            me.yuhan8954.flashback.Flashback1710.LOG.error("Failed to capture reverse entity {}", entity.javaClass.name, failure)
            null
        }
    }
}

// ReplayReverseFrame handles movement. Strip motion tags from copies so the original NBT can still be restored.
// 연속적인 움직임은 ReplayReverseFrame에서 복원한다. 원본 NBT는 실제 복원에 쓰므로 복사본만 수정한다.
private fun sameJournalNbt(first: NBTTagCompound, second: NBTTagCompound): Boolean {
    val a = first.copy() as NBTTagCompound
    val b = second.copy() as NBTTagCompound
    for (key in TRANSFORM_NBT_KEYS) {
        a.removeTag(key)
        b.removeTag(key)
    }
    return a == b
}

private val TRANSFORM_NBT_KEYS = arrayOf("Pos", "Motion", "Rotation")

private fun sameInventory(first: List<ItemStack?>, second: List<ItemStack?>): Boolean = first.size == second.size && first.indices.all { ItemStack.areItemStacksEqual(first[it], second[it]) }
