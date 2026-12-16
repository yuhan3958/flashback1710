package me.yuhan8954.flashback.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ReplayEditorLayoutTest {
    @Test
    fun dragLimitsKeepPanelsUsableAtMinimumGuiResolution() {
        val layout = ReplayEditorLayout()

        assertEquals(152, layout.inspectorWidth(320, requested = -100))
        assertEquals(170, layout.inspectorWidth(320, requested = 400))
        assertEquals(128, layout.timelineHeight(240, requested = -100))
        assertEquals(146, layout.timelineHeight(240, requested = 400))
        assertEquals(82, layout.trackWidth(320, requested = -100))
        assertEquals(154, layout.trackWidth(320, requested = 400))
    }

    @Test
    fun enlargingGuiRestoresPreferredSizesAfterTemporaryClamping() {
        val layout = ReplayEditorLayout().apply {
            preferredInspectorWidth = 300
            preferredTimelineHeight = 260
            preferredTrackWidth = 200
        }

        assertEquals(170, layout.inspectorWidth(320))
        assertEquals(146, layout.timelineHeight(240))
        assertEquals(154, layout.trackWidth(320))

        assertEquals(300, layout.inspectorWidth(854))
        assertEquals(260, layout.timelineHeight(480))
        assertEquals(200, layout.trackWidth(854))
    }
}
