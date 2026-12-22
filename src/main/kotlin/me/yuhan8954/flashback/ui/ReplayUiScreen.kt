package me.yuhan8954.flashback.ui

import com.cleanroommc.modularui.screen.GuiScreenWrapper
import me.yuhan8954.flashback.editor.ReplayEditorController
import me.yuhan8954.flashback.replay.ReplayPlayer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.ScaledResolution
import org.lwjgl.input.Keyboard
import org.lwjgl.input.Mouse

class ReplayUiScreen(
    private val editor: ReplayMainPanel,
) : GuiScreenWrapper(
    editor,
) {
    private var sceneHudResolution: ScaledResolution? = null

    fun sceneViewport(displayWidth: Int, displayHeight: Int, scale: Int): ReplaySceneViewport =
        editor.sceneViewport(displayWidth, displayHeight, scale)

    fun drawSceneHud(partialTicks: Float, viewport: ReplaySceneViewport) {
        val resolution = ScaledResolution(mc, viewport.width, viewport.height)
        val mouseX = Mouse.getX() * resolution.scaledWidth / viewport.width
        val mouseY = resolution.scaledHeight - (Mouse.getY() - viewport.y) * resolution.scaledHeight / viewport.height - 1
        sceneHudResolution = resolution
        try {
            mc.ingameGUI.renderGameOverlay(partialTicks, true, mouseX, mouseY)
        } finally {
            sceneHudResolution = null
        }
    }

    override fun doesGuiPauseGame(): Boolean = false

    fun initializeLayout() {
        screen.onResize(
            width,
            height,
        )
    }

    override fun keyTyped(
        character: Char,
        keyCode: Int,
    ) {
        if (ReplayValueInput.text != null) {
            when (keyCode) {
                Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER -> ReplayValueInput.commit()
                Keyboard.KEY_ESCAPE -> ReplayValueInput.cancel()
                Keyboard.KEY_BACK -> ReplayValueInput.backspace()
                else -> ReplayValueInput.type(character)
            }
            return
        }
        if (keyCode == Keyboard.KEY_ESCAPE) return

        if (Keyboard.isKeyDown(Keyboard.KEY_LMENU) || Keyboard.isKeyDown(Keyboard.KEY_RMENU)) {
            when (keyCode) {
                Keyboard.KEY_F1 -> {
                    ReplayUiController.toggleHudVisibility()
                    return
                }

                Keyboard.KEY_SPACE -> {
                    ReplayPlayer.togglePause()
                    return
                }
                Keyboard.KEY_DELETE -> {
                    ReplayEditorController.deleteSelectedKeyframe()
                    return
                }
                Keyboard.KEY_LEFT -> {
                    ReplayPlayer.seek(ReplayPlayer.currentTimeNanos - seekStep())
                    return
                }
                Keyboard.KEY_RIGHT -> {
                    ReplayPlayer.seek(ReplayPlayer.currentTimeNanos + seekStep())
                    return
                }
                Keyboard.KEY_I -> {
                    ReplayEditorController.setInPoint()
                    return
                }
                Keyboard.KEY_O -> {
                    ReplayEditorController.setOutPoint()
                    return
                }
                Keyboard.KEY_M -> {
                    ReplayEditorController.addMarker()
                    return
                }
                Keyboard.KEY_K -> {
                    ReplayEditorController.addKeyframeToActiveTrack()
                    return
                }
            }
        }

        super.keyTyped(
            character,
            keyCode,
        )
    }

    private fun seekStep(): Long = if (Keyboard.isKeyDown(Keyboard.KEY_LSHIFT) ||
        Keyboard.isKeyDown(Keyboard.KEY_RSHIFT)
    ) {
        1_000_000_000L
    } else {
        50_000_000L
    }

    internal fun handleResizeInput(): Boolean {
        val button = Mouse.getEventButton()
        if (button != 0 && button != -1) return false

        val x = Mouse.getEventX() * width / mc.displayWidth
        val y = height - Mouse.getEventY() * height / mc.displayHeight - 1
        return when {
            button == -1 -> editor.dragResize(x, y)
            Mouse.getEventButtonState() -> editor.beginResize(x, y)
            else -> editor.endResize(x, y)
        }
    }

    override fun handleMouseInput() {
        super.handleMouseInput()

        if (
            ReplayPlayer.freeCameraActive &&
            Mouse.isButtonDown(
                CAMERA_LOOK_BUTTON,
            )
        ) {
            ReplayPlayer.handleUiCameraInput(
                Mouse.getEventDX(),
                Mouse.getEventDY(),
            )
        }
    }

    companion object {
        @JvmStatic
        fun hudResolution(minecraft: Minecraft, width: Int, height: Int): ScaledResolution =
            (minecraft.currentScreen as? ReplayUiScreen)?.sceneHudResolution ?: ScaledResolution(minecraft, width, height)

        private const val CAMERA_LOOK_BUTTON = 1
    }
}
