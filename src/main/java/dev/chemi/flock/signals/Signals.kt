package dev.chemi.flock.signals

import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * Where the bands' edges sit and how much evidence a change needs. The CO₂ hysteresis is the
 * SCD40's fixed ±50 ppm accuracy term. The stale ages are about twice the longest gap measured
 * between readings (300 s for CO₂, about 3800 s for temperature). [lostGrace] rides out a Home
 * Assistant restart, measured at 31.5 s from drop to reconnect.
 *
 * Only the band edges are settings and stored. The tolerances and timings are [Transient]: they
 * come from this code, so changing a default here reaches phones that already saved thresholds.
 */
@Serializable
data class Thresholds(
    val stuffyAt: Double = 800.0,
    val drowsyAt: Double = 1000.0,
    val gaspingAt: Double = 1400.0,
    @Transient val co2Hysteresis: Double = 50.0,
    val coldBelow: Double = 19.0,
    val hotAbove: Double = 24.2,
    @Transient val temperatureHysteresis: Double = 0.3,
    @Transient val dwell: Duration = 5.minutes,
    @Transient val co2StaleAfter: Duration = 10.minutes,
    @Transient val temperatureStaleAfter: Duration = 90.minutes,
    @Transient val lostGrace: Duration = 60.seconds,
) {
    init {
        require(stuffyAt < drowsyAt && drowsyAt < gaspingAt && coldBelow < hotAbove)
        require(co2Hysteresis > 0.0 && temperatureHysteresis > 0.0)
        require(dwell.isPositive() && co2StaleAfter.isPositive() && temperatureStaleAfter.isPositive())
        require(!lostGrace.isNegative())
    }

    val air: BandSpec get() = BandSpec(listOf(stuffyAt, drowsyAt, gaspingAt), co2Hysteresis, dwell)
    val thermal: BandSpec get() = BandSpec(listOf(coldBelow, hotAbove), temperatureHysteresis, dwell)

    fun staleAfter(sensor: Sensor): Duration = when (sensor) {
        Sensor.Co2 -> co2StaleAfter
        Sensor.Temperature -> temperatureStaleAfter
    }
}

/** How breathable the air is, from CO₂, in [Thresholds.air] order. */
enum class AirLevel { Fresh, Stuffy, Drowsy, Gasping }

/** How warm the room is, in [Thresholds.thermal] order. */
enum class ThermalLevel { Cold, Comfortable, Hot }

/** The air's [level] since [since], from the latest reading of [ppm] at [at]. */
data class AirQuality(val band: Band, val ppm: Double, val at: Instant) {
    val level: AirLevel get() = AirLevel.entries[band.level]
    val since: Instant get() = band.since
}

/** The room's [level] since [since], from the latest reading of [celsius] at [at]. */
data class Thermal(val band: Band, val celsius: Double, val at: Instant) {
    val level: ThermalLevel get() = ThermalLevel.entries[band.level]
    val since: Instant get() = band.since
}

/**
 * Everything the mascot knows about the world, whichever source it came from. [air] and [thermal]
 * are null until their sensor's first reading. [unavailable] holds each sensor the source reports
 * as unusable, with the moment it became so; its last [air] or [thermal] is kept for when it returns.
 *
 * Fold readings in with [apply]. Bands advance only on readings; read them at a later moment with
 * [settled].
 */
data class Signals(
    val link: Link,
    val air: AirQuality? = null,
    val thermal: Thermal? = null,
    val unavailable: Map<Sensor, Instant> = emptyMap(),
) {
    /** The moment [sensor] last delivered a value, or null if it never has. */
    fun lastSeen(sensor: Sensor): Instant? = when (sensor) {
        Sensor.Co2 -> air?.at
        Sensor.Temperature -> thermal?.at
    }

    /** These signals after [reading]. A reading older than the sensor's last one is ignored. */
    fun apply(reading: Reading, thresholds: Thresholds): Signals {
        if (lastSeen(reading.sensor)?.isAfter(reading.at) == true) return this
        return when (reading) {
            is Reading.Co2 -> copy(
                air = AirQuality(
                    air?.band?.step(reading.ppm, reading.at, thresholds.air)
                        ?: Band.start(reading.ppm, reading.at, thresholds.air),
                    reading.ppm,
                    reading.at,
                ),
                unavailable = unavailable - Sensor.Co2,
            )

            is Reading.AirTemperature -> copy(
                thermal = Thermal(
                    thermal?.band?.step(reading.celsius, reading.at, thresholds.thermal)
                        ?: Band.start(reading.celsius, reading.at, thresholds.thermal),
                    reading.celsius,
                    reading.at,
                ),
                unavailable = unavailable - Sensor.Temperature,
            )

            is Reading.Unavailable ->
                when (reading.sensor) {
                    in unavailable -> this
                    else -> copy(unavailable = unavailable + (reading.sensor to reading.at))
                }
        }
    }

    fun apply(link: Link): Signals = copy(link = link)

    fun apply(observation: Observation, thresholds: Thresholds): Signals = when (observation) {
        is Reading -> apply(observation, thresholds)
        is Link -> apply(observation)
    }

    /** These signals at [now], with any band change whose dwell has run out taken into effect. */
    fun settled(now: Instant, thresholds: Thresholds): Signals = copy(
        air = air?.let { it.copy(band = it.band.settled(now, thresholds.air)) },
        thermal = thermal?.let { it.copy(band = it.band.settled(now, thresholds.thermal)) },
    )
}
