package dev.chemi.flock.timer

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * Rings: loops the alarm sound and vibrates while the timer is ringing, as a foreground service so
 * it keeps going with the app closed. [reconcile] starts and stops it. At the end of the ring
 * window it asks [reconcile] again, which stops it and posts the missed notification.
 *
 * Starting it again while it rings only refreshes the end of the window. Started when the timer is
 * not ringing, it stops at once.
 */
class RingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val windowEnded = Runnable { reconcile(this) }
    private var ringtone: Ringtone? = null
    private var vibrator: Vibrator? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val now = Moment.now(this)
        val state = readTimer(this)
        val view = state.at(now)
        val overMs = (view as? TimerView.Ringing)?.overMs ?: 0
        // A service started with startForegroundService must go foreground even to stop at once.
        val notification = ringingNotification(this, now.wall - overMs)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(RINGING_NOTIFICATION, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
        } else {
            startForeground(RINGING_NOTIFICATION, notification)
        }
        if (view !is TimerView.Ringing) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (vibrator == null) Log.i("flock.timer", "ring start wall=${now.wall} end=${now.wall - overMs}")
        ring()
        handler.removeCallbacks(windowEnded)
        handler.postDelayed(windowEnded, state.config.ringMs - overMs)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(windowEnded)
        ringtone?.stop()
        vibrator?.cancel()
        super.onDestroy()
    }

    private fun ring() {
        if (vibrator != null) return
        ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))?.apply {
            audioAttributes = ALARM_AUDIO
            isLooping = true
            play()
        }
        vibrator = getSystemService(VibratorManager::class.java).defaultVibrator.apply {
            val pattern = VibrationEffect.createWaveform(VIBRATION_MS, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrate(pattern, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
            } else {
                @Suppress("DEPRECATION")
                vibrate(pattern, ALARM_AUDIO)
            }
        }
    }
}

private val ALARM_AUDIO = AudioAttributes.Builder()
    .setUsage(AudioAttributes.USAGE_ALARM)
    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
    .build()
private val VIBRATION_MS = longArrayOf(0, 600, 600)
