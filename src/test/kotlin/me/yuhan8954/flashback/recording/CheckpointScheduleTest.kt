package me.yuhan8954.flashback.recording

import me.yuhan8954.flashback.recording.CheckpointSchedule.Kind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CheckpointScheduleTest {
    private val second = 1_000_000_000L

    @Test
    fun fullReplacesCoincidentDeltaOnlyAfterSuccessfulWrite() {
        val schedule = CheckpointSchedule(30, 300)
        assertNull(schedule.due(30 * second - 1))
        assertEquals(Kind.DELTA, schedule.due(30 * second))
        schedule.written(Kind.DELTA, 30 * second)
        assertEquals(Kind.FULL, schedule.due(300 * second))
        assertEquals(Kind.FULL, schedule.due(300 * second + 1))
        schedule.written(Kind.FULL, 300 * second + 1)
        assertNull(schedule.due(330 * second - 1))
        assertEquals(Kind.DELTA, schedule.due(330 * second))
    }

    @Test
    fun delayedTickSkipsMissedPeriodsWithoutMovingTheGrid() {
        val schedule = CheckpointSchedule(10, 25)
        assertEquals(Kind.FULL, schedule.due(27 * second))
        schedule.written(Kind.FULL, 27 * second)
        assertNull(schedule.due(29 * second))
        assertEquals(Kind.DELTA, schedule.due(30 * second))
        schedule.written(Kind.DELTA, 44 * second)
        assertNull(schedule.due(49 * second))
        assertEquals(Kind.FULL, schedule.due(50 * second))
    }

    @Test
    fun intervalsCanBeDisabledIndependently() {
        assertNull(CheckpointSchedule(0, 0).due(3600 * second))
        assertEquals(Kind.FULL, CheckpointSchedule(0, 10).due(10 * second))
        assertEquals(Kind.DELTA, CheckpointSchedule(10, 0).due(10 * second))
    }
}
