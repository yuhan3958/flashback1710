package me.yuhan8954.flashback.ui

import com.cleanroommc.modularui.api.drawable.IKey
import com.cleanroommc.modularui.utils.Alignment
import com.cleanroommc.modularui.widget.ParentWidget
import com.cleanroommc.modularui.widgets.ButtonWidget
import me.yuhan8954.flashback.ReplayLang
import me.yuhan8954.flashback.editor.ReplayEditorController
import me.yuhan8954.flashback.replay.ReplayPlayer
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.SPLITTER_SIZE
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.TIMELINE_BOTTOM
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.TIMELINE_CONTENT_TOP
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.TIMELINE_GRAPH_CONTENT_WIDTH
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.TIMELINE_SIDE_MARGIN
import me.yuhan8954.flashback.ui.ReplayEditorLayout.Companion.TRACK_LIST_CONTENT_WIDTH

class ReplayControlBar internal constructor(
    onTrackResize: (Int) -> Unit,
    hasVerticalOverflow: () -> Boolean,
) : ParentWidget<ReplayControlBar>() {
    private val trackList = ReplayTrackList().left(0).top(0)
    private val trackViewport = ReplayOverflowPane(horizontal = true, preferParentVerticalScroll = hasVerticalOverflow)
        .left(TIMELINE_SIDE_MARGIN).top(TIMELINE_CONTENT_TOP).child(trackList)
    private val timelineViewport = ReplayOverflowPane(horizontal = true, preferParentVerticalScroll = hasVerticalOverflow).top(TIMELINE_CONTENT_TOP)
    private val timeline = ReplayTimelineWidget { timelineViewport.hasOverflow || hasVerticalOverflow() }.left(0).top(0)
    internal val trackSplitter = ReplaySplitter(vertical = true) { x ->
        onTrackResize(x - area.x - TIMELINE_SIDE_MARGIN)
    }.top(TIMELINE_CONTENT_TOP).bottom(TIMELINE_BOTTOM).width(SPLITTER_SIZE)

    init {
        background(
            ReplayUiStyle.panelBackground(),
            ReplayUiStyle.panelBorder(),
        )

        child(
            ReplayTextWidget(
                ReplayLang.key("ui.transport"),
            ).left(8)
                .top(7)
                .color(
                    ReplayUiStyle.TEXT_COLOR,
                ),
        )

        child(
            transportButton(
                "X",
                70,
            ) {
                ReplayPlayer.stop()
            },
        )

        child(
            transportButton(
                "|<",
                92,
            ) {
                ReplayUiController.skipBackward()
            },
        )

        child(
            transportButton(
                "<<",
                114,
            ) {
                ReplayUiController.decreaseSpeed()
            },
        )

        child(
            transportButton(
                label = null,
                left = 136,
                dynamicLabel = {
                    if (ReplayPlayer.paused) {
                        ">"
                    } else {
                        "||"
                    }
                },
            ) {
                ReplayPlayer.togglePause()
            },
        )

        child(
            transportButton(
                ">>",
                158,
            ) {
                ReplayUiController.increaseSpeed()
            },
        )

        child(
            transportButton(
                ">|",
                180,
            ) {
                ReplayUiController.skipForward()
            },
        )
        child(
            ReplayButtonWidget().right(8).top(4).size(72, 18)
                .background(ReplayUiStyle.buttonBackground())
                .overlay(
                    IKey.dynamic {
                        ReplayLang.text("ui.add_track", ReplayLang.text("track.${ReplayEditorController.activeTrackId}"))
                    },
                )
                .onMousePressed { it == 0 && ReplayEditorController.addKeyframeToActiveTrack() },
        )

        child(
            ReplayTextWidget(
                IKey.dynamic {
                    ReplayTimeFormatter.format(ReplayPlayer.currentTimeNanos)
                },
            ).left(8)
                .top(27)
                .width(160)
                .height(10)
                .color(
                    ReplayUiStyle.MUTED_TEXT_COLOR,
                ),
        )

        child(
            ReplayTextWidget(
                IKey.dynamic {
                    "${ReplayTimeFormatter.formatSpeed(ReplayPlayer.speed)} x " +
                        "${ReplayTimeFormatter.formatSpeed(ReplayPlayer.automationSpeed)} = " +
                        ReplayTimeFormatter.formatSpeed(ReplayPlayer.effectiveSpeed)
                },
            ).right(8)
                .top(27)
                .width(130)
                .height(10)
                .textAlign(
                    Alignment.CenterRight,
                )
                .color(
                    ReplayUiStyle.TEXT_COLOR,
                ),
        )

        child(trackViewport)
        child(timelineViewport.child(timeline))
        child(trackSplitter)
    }

    internal fun resizeTracks(trackWidth: Int, graphWidth: Int, height: Int) {
        val viewHeight = (height - TIMELINE_CONTENT_TOP - TIMELINE_BOTTOM).coerceAtLeast(0)
        val trackContentWidth = maxOf(trackWidth, TRACK_LIST_CONTENT_WIDTH)
        val graphContentWidth = maxOf(graphWidth, TIMELINE_GRAPH_CONTENT_WIDTH)
        val horizontalOverflow = trackContentWidth > trackWidth || graphContentWidth > graphWidth
        val scrollbarHeight = if (horizontalOverflow) ReplayOverflowPane.SCROLLBAR_SIZE else 0
        val contentHeight = (viewHeight - scrollbarHeight).coerceAtLeast(0)

        trackList.width(trackContentWidth).height(contentHeight)
        trackViewport.fit(trackWidth, viewHeight, trackContentWidth, contentHeight)
        timeline.width(graphContentWidth).height(contentHeight)
        timelineViewport.left(TIMELINE_SIDE_MARGIN + trackWidth + SPLITTER_SIZE)
        timelineViewport.fit(graphWidth, viewHeight, graphContentWidth, contentHeight)
        trackSplitter.left(TIMELINE_SIDE_MARGIN + trackWidth)
    }

    private fun transportButton(
        label: String?,
        left: Int,
        dynamicLabel: (() -> String)? = null,
        action: () -> Unit,
    ): ButtonWidget<*> = ReplayButtonWidget()
        .left(left)
        .top(4)
        .size(18, 18)
        .background(
            ReplayUiStyle.buttonBackground(),
        )
        .overlay(
            if (dynamicLabel == null) {
                IKey.str(
                    requireNotNull(label),
                )
            } else {
                IKey.dynamic(
                    dynamicLabel,
                )
            },
        ).onMousePressed {
            if (it != 0) {
                false
            } else {
                action()
                true
            }
        }

    private fun speedPrefix(): String = when {
        ReplayPlayer.speed < 0.0 ->
            "\u00A76"

        ReplayPlayer.speed > 1.0 ->
            "\u00A7a"

        else ->
            "\u00A7f"
    }
}
