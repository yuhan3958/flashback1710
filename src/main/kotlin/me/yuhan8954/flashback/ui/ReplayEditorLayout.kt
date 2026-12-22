package me.yuhan8954.flashback.ui

import me.yuhan8954.flashback.editor.ReplayEditorTracks

internal class ReplayEditorLayout {
    var preferredInspectorWidth: Int? = null
    var preferredTimelineHeight: Int? = null
    var preferredTrackWidth: Int? = null

    fun inspectorWidth(screenWidth: Int, requested: Int? = preferredInspectorWidth): Int {
        val initialWidth = (screenWidth * 0.30f).toInt().coerceIn(152, 220)
        return (requested ?: initialWidth).coerceIn(0, (screenWidth - SPLITTER_SIZE).coerceAtLeast(0))
    }

    fun timelineHeight(screenHeight: Int, requested: Int? = preferredTimelineHeight): Int {
        val workspaceHeight = (screenHeight - TOOLBAR_HEIGHT - SPLITTER_SIZE).coerceAtLeast(0)
        val initialHeight = (workspaceHeight * 0.28f).toInt().coerceAtMost(210)
            .coerceAtLeast(timelineHeightForRows)
        return (requested ?: initialHeight).coerceIn(0, workspaceHeight)
    }

    fun trackWidth(screenWidth: Int, requested: Int? = preferredTrackWidth): Int {
        return (requested ?: TRACK_LIST_CONTENT_WIDTH).coerceIn(0, availableTrackWidth(screenWidth))
    }

    fun graphWidth(contentWidth: Int, trackWidth: Int): Int = availableTrackWidth(contentWidth) - trackWidth

    fun timelineContentWidth(viewportWidth: Int, viewportHeight: Int): Int =
        if (timelineContentHeight(viewportWidth, viewportHeight) > viewportHeight) {
            (viewportWidth - ReplayOverflowPane.SCROLLBAR_SIZE).coerceAtLeast(0)
        } else {
            viewportWidth
        }

    fun timelineContentHeight(contentWidth: Int, viewportHeight: Int): Int {
        val trackWidth = trackWidth(contentWidth)
        val horizontalOverflow = trackWidth < TRACK_LIST_CONTENT_WIDTH || graphWidth(contentWidth, trackWidth) < TIMELINE_GRAPH_CONTENT_WIDTH
        val scrollbarHeight = if (horizontalOverflow) ReplayOverflowPane.SCROLLBAR_SIZE else 0
        return maxOf(viewportHeight, timelineHeightForRows + scrollbarHeight)
    }

    private val timelineHeightForRows: Int
        get() = TIMELINE_CONTENT_TOP + TIMELINE_BOTTOM + ReplayEditorMetrics.TIMELINE_RULER_HEIGHT +
            ReplayEditorTracks.rows.size * ReplayEditorMetrics.TRACK_ROW_HEIGHT

    private fun availableTrackWidth(contentWidth: Int): Int = (contentWidth - 2 * TIMELINE_SIDE_MARGIN - SPLITTER_SIZE).coerceAtLeast(0)

    companion object {
        const val TOOLBAR_HEIGHT = 24
        const val SPLITTER_SIZE = 6
        const val TIMELINE_CONTENT_TOP = 38
        const val TIMELINE_BOTTOM = 4
        const val TIMELINE_SIDE_MARGIN = 8
        const val TRACK_LIST_CONTENT_WIDTH = 82
        const val TIMELINE_GRAPH_CONTENT_WIDTH = 144
    }
}
