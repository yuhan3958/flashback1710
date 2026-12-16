package me.yuhan8954.flashback.ui

import me.yuhan8954.flashback.editor.ReplayEditorTracks

internal class ReplayEditorLayout {
    var preferredInspectorWidth: Int? = null
    var preferredTimelineHeight: Int? = null
    var preferredTrackWidth: Int? = null

    fun inspectorWidth(screenWidth: Int, requested: Int? = preferredInspectorWidth): Int {
        val initialWidth = (screenWidth * 0.30f).toInt().coerceAtMost(220)
        return clampSize(requested ?: initialWidth, MIN_INSPECTOR_WIDTH, screenWidth - SPLITTER_SIZE, MIN_VIEW_WIDTH)
    }

    fun timelineHeight(screenHeight: Int, requested: Int? = preferredTimelineHeight): Int {
        val workspaceHeight = (screenHeight - TOOLBAR_HEIGHT - SPLITTER_SIZE).coerceAtLeast(0)
        val minimum = TIMELINE_CONTENT_TOP + TIMELINE_BOTTOM + ReplayEditorMetrics.TIMELINE_RULER_HEIGHT +
            ReplayEditorTracks.rows.size * ReplayEditorMetrics.TRACK_ROW_HEIGHT
        val initialHeight = (workspaceHeight * 0.28f).toInt().coerceAtMost(210)
        return clampSize(requested ?: initialHeight, minimum, workspaceHeight, MIN_VIEW_HEIGHT)
    }

    fun trackWidth(screenWidth: Int, requested: Int? = preferredTrackWidth): Int {
        val availableWidth = screenWidth - 2 * TIMELINE_SIDE_MARGIN - SPLITTER_SIZE
        return clampSize(requested ?: MIN_TRACK_WIDTH, MIN_TRACK_WIDTH, availableWidth, MIN_TIMELINE_WIDTH)
    }

    private fun clampSize(requested: Int, minimum: Int, available: Int, otherMinimum: Int): Int {
        val maximum = (available - otherMinimum).coerceAtLeast(0)
        return requested.coerceIn(minimum.coerceAtMost(maximum), maximum)
    }

    companion object {
        const val TOOLBAR_HEIGHT = 24
        const val SPLITTER_SIZE = 6
        const val TIMELINE_CONTENT_TOP = 38
        const val TIMELINE_BOTTOM = 4
        const val TIMELINE_SIDE_MARGIN = 8

        private const val MIN_INSPECTOR_WIDTH = 152
        private const val MIN_VIEW_WIDTH = 144
        private const val MIN_VIEW_HEIGHT = 64
        private const val MIN_TRACK_WIDTH = 82
        private const val MIN_TIMELINE_WIDTH = 144
    }
}
