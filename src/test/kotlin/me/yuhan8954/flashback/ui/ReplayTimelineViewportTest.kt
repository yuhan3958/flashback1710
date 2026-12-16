package me.yuhan8954.flashback.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ReplayTimelineViewportTest {
    @Test
    fun resizingKeepsZoomAndStartWhenTheVisibleRangeStillFits() {
        val viewport = ReplayTimelineViewport()
        viewport.fit(100_000_000_000L, 1000)
        viewport.zoom(400, 2.0)
        val start = viewport.visibleStartNanos
        val scale = viewport.nanosPerPixel

        viewport.resize(800)

        assertEquals(start, viewport.visibleStartNanos)
        assertEquals(scale, viewport.nanosPerPixel)
    }

    @Test
    fun resizingAFittedTimelineKeepsTheEntireReplayVisible() {
        val viewport = ReplayTimelineViewport()
        val duration = 100_000_000_000L
        viewport.fit(duration, 1000)

        viewport.resize(500)

        assertEquals(0L, viewport.xToTime(0))
        assertEquals(duration, viewport.xToTime(500))
    }

    @Test
    fun rulerTicksUseViewportScaleAndDuration() {
        val viewport = ReplayTimelineViewport()
        viewport.fit(1_000_000_000L, 100)
        val ticks = viewport.rulerTicks(72.0).toList()
        assertEquals(0L, ticks.first().timeNanos)
        assertTrue(ticks.first().major)
        assertEquals(0, ticks.first().x)
        assertEquals(1_000_000_000L, ticks.last().timeNanos)
        assertEquals(100, ticks.last().x)
    }

    @Test
    fun zoomKeepsCursorTimeAndPanClamps() {
        val viewport = ReplayTimelineViewport()
        viewport.fit(100_000_000_000L, 1000)
        val before = viewport.xToTime(400)
        viewport.zoom(400, 2.0)
        assertTrue(kotlin.math.abs(before - viewport.xToTime(400)) < 100_000_000L)
        viewport.pan(100_000)
        assertEquals(0.0, viewport.visibleStartNanos)
        viewport.pan(-100_000)
        assertTrue(viewport.xToTime(1000) <= 100_000_000_000L)
    }
}
