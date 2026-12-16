package me.yuhan8954.flashback.ui

import kotlin.test.Test
import kotlin.test.assertEquals

class ReplayMainPanelTest {
    @Test
    fun createsEditorPanelDuringScreenConstruction() {
        val screen = ReplayMainPanel(ReplayEditorLayout())

        assertEquals(ReplayMainPanel.PANEL_NAME, screen.mainPanel.name)
    }
}
