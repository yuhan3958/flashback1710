package me.yuhan8954.flashback.ui

import com.cleanroommc.modularui.api.UpOrDown
import com.cleanroommc.modularui.api.widget.Interactable
import com.cleanroommc.modularui.drawable.Stencil
import com.cleanroommc.modularui.screen.viewport.ModularGuiContext
import com.cleanroommc.modularui.widget.ScrollWidget
import com.cleanroommc.modularui.widget.scroll.HorizontalScrollData
import com.cleanroommc.modularui.widget.scroll.VerticalScrollData

internal class ReplayOverflowPane(
    horizontal: Boolean = false,
    vertical: Boolean = false,
    private val preferParentVerticalScroll: () -> Boolean = { false },
) : ScrollWidget<ReplayOverflowPane>() {
    init {
        if (horizontal) scrollArea.setScrollDataX(HorizontalScrollData(false, SCROLLBAR_SIZE))
        if (vertical) scrollArea.setScrollDataY(VerticalScrollData(false, SCROLLBAR_SIZE))
        showScrollShadows(false)
    }

    val hasOverflow: Boolean
        get() = scrollArea.isScrollBarXActive || scrollArea.isScrollBarYActive

    fun fit(viewWidth: Int, viewHeight: Int, contentWidth: Int, contentHeight: Int) {
        width(viewWidth).height(viewHeight)
        scrollArea.scrollX?.scrollSize = contentWidth
        scrollArea.scrollY?.scrollSize = contentHeight
        setEnabled(viewWidth > 0 && viewHeight > 0)
    }

    override fun onResized() {
        super.onResized()
        scrollArea.scrollX?.clamp(scrollArea)
        scrollArea.scrollY?.clamp(scrollArea)
    }

    override fun onMouseScroll(scrollDirection: UpOrDown, amount: Int): Boolean {
        if (preferParentVerticalScroll() && !Interactable.hasShiftDown()) return false
        return super.onMouseScroll(scrollDirection, amount)
    }

    override fun postDraw(context: ModularGuiContext, transformed: Boolean) {
        if (!transformed && (area.width < SCROLLBAR_SIZE || area.height < SCROLLBAR_SIZE)) {
            Stencil.remove()
        } else {
            super.postDraw(context, transformed)
        }
    }

    companion object {
        const val SCROLLBAR_SIZE = 4
    }
}
