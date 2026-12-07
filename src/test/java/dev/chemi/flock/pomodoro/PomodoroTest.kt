package dev.chemi.flock.pomodoro

import dev.chemi.flock.encode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PomodoroTest {

    private val config = PomodoroConfig(focusMinutes = 25, shortBreakMinutes = 5, longBreakMinutes = 15, rounds = 2)
    private val min = 60_000L

    @Test
    fun `starting runs the full focus length, and pausing keeps what is left`() {
        val running = PomodoroState(config).toggle(now = 0)
        assertEquals(25 * min, running.remainingMs(0))
        val paused = running.toggle(now = 10 * min)
        assertEquals(15 * min, paused.remainingMs(now = 99 * min))
        assertEquals(15 * min, paused.toggle(now = 100 * min).remainingMs(100 * min))
    }

    @Test
    fun `a finished phase waits at the next one without auto start`() {
        val running = PomodoroState(config).toggle(now = 0)
        assertEquals(Timer.Ready(Phase.SHORT_BREAK, done = 1), running.settle(now = 30 * min))
    }

    @Test
    fun `with auto start phases chain while nobody looks, with a long break after the last round`() {
        val running = PomodoroState(config.copy(autoStart = true)).toggle(now = 0)
        // 25 focus + 5 break + 25 focus = 55 min, then the long break.
        assertEquals(Timer.Running(Phase.LONG_BREAK, done = 2, endsAt = 70 * min), running.settle(now = 60 * min))
        // After the long break the count starts over.
        assertEquals(Timer.Running(Phase.FOCUS, done = 0, endsAt = 95 * min), running.settle(now = 71 * min))
    }

    @Test
    fun `skip ends the phase and reset goes back to the first focus`() {
        val skipped = PomodoroState(config).toggle(now = 0).skip(now = min)
        assertEquals(Timer.Ready(Phase.SHORT_BREAK, done = 1), skipped.timer)
        assertEquals(Timer.Ready(), skipped.reset().timer)
    }

    @Test
    fun `a running timer survives a save and load`() {
        val state = PomodoroState(config).toggle(now = 1234)
        assertEquals(
            state,
            Json.decodeFromString(PomodoroState.serializer(), encode(state, PomodoroState.serializer())),
        )
    }

    @Test
    fun `next moves focus to a break and counts it, and breaks back to focus`() {
        assertEquals(Phase.SHORT_BREAK to 1, next(Phase.FOCUS, done = 0, rounds = 2))
        assertEquals(Phase.LONG_BREAK to 2, next(Phase.FOCUS, done = 1, rounds = 2))
        // The long break comes whenever the count reaches a multiple of the rounds.
        assertEquals(Phase.LONG_BREAK to 4, next(Phase.FOCUS, done = 3, rounds = 2))
        assertEquals(Phase.FOCUS to 1, next(Phase.SHORT_BREAK, done = 1, rounds = 2))
        assertEquals(Phase.FOCUS to 0, next(Phase.LONG_BREAK, done = 2, rounds = 2))
        assertEquals(Phase.LONG_BREAK to 1, next(Phase.FOCUS, done = 0, rounds = 1))
    }

    @Test
    fun `settle leaves a ready or paused timer alone, however late`() {
        val ready = PomodoroState(config, Timer.Ready(Phase.SHORT_BREAK, done = 1))
        assertEquals(ready.timer, ready.settle(now = 1_000 * min))
        val paused = PomodoroState(config, Timer.Paused(Phase.FOCUS, done = 0, remainingMs = 3 * min))
        assertEquals(paused.timer, paused.settle(now = 1_000 * min))
    }

    @Test
    fun `a running phase ends exactly at its end time`() {
        val running = PomodoroState(config).toggle(now = 0)
        assertEquals(running.timer, running.settle(now = 25 * min - 1))
        assertEquals(Timer.Ready(Phase.SHORT_BREAK, done = 1), running.settle(now = 25 * min))
    }

    @Test
    fun `without auto start only one phase passes, however long nobody looks`() {
        val running = PomodoroState(config).toggle(now = 0)
        assertEquals(Timer.Ready(Phase.SHORT_BREAK, done = 1), running.settle(now = 1_000 * min))
    }

    @Test
    fun `with auto start the next phase starts from the previous end, not from now`() {
        val running = PomodoroState(config.copy(autoStart = true)).toggle(now = 0)
        assertEquals(Timer.Running(Phase.SHORT_BREAK, done = 1, endsAt = 30 * min), running.settle(now = 26 * min))
        assertEquals(Timer.Running(Phase.FOCUS, done = 1, endsAt = 55 * min), running.settle(now = 30 * min))
    }

    @Test
    fun `toggle starts, pauses and resumes the current phase`() {
        val ready = PomodoroState(config, Timer.Ready(Phase.SHORT_BREAK, done = 1))
        val running = ready.toggle(now = 7 * min)
        assertEquals(Timer.Running(Phase.SHORT_BREAK, done = 1, endsAt = 12 * min), running.timer)
        val paused = running.toggle(now = 8 * min)
        assertEquals(Timer.Paused(Phase.SHORT_BREAK, done = 1, remainingMs = 4 * min), paused.timer)
        assertEquals(Timer.Running(Phase.SHORT_BREAK, done = 1, endsAt = 24 * min), paused.toggle(now = 20 * min).timer)
    }

    @Test
    fun `toggle after a phase ended unseen starts the next phase`() {
        val running = PomodoroState(config).toggle(now = 0)
        assertEquals(
            Timer.Running(Phase.SHORT_BREAK, done = 1, endsAt = 35 * min),
            running.toggle(now = 30 * min).timer,
        )
    }

    @Test
    fun `skip moves on from any timer, ready and paused included`() {
        val ready = PomodoroState(config, Timer.Ready(Phase.SHORT_BREAK, done = 1))
        assertEquals(Timer.Ready(Phase.FOCUS, done = 1), ready.skip(now = 0).timer)
        val paused = PomodoroState(config, Timer.Paused(Phase.FOCUS, done = 1, remainingMs = min))
        assertEquals(Timer.Ready(Phase.LONG_BREAK, done = 2), paused.skip(now = 0).timer)
    }

    @Test
    fun `skip after a phase ended unseen skips the phase that was waiting`() {
        val running = PomodoroState(config).toggle(now = 0)
        assertEquals(Timer.Ready(Phase.FOCUS, done = 1), running.skip(now = 30 * min).timer)
    }

    @Test
    fun `reset keeps the settings`() {
        val tuned = config.copy(focusMinutes = 50, autoStart = true)
        val running = PomodoroState(tuned).toggle(now = 0)
        assertEquals(PomodoroState(tuned), running.reset())
    }

    @Test
    fun `remaining time is the full length when ready, what is left otherwise`() {
        assertEquals(5 * min, PomodoroState(config, Timer.Ready(Phase.SHORT_BREAK, done = 1)).remainingMs(now = 0))
        assertEquals(
            3 * min,
            PomodoroState(config, Timer.Paused(Phase.FOCUS, done = 0, remainingMs = 3 * min)).remainingMs(0),
        )
        val running = PomodoroState(config).toggle(now = 0)
        assertEquals(min, running.remainingMs(now = 24 * min))
        // Ended unseen: the full length of the break that waits.
        assertEquals(5 * min, running.remainingMs(now = 30 * min))
        val chained = PomodoroState(config.copy(autoStart = true)).toggle(now = 0)
        assertEquals(2 * min, chained.remainingMs(now = 28 * min))
    }

    @Test
    fun `a phase end counts when it lies after the start of the window and up to its end`() {
        val running = PomodoroState(config).toggle(now = 0)
        val end = 25 * min
        assertEquals(end, running.phaseEndBetween(from = end - 5_000, to = end + 1_000))
        assertEquals(end, running.phaseEndBetween(from = end - 1, to = end))
        assertNull(running.phaseEndBetween(from = end, to = end + 5_000))
        assertNull(running.phaseEndBetween(from = end - 5_000, to = end - 1))
        assertNull(running.phaseEndBetween(from = end + min, to = end + 2 * min))
    }

    @Test
    fun `no phase ends while the timer is ready or paused`() {
        val ready = PomodoroState(config, Timer.Ready(Phase.SHORT_BREAK, done = 1))
        assertNull(ready.phaseEndBetween(from = 0, to = 1_000 * min))
        val paused = PomodoroState(config, Timer.Paused(Phase.FOCUS, done = 0, remainingMs = 3 * min))
        assertNull(paused.phaseEndBetween(from = 0, to = 1_000 * min))
    }

    @Test
    fun `with auto start the ends of later phases count too`() {
        val running = PomodoroState(config.copy(autoStart = true)).toggle(now = 0)
        // Focus ends at 25, the short break at 30, the second focus at 55.
        assertEquals(30 * min, running.phaseEndBetween(from = 30 * min - 5_000, to = 30 * min))
        assertEquals(55 * min, running.phaseEndBetween(from = 55 * min - 5_000, to = 55 * min))
        assertNull(running.phaseEndBetween(from = 31 * min, to = 54 * min))
    }

    @Test
    fun `a new length applies from the next phase`() {
        val running = PomodoroState(config.copy(autoStart = true)).toggle(now = 0)
        // In the short break (25 to 30): it keeps its end, and the next focus runs 50 minutes.
        val changed = running.withConfig(running.config.copy(focusMinutes = 50), now = 27 * min)
        assertEquals(Timer.Running(Phase.FOCUS, done = 1, endsAt = 80 * min), changed.settle(now = 30 * min))
    }
}
