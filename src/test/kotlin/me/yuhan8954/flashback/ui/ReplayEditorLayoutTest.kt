package me.yuhan8954.flashback.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ReplayEditorLayoutTest {
    @Test
    fun eachPaneCanUseAllTheSpaceOrCollapseCompletely() {
        val layout = ReplayEditorLayout()

        assertEquals(0, layout.inspectorWidth(320, requested = -100))
        assertEquals(314, layout.inspectorWidth(320, requested = 400))
        assertEquals(0, layout.timelineHeight(240, requested = -100))
        assertEquals(210, layout.timelineHeight(240, requested = 400))
        assertEquals(0, layout.trackWidth(320, requested = -100))
        assertEquals(298, layout.trackWidth(320, requested = 400))
    }

    @Test
    fun eachPaneCanShrinkFromItsDefaultAtSmallGuiResolution() {
        val layout = ReplayEditorLayout()

        assertEquals(152, layout.inspectorWidth(320))
        assertEquals(128, layout.timelineHeight(240))
        assertEquals(82, layout.trackWidth(320))

        assertEquals(132, layout.inspectorWidth(320, requested = 132))
        assertEquals(116, layout.timelineHeight(240, requested = 116))
        assertEquals(62, layout.trackWidth(320, requested = 62))
    }

    @Test
    fun shrinkingTheTimelineKeepsRoomForItsFullSizeRowsAndScrollbars() {
        val layout = ReplayEditorLayout()

        assertEquals(320, layout.timelineContentWidth(320, 128))
        assertEquals(316, layout.timelineContentWidth(320, 40))
        assertEquals(128, layout.timelineContentHeight(316, 40))

        layout.preferredTrackWidth = 20
        assertEquals(316, layout.timelineContentWidth(320, 128))
        assertEquals(132, layout.timelineContentHeight(316, 128))
    }

    @Test
    fun enlargingGuiRestoresPreferredSizesAfterTemporaryClamping() {
        val layout = ReplayEditorLayout().apply {
            preferredInspectorWidth = 300
            preferredTimelineHeight = 260
            preferredTrackWidth = 200
        }

        assertEquals(194, layout.inspectorWidth(200))
        assertEquals(130, layout.timelineHeight(160))
        assertEquals(178, layout.trackWidth(200))

        assertEquals(300, layout.inspectorWidth(854))
        assertEquals(260, layout.timelineHeight(480))
        assertEquals(200, layout.trackWidth(854))
    }
}
