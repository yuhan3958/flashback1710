package me.yuhan8954.flashback.ui

import com.cleanroommc.modularui.screen.ModularPanel
import com.cleanroommc.modularui.screen.ModularScreen
import me.yuhan8954.flashback.Flashback1710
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

    internal fun sceneViewport(displayWidth: Int, displayHeight: Int, scale: Int): ReplaySceneViewport =
        editor.sceneViewport(displayWidth, displayHeight, scale)

    internal fun beginResize(x: Int, y: Int): Boolean {
        activeSplitter = editor.beginResize(x, y)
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
        private var viewWidth = 0
        private var viewHeight = 0
        private val inspector = ReplayInspectorPanel().left(0).top(0)
        private val inspectorViewport = ReplayOverflowPane(horizontal = true, vertical = true)
            .right(0).top(TOOLBAR_HEIGHT).child(inspector)
        private val timeline = ReplayControlBar(::resizeTrackList, ::hasTimelineOverflow).left(0).top(0)
        private val timelineViewport = ReplayOverflowPane(vertical = true).left(0).bottom(0).child(timeline)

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

        init {
            fullScreenInvisible()
                .child(ReplayEditorToolbar().left(0).right(0).top(0).height(TOOLBAR_HEIGHT))
                .child(inspectorViewport)
                .child(timelineViewport)
                .child(inspectorSplitter)
                .child(timelineSplitter)
        }

        fun beginResize(x: Int, y: Int): ReplaySplitter? = when {
            inspectorSplitter.beginDrag(x, y) -> inspectorSplitter
            timelineSplitter.beginDrag(x, y) -> timelineSplitter
            timelineViewport.area.isInside(x, y) && timeline.trackSplitter.beginDrag(x, y + timelineViewport.scrollY) -> timeline.trackSplitter
            else -> null
        }

        private fun hasTimelineOverflow(): Boolean = timelineViewport.hasOverflow

        private fun resizeTrackList(width: Int) {
            layout.preferredTrackWidth = layout.trackWidth(timeline.area.width, width)
            updateLayout(area.width, area.height)
        }

        fun sceneViewport(displayWidth: Int, displayHeight: Int, scale: Int): ReplaySceneViewport =
            ReplaySceneViewport.fromEditor(viewWidth, viewHeight, displayWidth, displayHeight, scale)

        fun updateLayout(width: Int, height: Int) {
            val inspectorWidth = layout.inspectorWidth(width)
            val timelineHeight = layout.timelineHeight(height)
            viewHeight = (height - TOOLBAR_HEIGHT - SPLITTER_SIZE - timelineHeight).coerceAtLeast(0)
            viewWidth = (width - SPLITTER_SIZE - inspectorWidth).coerceAtLeast(0)

            val inspectorScrollbar = if (viewHeight < ReplayInspectorPanel.CONTENT_HEIGHT) ReplayOverflowPane.SCROLLBAR_SIZE else 0
            val inspectorContentWidth = maxOf(inspectorWidth - inspectorScrollbar, ReplayInspectorPanel.CONTENT_WIDTH)
            inspector.width(inspectorContentWidth).height(ReplayInspectorPanel.CONTENT_HEIGHT)
            inspectorViewport.fit(inspectorWidth, viewHeight, inspectorContentWidth, ReplayInspectorPanel.CONTENT_HEIGHT)

            val timelineContentWidth = layout.timelineContentWidth(width, timelineHeight)
            val timelineContentHeight = layout.timelineContentHeight(timelineContentWidth, timelineHeight)
            val trackWidth = layout.trackWidth(timelineContentWidth)
            timeline.width(timelineContentWidth).height(timelineContentHeight)
            timeline.resizeTracks(trackWidth, layout.graphWidth(timelineContentWidth, trackWidth), timelineContentHeight)
            timelineViewport.fit(width, timelineHeight, timelineContentWidth, timelineContentHeight)
            inspectorSplitter.left(viewWidth).height(viewHeight)
            timelineSplitter.bottom(timelineHeight)
            scheduleResize()
        }
    }

    companion object {
        const val PANEL_NAME = "replay_main"
    }
}
