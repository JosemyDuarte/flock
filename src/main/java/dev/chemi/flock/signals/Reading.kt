package dev.chemi.flock.signals

import java.time.Instant

/** A physical sensor whose readings feed [Signals], whatever source delivers them. */
enum class Sensor { Co2, Temperature }

/**
 * One observation from a source, already parsed and in Flock's units. [at] is the newest moment the
 * source vouched for the value.
 */
sealed interface Reading {
    val at: Instant
    val sensor: Sensor

    data class Co2(val ppm: Double, override val at: Instant) : Reading {
        override val sensor get() = Sensor.Co2
    }

    data class AirTemperature(val celsius: Double, override val at: Instant) : Reading {
        override val sensor get() = Sensor.Temperature
    }

    /** The source reached the sensor but has no usable value for it. */
    data class Unavailable(override val sensor: Sensor, override val at: Instant) : Reading
}

/** Whether the source can deliver readings at all, and since when. */
sealed interface Link {
    val since: Instant

    data class Up(override val since: Instant) : Link

    data class Down(override val since: Instant) : Link
}
