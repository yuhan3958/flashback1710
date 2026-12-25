package me.yuhan8954.flashback.replay

import net.minecraft.entity.Entity
import net.minecraft.entity.EntityLivingBase

/**
 * Stores motion per tick. [ReplayMutationJournal] handles inventory and NBT changes.
 *
 * 매 틱 보관할 수 있도록 위치와 움직임만 저장한다. 인벤토리와 NBT는 ReplayMutationJournal이 담당한다.
 */
data class ReplayReverseFrame(
    val timestampNanos: Long,
    val packetIndex: Int,
    private val worldState: ReplayWorldMutationState,
    private val timeBase: ReplayTimeBase,
    private val playerTransform: ReplayPlayerTransformState,
    private val entityTransforms: Map<Int, ReplayEntityTransformState>,
) {
    val entityTransformCount: Int get() = entityTransforms.size

    fun restore(session: ReplaySession, newerFrame: ReplayReverseFrame?, interpolation: Double) {
        worldState.restore(session.world)
        session.world.correctReplayTime(timeBase.worldTime, timeBase.total, timeBase.timestamp)
        session.world.seekReplayTime(timestampNanos)
        playerTransform.restore(session.recordedPlayer, newerFrame?.playerTransform, interpolation)
        for ((id, state) in entityTransforms) {
            val target = session.world.getEntityByID(id) ?: continue
            // A different entity type may have reused the ID of a removed entity.
            // 사라진 엔티티의 ID가 다른 종류의 엔티티에 재사용될 수 있다.
            if (target.javaClass.name != state.entityClass) continue
            state.restore(target, newerFrame?.entityTransforms?.get(id), interpolation)
        }
    }

    companion object {
        fun capture(session: ReplaySession, timestampNanos: Long, packetIndex: Int): ReplayReverseFrame {
            val entities = session.world.loadedEntityList.asSequence()
                .filterIsInstance<Entity>()
                .filter { it !== session.recordedPlayer && it !== session.player }
                .associate { it.entityId to ReplayEntityTransformState.capture(it) }
            return ReplayReverseFrame(
                timestampNanos,
                packetIndex,
                ReplayWorldMutationState.capture(session.world),
                session.world.timeBase,
                ReplayPlayerTransformState.capture(session.recordedPlayer),
                entities,
            )
        }
    }
}

data class ReplayPlayerTransformState(
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
    val motionX: Double,
    val motionY: Double,
    val motionZ: Double,
) {
    fun restore(player: EntityReplayPlayer, newerState: ReplayPlayerTransformState?, interpolation: Double) {
        player.preservePreviousPose {
            applyMotion(player, newerState, interpolation)
        }
    }

    internal fun applyMotion(player: EntityReplayPlayer, newer: ReplayPlayerTransformState?, t: Double) {
        player.setPositionAndRotation(
            interpolate(x, newer?.x, t),
            interpolate(y, newer?.y, t),
            interpolate(z, newer?.z, t),
            interpolateYaw(yaw, newer?.yaw, t),
            interpolate(pitch, newer?.pitch, t),
        )
        player.motionX = interpolate(motionX, newer?.motionX, t)
        player.motionY = interpolate(motionY, newer?.motionY, t)
        player.motionZ = interpolate(motionZ, newer?.motionZ, t)
    }

    companion object {
        fun capture(player: EntityReplayPlayer) = ReplayPlayerTransformState(
            player.posX,
            player.posY,
            player.posZ,
            player.rotationYaw,
            player.rotationPitch,
            player.motionX,
            player.motionY,
            player.motionZ,
        )
    }
}

data class ReplayEntityTransformState(
    val entityId: Int,
    val entityClass: String,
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
    val rotationYawHead: Float?,
) {
    fun restore(target: Entity, newerState: ReplayEntityTransformState?, interpolation: Double) {
        target.preservePreviousPose {
            applyMotion(target, newerState, interpolation)
        }
        applyHeadYaw(target, newerState, interpolation)
    }

    internal fun applyMotion(target: Entity, newer: ReplayEntityTransformState?, t: Double) {
        target.setPositionAndRotation(
            interpolate(x, newer?.x, t),
            interpolate(y, newer?.y, t),
            interpolate(z, newer?.z, t),
            interpolateYaw(yaw, newer?.yaw, t),
            interpolate(pitch, newer?.pitch, t),
        )
        target.motionX = interpolate(motionX, newer?.motionX, t)
        target.motionY = interpolate(motionY, newer?.motionY, t)
        target.motionZ = interpolate(motionZ, newer?.motionZ, t)
        target.serverPosX = interpolate(serverPosX, newer?.serverPosX, t)
        target.serverPosY = interpolate(serverPosY, newer?.serverPosY, t)
        target.serverPosZ = interpolate(serverPosZ, newer?.serverPosZ, t)
    }

    internal fun applyHeadYaw(target: Entity, newer: ReplayEntityTransformState?, t: Double) {
        if (target !is EntityLivingBase || rotationYawHead == null) return
        target.prevRotationYawHead = target.rotationYawHead
        target.rotationYawHead = interpolateYaw(rotationYawHead, newer?.rotationYawHead, t)
    }

    companion object {
        fun capture(entity: Entity) = ReplayEntityTransformState(
            entity.entityId, entity.javaClass.name,
            entity.posX, entity.posY, entity.posZ, entity.rotationYaw, entity.rotationPitch,
            entity.motionX, entity.motionY, entity.motionZ,
            entity.serverPosX, entity.serverPosY, entity.serverPosZ,
            (entity as? EntityLivingBase)?.rotationYawHead,
        )
    }
}

// readFromNBT and setPositionAndRotation overwrite previous coordinates. Keep the original pose
// as the starting point for interpolation from the last rendered view.
// readFromNBT와 setPositionAndRotation이 이전 좌표까지 바꾼다. 렌더러가 직전 화면에서
// 복원한 위치로 부드럽게 이동하도록 호출 전 좌표를 보간의 출발점으로 되돌린다.
internal inline fun Entity.preservePreviousPose(restore: () -> Unit) {
    val x = posX
    val y = posY
    val z = posZ
    val yaw = rotationYaw
    val pitch = rotationPitch
    restore()
    prevPosX = x
    prevPosY = y
    prevPosZ = z
    lastTickPosX = x
    lastTickPosY = y
    lastTickPosZ = z
    prevRotationYaw = yaw
    prevRotationPitch = pitch
}

private fun interpolate(from: Double, to: Double?, t: Double): Double = if (to == null) from else from + (to - from) * t

private fun interpolate(from: Float, to: Float?, t: Double): Float = if (to == null) from else (from + (to - from) * t).toFloat()

private fun interpolate(from: Int, to: Int?, t: Double): Int = if (to == null) from else (from + (to - from) * t).toInt()

// Take the short arc from 179° to -179° instead of rotating almost a full turn.
// 179°에서 -179°로 갈 때 한 바퀴 돌지 않도록 짧은 쪽을 택한다.
internal fun interpolateYaw(from: Float, to: Float?, t: Double): Float {
    if (to == null) return from
    var delta = to - from
    while (delta < -180f) delta += 360f
    while (delta >= 180f) delta -= 360f
    return (from + delta * t).toFloat()
}
