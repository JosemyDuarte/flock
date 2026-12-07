package dev.chemi.flock.timer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.chemi.flock.pomodoro.reconcilePomodoro

/**
 * The timer's way in from outside the app: its alarm, the buttons on its notifications, and the
 * system events that clear alarms or move clocks (boot, app update, clock set, exact alarm
 * permission). A button stores its change, which reconciles; anything else reconciles directly,
 * the Pomodoro's alarm included.
 */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_ADD_MINUTE -> changeTimer(context) { addMinute(it) }

            ACTION_CANCEL -> changeTimer(context) { reset() }

            ACTION_DISMISS -> changeTimer(context) { dismiss(it) }

            else -> {
                reconcile(context)
                reconcilePomodoro(context)
            }
        }
    }
}
