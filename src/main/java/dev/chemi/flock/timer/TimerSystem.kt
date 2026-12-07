package dev.chemi.flock.timer

import android.app.AlarmManager
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import androidx.core.content.edit
import dev.chemi.flock.MainActivity
import dev.chemi.flock.R
import dev.chemi.flock.decode
import dev.chemi.flock.encode
import dev.chemi.flock.flockPrefs
import java.util.Date

/** Both clocks now, with the boot they belong to. */
fun Moment.Companion.now(context: Context): Moment = Moment(
    elapsed = SystemClock.elapsedRealtime(),
    wall = System.currentTimeMillis(),
    boot = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0),
)

/** The timer as stored by the screen, the receiver or [reconcile]. */
fun readTimer(context: Context): TimerState =
    decode(flockPrefs(context).getString(TimerScreen.key, null), TimerState.serializer(), TimerState())

/** Stores [change] of the timer at the current moment. The write triggers [reconcile]. */
fun changeTimer(context: Context, change: TimerState.(Moment) -> TimerState) {
    writeTimer(context, readTimer(context).change(Moment.now(context)))
}

/**
 * Makes the alarm, the notifications and the ringing match the stored timer at this moment, and
 * re-anchors a running timer after a reboot or a wall clock change ([rebase]).
 *
 * It reads everything it needs and keeps nothing, so it is safe to call any number of times, from
 * anywhere on the main thread: on start, after every write of the timer, from the alarm and from
 * system broadcasts. Its own write of a rebased timer calls it again, and that call changes nothing.
 */
fun reconcile(context: Context) {
    val now = Moment.now(context)
    val stored = readTimer(context)
    val state = stored.rebase(now)
    if (state !== stored) writeTimer(context, state)

    val notifications = context.getSystemService(NotificationManager::class.java)
    when (val view = state.at(now)) {
        is TimerView.Running -> {
            val end = now + view.remainingMs
            scheduleAlarm(context, end)
            notifications.notify(TIMER_NOTIFICATION, runningNotification(context, end.wall))
            stopRinging(context)
        }

        is TimerView.Ringing -> {
            cancelAlarm(context)
            notifications.cancel(TIMER_NOTIFICATION)
            try {
                context.startForegroundService(Intent(context, RingService::class.java))
            } catch (e: ForegroundServiceStartNotAllowedException) {
                // Only the alarm, boot and notification taps may start it from the background; at
                // least show the timer ended.
                notifications.notify(RINGING_NOTIFICATION, ringingNotification(context, now.wall - view.overMs))
            }
        }

        is TimerView.Missed -> {
            cancelAlarm(context)
            stopRinging(context)
            notifications.notify(TIMER_NOTIFICATION, missedNotification(context, now.wall - view.overMs))
        }

        TimerView.Reset, is TimerView.Paused -> {
            cancelAlarm(context)
            stopRinging(context)
            notifications.cancel(TIMER_NOTIFICATION)
        }
    }
}

/**
 * Wakes [TimerReceiver] at [end], by elapsed time so setting the clock cannot move it. The one place
 * that picks the kind of alarm; docs/decisions.md says why this one and not setAlarmClock. Without
 * the exact alarm permission (the user can revoke it on Android 12) it falls back to an inexact alarm.
 */
private fun scheduleAlarm(context: Context, end: Moment) {
    val alarms = context.getSystemService(AlarmManager::class.java)
    val fire = timerAction(context, ACTION_ALARM)
    if (alarms.canScheduleExactAlarms()) {
        alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end.elapsed, fire)
    } else {
        alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, end.elapsed, fire)
    }
}

private fun cancelAlarm(context: Context) {
    context.getSystemService(AlarmManager::class.java).cancel(timerAction(context, ACTION_ALARM))
}

private fun stopRinging(context: Context) {
    context.stopService(Intent(context, RingService::class.java))
    context.getSystemService(NotificationManager::class.java).cancel(RINGING_NOTIFICATION)
}

private fun writeTimer(context: Context, state: TimerState) {
    flockPrefs(context).edit { putString(TimerScreen.key, encode(state, TimerState.serializer())) }
}

