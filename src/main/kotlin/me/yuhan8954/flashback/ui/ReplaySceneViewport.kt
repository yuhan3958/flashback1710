package me.yuhan8954.flashback.ui

data class ReplaySceneViewport(val y: Int, val width: Int, val height: Int) {
    val isEmpty: Boolean get() = width == 0 || height == 0
    val aspectRatio: Float get() = width.toFloat() / height

    companion object {
        internal fun fromEditor(
            width: Int,
            height: Int,
            displayWidth: Int,
            displayHeight: Int,
            scale: Int,
        ): ReplaySceneViewport {
            val top = (ReplayEditorLayout.TOOLBAR_HEIGHT * scale).coerceAtMost(displayHeight)
            val bottom = (top + height * scale).coerceAtMost(displayHeight)
            return ReplaySceneViewport(displayHeight - bottom, (width * scale).coerceAtMost(displayWidth), bottom - top)
        }
    }
}
