package dev.chemi.flock

import android.app.Application
import android.content.SharedPreferences
import dev.chemi.flock.pomodoro.PomodoroScreen
import dev.chemi.flock.pomodoro.reconcilePomodoro
import dev.chemi.flock.timer.TimerScreen
import dev.chemi.flock.timer.createTimerChannels
import dev.chemi.flock.timer.reconcile

/**
 * Flock's process. On start it sets up the timer's notification channels and brings the timer's
 * alarm, notifications and ringing, and the Pomodoro's alarm, in line with what is stored, then does
 * so again after every change to either, whoever writes it. Boot and app updates start the process
 * through the timer's receiver, which sets both alarms again.
 */
class FlockApplication : Application() {

    // SharedPreferences holds its listeners weakly, so this field keeps it alive with the process.
    private val stateChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            TimerScreen.key -> reconcile(this)

            PomodoroScreen.key -> reconcilePomodoro(this)

            null -> {
                reconcile(this)
                reconcilePomodoro(this)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        createTimerChannels(this)
        flockPrefs(this).registerOnSharedPreferenceChangeListener(stateChanged)
        reconcile(this)
        reconcilePomodoro(this)
    }
}