/** The timer's two channels: a quiet one for the countdown and misses, a loud one for the end. */
fun createTimerChannels(context: Context) {
    val running = NotificationChannel(TIMER_CHANNEL, "Timer", NotificationManager.IMPORTANCE_LOW).apply {
        description = "The running countdown, and timers that rang unanswered"
    }
    // The ring service plays the alarm sound and vibrates itself, so the channel stays silent.
    val ringing = NotificationChannel(RINGING_CHANNEL, "Timer ringing", NotificationManager.IMPORTANCE_HIGH).apply {
        description = "A timer that is ringing"
        setSound(null, null)
        enableVibration(false)
        lockscreenVisibility = Notification.VISIBILITY_PUBLIC
    }
    context.getSystemService(NotificationManager::class.java).createNotificationChannels(listOf(running, ringing))
}

/** The ring service's notification: the time over since [endWall], with Dismiss and +1 min. */
fun ringingNotification(context: Context, endWall: Long): Notification = Notification.Builder(context, RINGING_CHANNEL)
    .setSmallIcon(R.drawable.ic_timer)
    .setContentTitle("Time's up")
    .setContentText("Ended at ${clockTime(context, endWall)}")
    .setCategory(Notification.CATEGORY_ALARM)
    .setVisibility(Notification.VISIBILITY_PUBLIC)
    .setWhen(endWall)
    .setUsesChronometer(true)
    .setOngoing(true)
    .setOnlyAlertOnce(true)
    .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
    .setContentIntent(openTimer(context))
    .setDeleteIntent(timerAction(context, ACTION_DISMISS))
    .addAction(action(context, "Dismiss", ACTION_DISMISS))
    .addAction(action(context, "+1 min", ACTION_ADD_MINUTE))
    .build()

private fun runningNotification(context: Context, endWall: Long): Notification =
    Notification.Builder(context, TIMER_CHANNEL)
        .setSmallIcon(R.drawable.ic_timer)
        .setContentTitle("Timer")
        .setContentText("Ends at ${clockTime(context, endWall)}")
        .setWhen(endWall)
        .setUsesChronometer(true)
        .setChronometerCountDown(true)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openTimer(context))
        .addAction(action(context, "+1 min", ACTION_ADD_MINUTE))
        .addAction(action(context, "Cancel", ACTION_CANCEL))
        .build()

/** Stays until tapped through to the screen and dismissed there, or swiped away, which dismisses it. */
private fun missedNotification(context: Context, endWall: Long): Notification =
    Notification.Builder(context, TIMER_CHANNEL)
        .setSmallIcon(R.drawable.ic_timer)
        .setContentTitle("Timer ended at ${clockTime(context, endWall)}")
        .setContentText("It rang unanswered")
        .setWhen(endWall)
        .setShowWhen(true)
        .setOnlyAlertOnce(true)
        .setContentIntent(openTimer(context))
        .setDeleteIntent(timerAction(context, ACTION_DISMISS))
        .build()

private fun action(context: Context, title: String, action: String): Notification.Action =
    Notification.Action.Builder(null, title, timerAction(context, action)).build()

private fun timerAction(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
    context,
    0,
    Intent(context, TimerReceiver::class.java).setAction(action),
    PendingIntent.FLAG_IMMUTABLE,
)

/** Opens Flock on the timer screen. */
private fun openTimer(context: Context): PendingIntent = PendingIntent.getActivity(
    context,
    0,
    Intent(context, MainActivity::class.java)
        .putExtra(MainActivity.EXTRA_SCREEN, TimerScreen.id)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
)

private fun clockTime(context: Context, wall: Long): String = DateFormat.getTimeFormat(context).format(Date(wall))

const val ACTION_ALARM = "dev.chemi.flock.timer.ALARM"
const val ACTION_ADD_MINUTE = "dev.chemi.flock.timer.ADD_MINUTE"
const val ACTION_CANCEL = "dev.chemi.flock.timer.CANCEL"
const val ACTION_DISMISS = "dev.chemi.flock.timer.DISMISS"
const val RINGING_NOTIFICATION = 2
private const val TIMER_NOTIFICATION = 1
private const val TIMER_CHANNEL = "timer"
private const val RINGING_CHANNEL = "timer.ringing"
