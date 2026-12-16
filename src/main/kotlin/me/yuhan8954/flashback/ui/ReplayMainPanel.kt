package me.yuhan8954.flashback.ui

import com.cleanroommc.modularui.screen.CustomModularScreen
import com.cleanroommc.modularui.screen.ModularPanel
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext
import me.yuhan8954.flashback.Flashback1710
import me.yuhan8954.flashback.ReplayLang
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.SPLITTER_SIZE
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.TOOLBAR_HEIGHT

class ReplayMainPanel internal constructor(private val layout: ReplayEditorLayout) : CustomModularScreen(Flashback1710.MODID) {
    private val gameView = ReplayContainerWidget().left(0).top(TOOLBAR_HEIGHT)
        .background(ReplayUiStyle.panelBorder())
        .child(ReplayTextWidget(ReplayLang.key("ui.game_view")).left(8).top(7).color(ReplayUiStyle.MUTED_TEXT_COLOR))
    private val inspector = ReplayInspectorPanel().right(0).top(TOOLBAR_HEIGHT)
    private val timeline = ReplayControlBar { width ->
        layout.preferredTrackWidth = layout.trackWidth(screenArea.width, width)
        updateLayout(screenArea.width, screenArea.height)
    }.left(0).right(0).bottom(0)

    private val inspectorSplitter = ReplaySplitter(vertical = true) { x ->
        val width = screenArea.width
        layout.preferredInspectorWidth = layout.inspectorWidth(width, width - SPLITTER_SIZE - x)
        updateLayout(width, screenArea.height)
    }.top(TOOLBAR_HEIGHT).width(SPLITTER_SIZE)

    private val timelineSplitter = ReplaySplitter(vertical = false) { y ->
        val height = screenArea.height
        layout.preferredTimelineHeight = layout.timelineHeight(height, height - SPLITTER_SIZE - y)
        updateLayout(screenArea.width, height)
    }.left(0).right(0).height(SPLITTER_SIZE)

    private val panel = ModularPanel(PANEL_NAME).fullScreenInvisible()
        .child(ReplayEditorToolbar().left(0).right(0).top(0).height(TOOLBAR_HEIGHT))
        .child(gameView)
        .child(inspector)
        .child(timeline)
        .child(inspectorSplitter)
        .child(timelineSplitter)

    init {
        drawDarkBackground(false)
    }

    override fun buildUI(context: ModularGuiContext): ModularPanel = panel

    override fun onResize(width: Int, height: Int) {
        updateLayout(width, height)
        super.onResize(width, height)
    }

    private fun updateLayout(width: Int, height: Int) {
        val inspectorWidth = layout.inspectorWidth(width)
        val timelineHeight = layout.timelineHeight(height)
        val workspaceHeight = (height - TOOLBAR_HEIGHT - SPLITTER_SIZE - timelineHeight).coerceAtLeast(0)
        val viewWidth = (width - SPLITTER_SIZE - inspectorWidth).coerceAtLeast(0)

        gameView.width(viewWidth).height(workspaceHeight)
        inspector.width(inspectorWidth).height(workspaceHeight)
        timeline.height(timelineHeight).setTrackWidth(layout.trackWidth(width))
        inspectorSplitter.left(viewWidth).height(workspaceHeight)
        timelineSplitter.bottom(timelineHeight)
        panel.scheduleResize()
    }

    companion object {
        const val PANEL_NAME = "replay_main"
    }
}
