package dev.chemi.flock.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleTest {

    private val tea = ColorMoment(10 * 60, 0xFF00FF00, "Morning tea")
    private val lunch = ColorMoment(12 * 60, 0xFFFFFF00, "Lunch")
    private val home = ColorMoment(18 * 60, 0xFFFF0000, "End of work")
    private val day = ClockSettings(moments = listOf(tea, lunch, home))

    @Test
    fun `no moment is active before the first one`() {
        assertNull(activeMoment(day, 0))
        assertNull(activeMoment(day, 9 * 60 + 59))
    }

    @Test
    fun `a moment is active from its exact minute`() {
        assertEquals(tea, activeMoment(day, 10 * 60))
        assertEquals(lunch, activeMoment(day, 12 * 60))
    }

    @Test
    fun `between moments the earlier one stays active`() {
        assertEquals(tea, activeMoment(day, 11 * 60 + 59))
        assertEquals(lunch, activeMoment(day, 15 * 60))
    }

    @Test
    fun `the last moment stays active until midnight`() {
        assertEquals(home, activeMoment(day, 23 * 60 + 59))
    }

    @Test
    fun `with no moments nothing is ever active`() {
        val empty = ClockSettings(moments = emptyList())
        assertNull(activeMoment(empty, 0))
        assertNull(activeMoment(empty, 12 * 60))
    }

    @Test
    fun `before the slot it counts down to the start`() {
        assertEquals(WorkProgress(WorkPhase.BEFORE, 0f, 65), workProgress(9 * 60, 18 * 60, 7 * 3600 + 55 * 60))
        assertEquals(WorkProgress(WorkPhase.BEFORE, 0f, 1), workProgress(9 * 60, 18 * 60, 9 * 3600 - 1))
    }

    @Test
    fun `the slot starts on its exact minute`() {
        assertEquals(WorkProgress(WorkPhase.DURING, 0f, 540), workProgress(9 * 60, 18 * 60, 9 * 3600))
    }

    @Test
    fun `during the slot it fills and counts down to the end`() {
        assertEquals(WorkProgress(WorkPhase.DURING, 0.5f, 270), workProgress(9 * 60, 18 * 60, 13 * 3600 + 30 * 60))
        assertEquals(WorkProgress(WorkPhase.DURING, 1f / 3f, 6 * 60), workProgress(9 * 60, 18 * 60, 12 * 3600))
    }

    @Test
    fun `the last second of the slot still shows a minute left`() {
        val progress = workProgress(9 * 60, 18 * 60, 18 * 3600 - 1)
        assertEquals(WorkPhase.DURING, progress.phase)
        assertEquals(1, progress.remainingMinutes)
    }

    @Test
    fun `the slot is done from its end minute`() {
        assertEquals(WorkProgress(WorkPhase.AFTER, 1f, 0), workProgress(9 * 60, 18 * 60, 18 * 3600))
        assertEquals(WorkProgress(WorkPhase.AFTER, 1f, 0), workProgress(9 * 60, 18 * 60, 24 * 3600 - 1))
    }

    @Test
    fun `work text reads naturally in each phase`() {
        assertEquals("3 h 20 min left", workText(WorkProgress(WorkPhase.DURING, 0.6f, 200)))
        assertEquals("1 h left", workText(WorkProgress(WorkPhase.DURING, 0.9f, 60)))
        assertEquals("45 min left", workText(WorkProgress(WorkPhase.DURING, 0.9f, 45)))
        assertEquals("Starts in 1 h 5 min", workText(WorkProgress(WorkPhase.BEFORE, 0f, 65)))
        assertEquals("Done for today", workText(WorkProgress(WorkPhase.AFTER, 1f, 0)))
    }
}
