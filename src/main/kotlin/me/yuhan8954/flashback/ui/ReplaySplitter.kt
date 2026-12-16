package me.yuhan8954.flashback.ui

import com.cleanroommc.modularui.api.widget.Interactable
import com.cleanroommc.modularui.drawable.Rectangle
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext
import com.cleanroommc.modularui.theme.WidgetThemeEntry
import com.cleanroommc.modularui.widget.Widget

internal class ReplaySplitter(
    private val vertical: Boolean,
    private val moveTo: (Int) -> Unit,
) : Widget<ReplaySplitter>(), Interactable {
    private val background = Rectangle().color(ReplayUiStyle.BUTTON_COLOR)
    private val grip = Rectangle().color(ReplayUiStyle.RULER_COLOR)
    private val hoveredGrip = Rectangle().color(ReplayUiStyle.PLAYHEAD_COLOR)
    private var grabOffset = 0

    override fun onMousePressed(mouseButton: Int): Interactable.Result {
        if (mouseButton != 0) return Interactable.Result.IGNORE
        grabOffset = if (vertical) context.absMouseX - area.x else context.absMouseY - area.y
        return Interactable.Result.SUCCESS
    }

    override fun onMouseDrag(mouseButton: Int, timeSinceClick: Long) {
        if (mouseButton != 0) return
        val mouse = if (vertical) context.absMouseX else context.absMouseY
        moveTo(mouse - grabOffset)
    }

    override fun draw(context: ModularGuiContext, widgetTheme: WidgetThemeEntry<*>) {
        val width = area.width
        val height = area.height
        val theme = widgetTheme.theme
        background.draw(context, 0, 0, width, height, theme)

        val gripWidth = minOf(width, if (vertical) 2 else 24)
        val gripHeight = minOf(height, if (vertical) 24 else 2)
        val handle = if (isHovering()) hoveredGrip else grip
        handle.draw(context, (width - gripWidth) / 2, (height - gripHeight) / 2, gripWidth, gripHeight, theme)
    }
}
