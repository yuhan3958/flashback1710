package me.yuhan8954.flashback.ui

import cpw.mods.fml.common.eventhandler.SubscribeEvent
import me.yuhan8954.flashback.Flashback1710
import me.yuhan8954.flashback.recording.ReplayRecorder
import me.yuhan8954.flashback.replay.ReplayPlayer
import net.minecraft.client.Minecraft
import net.minecraft.client.gui.Gui
import net.minecraft.client.gui.GuiButton
import net.minecraft.client.gui.GuiIngameMenu
import net.minecraftforge.client.event.GuiScreenEvent

internal object ReplayPauseMenu {
    private const val BUTTON_SIZE = 18
    private const val BUTTON_GAP = 4
    private const val RIGHT_MARGIN = 8
    private const val VANILLA_BUTTON_HALF_WIDTH = 100

    @SubscribeEvent
    fun onMenuInitialized(event: GuiScreenEvent.InitGuiEvent.Post) {
        if (event.gui !is GuiIngameMenu || !inLiveWorld()) return

        val menuRight = event.gui.width / 2 + VANILLA_BUTTON_HALF_WIDTH
        val x = (menuRight + BUTTON_GAP).coerceAtMost(event.gui.width - RIGHT_MARGIN - BUTTON_SIZE)
        val top = event.gui.height / 4 + 8
        Action.entries.forEachIndexed { index, action ->
            val y = top + index * (BUTTON_SIZE + BUTTON_GAP)
            event.buttonList.add(IconButton(action, x, y))
        }
    }

    @SubscribeEvent
    fun onMenuButton(event: GuiScreenEvent.ActionPerformedEvent.Post) {
        if (event.gui !is GuiIngameMenu || !inLiveWorld()) return
        val button = event.button as? IconButton ?: return
        if (!button.action.isEnabled()) return

        runCatching {
            when (button.action) {
                Action.RECORD -> ReplayRecorder.startNew(ReplayLibraryController.replayDirectory)
                Action.STOP -> ReplayRecorder.stop()
                Action.LIBRARY -> ReplayLibraryController.open()
            }
        }.onFailure {
            Flashback1710.LOG.error("Replay pause menu action failed: ${button.action}", it)
        }
    }

    private fun inLiveWorld(): Boolean {
        val minecraft = Minecraft.getMinecraft()
        return minecraft.theWorld != null && minecraft.thePlayer != null && !ReplayPlayer.playing
    }

    private enum class Action(val buttonId: Int) {
        RECORD(171011),
        STOP(171012),
        LIBRARY(171013),
        ;

        fun isEnabled(): Boolean = when (this) {
            RECORD -> ReplayRecorder.currentFile == null
            STOP -> ReplayRecorder.currentFile != null
            LIBRARY -> true
        }
    }

    private class IconButton(val action: Action, x: Int, y: Int) : GuiButton(action.buttonId, x, y, BUTTON_SIZE, BUTTON_SIZE, "") {

        init {
            enabled = action.isEnabled()
        }

        override fun drawButton(minecraft: Minecraft, mouseX: Int, mouseY: Int) {
            if (!visible) return

            enabled = action.isEnabled()
            super.drawButton(minecraft, mouseX, mouseY)

            val left = xPosition + 5
            val top = yPosition + 5
            val color = when {
                !enabled -> 0xFF909090.toInt()
                action == Action.RECORD -> 0xFFFF5555.toInt()
                else -> 0xFFF0F0F0.toInt()
            }

            when (action) {
                Action.RECORD -> {
                    Gui.drawRect(left + 2, top, left + 6, top + 8, color)
                    Gui.drawRect(left + 1, top + 1, left + 7, top + 7, color)
                    Gui.drawRect(left, top + 2, left + 8, top + 6, color)
                }
                Action.STOP -> Gui.drawRect(left, top, left + 8, top + 8, color)
                Action.LIBRARY -> {
                    Gui.drawRect(left, top + 1, left + 4, top + 3, color)
                    Gui.drawRect(left, top + 3, left + 8, top + 7, color)
                }
            }
        }
    }
}
