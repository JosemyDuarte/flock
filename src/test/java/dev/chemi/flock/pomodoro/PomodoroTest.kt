package dev.chemi.flock.pomodoro

import dev.chemi.flock.encode
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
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
}
