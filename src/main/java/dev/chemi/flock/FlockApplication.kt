package dev.chemi.flock

import android.app.Application
import android.content.SharedPreferences
import dev.chemi.flock.timer.TimerScreen
import dev.chemi.flock.timer.createTimerChannels
import dev.chemi.flock.timer.reconcile

/**
 * Flock's process. On start it sets up the timer's notification channels and brings its alarm,
 * notifications and ringing in line with the stored timer, then does so again after every change
 * to the timer, whoever writes it.
 */
class FlockApplication : Application() {

    // SharedPreferences holds its listeners weakly, so this field keeps it alive with the process.
    private val timerChanged = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == TimerScreen.key || key == null) reconcile(this)
    }

    override fun onCreate() {
        super.onCreate()
        createTimerChannels(this)
        flockPrefs(this).registerOnSharedPreferenceChangeListener(timerChanged)
        reconcile(this)
    }
}
