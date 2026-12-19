package dev.chemi.flock.mascot

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * The phone's motion, ambient light and proximity as [Felt], in the frame of the screen [context]
 * shows on. Sensors are registered only while the flow is collected; a sensor the phone lacks is
 * skipped. [context] must be tied to a display, as an Activity is.
 */
fun phoneFelt(context: Context): Flow<Felt> = callbackFlow {
    val sensors = context.getSystemService(SensorManager::class.java)
    val display = context.display
    val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val v = event.values
            val felt = when (event.sensor.type) {
                Sensor.TYPE_ACCELEROMETER -> screenForce(v[0], v[1], v[2], display.rotation)
                Sensor.TYPE_LIGHT -> Felt.Light(v[0])
                Sensor.TYPE_PROXIMITY -> Felt.Near(v[0] < event.sensor.maximumRange)
                else -> return
            }
            trySend(felt)
        }

        override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
    }
    for ((type, rate) in RATES) {
        sensors.getDefaultSensor(type)?.let { sensors.registerListener(listener, it, rate) }
    }
    awaitClose { sensors.unregisterListener(listener) }
}

private val RATES = listOf(
    Sensor.TYPE_ACCELEROMETER to SensorManager.SENSOR_DELAY_GAME,
    Sensor.TYPE_LIGHT to SensorManager.SENSOR_DELAY_NORMAL,
    Sensor.TYPE_PROXIMITY to SensorManager.SENSOR_DELAY_NORMAL,
)
