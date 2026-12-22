package me.yuhan8954.flashback.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ReplayMainPanelTest {
    @Test
    fun createsEditorPanelDuringScreenConstruction() {
        val screen = ReplayMainPanel(ReplayEditorLayout())

        assertEquals(ReplayMainPanel.PANEL_NAME, screen.mainPanel.name)
    }

    @Test
    fun resizingFollowsPointerEventsOutsideTheHandleUntilRelease() {
        val layout = ReplayEditorLayout()
        val screen = ReplayMainPanel(layout)
        val panel = screen.mainPanel
        val handle = panel.children.filterIsInstance<ReplaySplitter>().first()
        panel.area.set(0, 0, 427, 240)
        handle.area.set(269, 24, 6, 82)

        assertFalse(screen.beginResize(260, 48))
        assertTrue(screen.beginResize(272, 48))
        assertTrue(screen.endResize(272, 48))
        assertNull(layout.preferredInspectorWidth)
        assertTrue(screen.beginResize(272, 48))
        assertTrue(screen.dragResize(232, 160))
        assertEquals(192, layout.preferredInspectorWidth)
        assertTrue(screen.endResize(227, 160))
        assertEquals(197, layout.preferredInspectorWidth)
        assertFalse(screen.dragResize(200, 160))
        assertEquals(197, layout.preferredInspectorWidth)
    }

    @Test
    fun resizeHandlesCanShrinkTheirPanesFromTheDefaultLayout() {
        val layout = ReplayEditorLayout()
        val screen = ReplayMainPanel(layout)
        val panel = screen.mainPanel
        val (inspectorHandle, timelineHandle) = panel.children.filterIsInstance<ReplaySplitter>()
        val timelineViewport = panel.children.filterIsInstance<ReplayOverflowPane>().last()
        val timeline = timelineViewport.children.filterIsInstance<ReplayControlBar>().single()
        val tracksHandle = timeline.trackSplitter
        panel.area.set(0, 0, 427, 240)
        inspectorHandle.area.set(269, 24, 6, 82)
        timelineHandle.area.set(0, 106, 427, 6)
        timelineViewport.area.set(0, 112, 427, 128)
        timeline.area.set(0, 112, 427, 128)
        tracksHandle.area.set(90, 150, 6, 86)

        assertTrue(screen.beginResize(272, 48))
        assertTrue(screen.endResize(292, 48))
        assertEquals(132, layout.preferredInspectorWidth)

        assertTrue(screen.beginResize(200, 109))
        assertTrue(screen.endResize(200, 121))
        assertEquals(116, layout.preferredTimelineHeight)
        val scene = screen.sceneViewport(1280, 719, 3)
        assertEquals(ReplaySceneViewport(y = 365, width = 867, height = 282), scene)
        assertEquals(867f / 282f, scene.aspectRatio)

        assertTrue(screen.beginResize(93, 170))
        assertTrue(screen.endResize(73, 170))
        assertEquals(62, layout.preferredTrackWidth)
    }

    @Test
    fun sceneViewportClipsToFramebufferAndSkipsCollapsedViews() {
        val viewport = ReplaySceneViewport.fromEditor(427, 216, 1280, 719, 3)
        assertEquals(ReplaySceneViewport(y = 0, width = 1280, height = 647), viewport)
        assertFalse(viewport.isEmpty)

        assertTrue(ReplaySceneViewport.fromEditor(0, 216, 1280, 719, 3).isEmpty)
        assertTrue(ReplaySceneViewport.fromEditor(427, 0, 1280, 719, 3).isEmpty)
    }
}
