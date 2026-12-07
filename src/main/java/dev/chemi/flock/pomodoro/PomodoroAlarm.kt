package dev.chemi.flock.pomodoro

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.util.Log
import dev.chemi.flock.decode
import dev.chemi.flock.flockPrefs

/**
 * Sets the Pomodoro's alarm at the end of the phase running now, or cancels it when none runs.
 *
 * It reads the stored state and writes nothing, so any trigger may call it any number of times:
 * start, every write of the Pomodoro, and the alarm itself, which schedules the next phase when
 * phases chain. The alarm is on the wall clock, the same clock the Pomodoro's times are on.
 */
fun reconcilePomodoro(context: Context) {
    val state = readPomodoro(context)
    val alarms = context.getSystemService(AlarmManager::class.java)
    val chime = chimeIntent(context)
    val timer = state.settle(System.currentTimeMillis())
    when {
        timer !is Timer.Running -> alarms.cancel(chime)

        // Without the exact alarm permission (the user can revoke it on Android 12), an inexact one.
        alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP,
            timer.endsAt,
            chime,
        )

        else -> alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endsAt, chime)
    }
}

/**
 * The Pomodoro's alarm: chimes when a phase has just ended and the chime is on, then sets the alarm
 * for the next phase. An alarm that comes more than [CHIME_WINDOW_MS] late, or after the user paused
 * or skipped, stays silent.
 */
class PomodoroReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val state = readPomodoro(context)
        val now = System.currentTimeMillis()
        val end = state.phaseEndBetween(now - CHIME_WINDOW_MS, now)
        if (state.config.sound && end != null) {
            Log.i(TAG, "chime wall=$now end=$end")
            val pending = goAsync()
            val tone = ToneGenerator(AudioManager.STREAM_ALARM, 80)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 600)
            Handler(Looper.getMainLooper()).postDelayed({
                tone.release()
                pending.finish()
            }, 700)
        }
        reconcilePomodoro(context)
    }
}

private fun readPomodoro(context: Context): PomodoroState =
    decode(flockPrefs(context).getString(PomodoroScreen.key, null), PomodoroState.serializer(), PomodoroState())

private fun chimeIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
    context,
    0,
    Intent(context, PomodoroReceiver::class.java),
    PendingIntent.FLAG_IMMUTABLE,
)

private const val CHIME_WINDOW_MS = 5_000L
private const val TAG = "flock.pomodoro"
