package me.yuhan8954.flashback.replay

import com.mojang.authlib.GameProfile
import me.yuhan8954.flashback.camera.ReplayCameraController
import me.yuhan8954.flashback.mixin.AccessorNetHandlerPlayClient
import me.yuhan8954.flashback.snapshot.ReplaySnapshot
import me.yuhan8954.flashback.snapshot.SnapshotRestorer
import net.minecraft.client.Minecraft
import net.minecraft.client.entity.EntityClientPlayerMP
import net.minecraft.client.gui.GuiMainMenu
import net.minecraft.client.multiplayer.PlayerControllerMP
import net.minecraft.client.multiplayer.WorldClient
import net.minecraft.entity.EntityLivingBase
import net.minecraft.network.Packet
import net.minecraft.stats.StatFileWriter
import net.minecraft.util.MovementInput
import net.minecraft.world.EnumDifficulty
import net.minecraft.world.WorldSettings
import net.minecraft.world.WorldType
import java.util.UUID

/**
 * Preserves the original Minecraft references while the replay owns the client world.
 * Between open and close, any number of resets can replace the replay world without changing where we return.
 *
 * Minecraft의 월드 참조를 빌려 쓰는 동안 원래 상태를 보관한다.
 * open → reset(0회 이상) → close 순서이며 reset은 복귀할 대상을 바꾸지 않는다.
 */
class ReplaySession(val minecraft: Minecraft) {
    lateinit var networkManager: ReplayNetworkManager
        private set
    lateinit var handler: ReplayNetHandler
        private set
    lateinit var world: ReplayWorld
        private set

    /**
     * The spectator handles input and sound. [recordedPlayer] represents the recorded character.
     *
     * 입력과 소리를 담당하는 관전자. 녹화 속 캐릭터는 [recordedPlayer]다.
     */
    lateinit var player: EntityClientPlayerMP
        private set
    lateinit var recordedPlayer: EntityReplayPlayer
        private set
    lateinit var cameraController: ReplayCameraController
        private set

    private val statFileWriter = StatFileWriter()
    private var liveWorld: WorldClient? = null
    private var livePlayer: EntityClientPlayerMP? = null
    private var liveViewEntity: EntityLivingBase? = null
    private var livePlayerController: PlayerControllerMP? = null

    var active = false
        private set

    fun open(snapshot: ReplaySnapshot) {
        close()
        liveWorld = minecraft.theWorld
        livePlayer = minecraft.thePlayer
        liveViewEntity = minecraft.renderViewEntity
        livePlayerController = minecraft.playerController

        createWorld(snapshot)
        placeSpectator(snapshot)
        try {
            loadWorld(snapshot, "Loading replay...")
            check(cameraController.enable()) { "Replay free camera could not be enabled" }
            active = true
        } catch (failure: Throwable) {
            restoreLiveWorld()
            throw failure
        }
    }

    fun reset(snapshot: ReplaySnapshot) {
        check(active) { "Replay session is not active" }
        val currentScreen = minecraft.currentScreen
        val freeCameraActive = cameraController.state.active
        val view = minecraft.renderViewEntity
        val x = view?.posX ?: snapshot.player.x
        val y = view?.posY ?: snapshot.player.y
        val z = view?.posZ ?: snapshot.player.z
        val yaw = view?.rotationYaw ?: snapshot.player.yaw
        val pitch = view?.rotationPitch ?: snapshot.player.pitch

        cameraController.close()
        createWorld(snapshot)
        if (freeCameraActive) {
            // enable() adds eye height. Subtract it here to prevent the camera from rising on every seek.
            // enable()은 관전자의 눈높이를 더한다. 탐색할 때마다 시점이 올라가지 않도록 미리 뺀다.
            player.setPositionAndRotation(x, y - player.eyeHeight, z, yaw, pitch)
        } else {
            placeSpectator(snapshot)
        }
        loadWorld(snapshot, "Seeking replay...")

        if (freeCameraActive) {
            minecraft.renderViewEntity = player
            cameraController.enable()
        } else {
            minecraft.renderViewEntity = recordedPlayer
        }
        if (currentScreen != null && minecraft.currentScreen !== currentScreen) {
            minecraft.displayGuiScreen(currentScreen)
        }
    }

    private fun createWorld(snapshot: ReplaySnapshot) {
        networkManager = ReplayNetworkManager()
        handler = ReplayNetHandler(minecraft, networkManager)
        networkManager.setNetHandler(handler)

        val settings = WorldSettings(snapshot.seed, WorldSettings.GameType.CREATIVE, false, false, WorldType.DEFAULT)
        world = ReplayWorld(handler, settings, snapshot.dimensionId, EnumDifficulty.NORMAL, minecraft.mcProfiler)
        (handler as AccessorNetHandlerPlayClient).setReplayWorld(world)

        val profile = GameProfile(snapshot.player.profileId?.let(UUID::fromString), snapshot.player.profileName)
        recordedPlayer = EntityReplayPlayer(minecraft, world, minecraft.session, handler, statFileWriter, profile)
        recordedPlayer.movementInput = MovementInput()
        player = EntityReplaySpectator(minecraft, world, minecraft.session, handler, statFileWriter)
    }

    private fun placeSpectator(snapshot: ReplaySnapshot) {
        val start = snapshot.player
        player.setPositionAndRotation(start.x, start.y, start.z, start.yaw, start.pitch)
    }

    private fun loadWorld(snapshot: ReplaySnapshot, message: String) {
        minecraft.thePlayer = player
        minecraft.playerController = PlayerControllerMP(minecraft, handler).also {
            it.setGameType(WorldSettings.GameType.CREATIVE)
        }
        minecraft.loadWorld(world, message)
        SnapshotRestorer.restore(world, recordedPlayer, snapshot)
        cameraController = ReplayCameraController(this)
    }

    fun close() {
        if (!active) return
        cameraController.close()
        active = false
        restoreLiveWorld()
    }

    // Vanilla handlers read thePlayer directly. Restore the spectator immediately afterwards for input.
    // 바닐라 패킷 핸들러는 thePlayer를 직접 참조한다. 입력을 받을 관전자는 처리 직후 복구한다.
    fun processClientboundPacket(packet: Packet) {
        try {
            minecraft.thePlayer = recordedPlayer
            packet.processPacket(handler)
        } finally {
            minecraft.thePlayer = player
        }
    }

    fun syncSoundListener() {
        val view = minecraft.renderViewEntity ?: return
        if (view === player) return

        player.setPositionAndRotation(
            view.posX,
            view.posY + view.eyeHeight - player.eyeHeight,
            view.posZ,
            view.rotationYaw,
            view.rotationPitch,
        )
        player.prevPosX = view.prevPosX
        player.prevPosY = view.prevPosY + view.eyeHeight - player.eyeHeight
        player.prevPosZ = view.prevPosZ
        player.prevRotationYaw = view.prevRotationYaw
        player.prevRotationPitch = view.prevRotationPitch
    }

    private fun restoreLiveWorld() {
        minecraft.playerController = livePlayerController
        val restoredWorld = liveWorld
        val restoredPlayer = livePlayer
        if (restoredWorld != null && restoredPlayer != null) {
            minecraft.thePlayer = restoredPlayer
            minecraft.loadWorld(restoredWorld, "Returning to world...")
            minecraft.renderViewEntity = liveViewEntity ?: restoredPlayer
            minecraft.displayGuiScreen(null)
        } else {
            minecraft.loadWorld(null)
            minecraft.displayGuiScreen(GuiMainMenu())
        }

        liveWorld = null
        livePlayer = null
        liveViewEntity = null
        livePlayerController = null
    }
}
