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
}
