package dev.chemi.flock

import dev.chemi.flock.clock.ClockScreen
import dev.chemi.flock.mascot.MascotScreen
import dev.chemi.flock.planes.PlaneScreen
import dev.chemi.flock.pomodoro.PomodoroScreen
import dev.chemi.flock.timer.TimerScreen

/**
 * Every screen Flock ships, in the default order. A new screen goes at the end of this list; it
 * then shows after the user's existing order, and they can move or hide it in the app settings.
 */
val SCREENS: List<Screen<*>> = listOf(
    ClockScreen,
    PlaneScreen,
    PomodoroScreen,
    TimerScreen,
    MascotScreen,
)
