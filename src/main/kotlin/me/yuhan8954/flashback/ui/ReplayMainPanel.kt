package me.yuhan8954.flashback.ui

import com.cleanroommc.modularui.screen.ModularPanel
import com.cleanroommc.modularui.screen.ModularScreen
import me.yuhan8954.flashback.Flashback1710
import me.yuhan8954.flashback.ReplayLang
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.SPLITTER_SIZE
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.TOOLBAR_HEIGHT

class ReplayMainPanel private constructor(private val editor: EditorPanel) : ModularScreen(Flashback1710.MODID, editor) {
    internal constructor(layout: ReplayEditorLayout) : this(EditorPanel(layout))

    private var activeSplitter: ReplaySplitter? = null

    init {
        drawDarkBackground(false)
    }

    override fun onResize(width: Int, height: Int) {
        editor.updateLayout(width, height)
        super.onResize(width, height)
    }

    internal fun beginResize(x: Int, y: Int): Boolean {
        activeSplitter = editor.splitters.firstOrNull { it.beginDrag(x, y) }
        return activeSplitter != null
    }

    internal fun dragResize(x: Int, y: Int): Boolean {
        val splitter = activeSplitter ?: return false
        splitter.dragTo(x, y)
        return true
    }

    internal fun endResize(x: Int, y: Int): Boolean {
        val resized = dragResize(x, y)
        activeSplitter = null
        return resized
    }

    private class EditorPanel(private val layout: ReplayEditorLayout) : ModularPanel(PANEL_NAME) {
        private val gameView = ReplayContainerWidget().left(0).top(TOOLBAR_HEIGHT)
            .background(ReplayUiStyle.panelBorder())
            .child(ReplayTextWidget(ReplayLang.key("ui.game_view")).left(8).top(7).color(ReplayUiStyle.MUTED_TEXT_COLOR))
        private val inspector = ReplayInspectorPanel().right(0).top(TOOLBAR_HEIGHT)
        private val timeline = ReplayControlBar { width ->
            layout.preferredTrackWidth = layout.trackWidth(area.width, width)
            updateLayout(area.width, area.height)
        }.left(0).right(0).bottom(0)

        private val inspectorSplitter = ReplaySplitter(vertical = true) { x ->
            val width = area.width
            layout.preferredInspectorWidth = layout.inspectorWidth(width, width - SPLITTER_SIZE - x)
            updateLayout(width, area.height)
        }.top(TOOLBAR_HEIGHT).width(SPLITTER_SIZE)

        private val timelineSplitter = ReplaySplitter(vertical = false) { y ->
            val height = area.height
            layout.preferredTimelineHeight = layout.timelineHeight(height, height - SPLITTER_SIZE - y)
            updateLayout(area.width, height)
        }.left(0).right(0).height(SPLITTER_SIZE)

        val splitters = listOf(inspectorSplitter, timelineSplitter, timeline.trackSplitter)

        init {
            fullScreenInvisible()
                .child(ReplayEditorToolbar().left(0).right(0).top(0).height(TOOLBAR_HEIGHT))
                .child(gameView)
                .child(inspector)
                .child(timeline)
                .child(inspectorSplitter)
                .child(timelineSplitter)
        }

        fun updateLayout(width: Int, height: Int) {
            val inspectorWidth = layout.inspectorWidth(width)
            val timelineHeight = layout.timelineHeight(height)
            val workspaceHeight = (height - TOOLBAR_HEIGHT - SPLITTER_SIZE - timelineHeight).coerceAtLeast(0)
            val viewWidth = (width - SPLITTER_SIZE - inspectorWidth).coerceAtLeast(0)

            gameView.width(viewWidth).height(workspaceHeight)
            inspector.width(inspectorWidth).height(workspaceHeight)
            timeline.height(timelineHeight).setTrackWidth(layout.trackWidth(width))
            inspectorSplitter.left(viewWidth).height(workspaceHeight)
            timelineSplitter.bottom(timelineHeight)
            scheduleResize()
        }
    }

    companion object {
        const val PANEL_NAME = "replay_main"
    }
}
