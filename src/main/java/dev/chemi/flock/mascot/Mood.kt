package dev.chemi.flock.mascot

import dev.chemi.flock.signals.AirLevel
import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Sensor
import dev.chemi.flock.signals.Signals
import dev.chemi.flock.signals.ThermalLevel
import dev.chemi.flock.signals.Thresholds
import dev.chemi.flock.signals.plus
import java.time.Instant

/** How the mascot feels. */
enum class Mood { Content, Stuffy, Drowsy, Gasping, Cold, Hot, Confused, Lost }

/**
 * The mascot's [mood], whose cause began at [since]. [readout] is the ppm or °C behind a band mood
 * (Stuffy to Hot), for the small number shown while a band is crossed; null for the others.
 */
data class Face(val mood: Mood, val since: Instant, val readout: Double? = null)

/** When several moods hold, the first one here shows. */
private val PRIORITY =
    listOf(Mood.Lost, Mood.Confused, Mood.Gasping, Mood.Drowsy, Mood.Hot, Mood.Cold, Mood.Stuffy, Mood.Content)

private val AIR_MOODS = mapOf(
    AirLevel.Stuffy to Mood.Stuffy,
    AirLevel.Drowsy to Mood.Drowsy,
    AirLevel.Gasping to Mood.Gasping,
)

private val THERMAL_MOODS = mapOf(ThermalLevel.Cold to Mood.Cold, ThermalLevel.Hot to Mood.Hot)

/**
 * The face to show at [now]. Lost once the link has been down for [Thresholds.lostGrace]; Confused
 * while a sensor is unavailable, has never reported, or is older than its stale age; otherwise the
 * worst band mood by [PRIORITY], or Content.
 */
fun face(signals: Signals, now: Instant, thresholds: Thresholds): Face {
    val settled = signals.settled(now, thresholds)
    val air = settled.air
    val thermal = settled.thermal
    val holding = listOfNotNull(
        lost(settled.link, now, thresholds),
        confused(settled, now, thresholds),
        air?.let { AIR_MOODS[it.level]?.let { mood -> Face(mood, it.since, it.ppm) } },
        thermal?.let { THERMAL_MOODS[it.level]?.let { mood -> Face(mood, it.since, it.celsius) } },
    )
    return holding.minByOrNull { PRIORITY.indexOf(it.mood) }
        ?: Face(Mood.Content, listOfNotNull(air?.since, thermal?.since).maxOrNull() ?: settled.link.since)
}

private fun lost(link: Link, now: Instant, thresholds: Thresholds): Face? =
    if (link is Link.Down && link.since + thresholds.lostGrace <= now) Face(Mood.Lost, link.since) else null

/** Confused since the earliest moment any sensor stopped being trustworthy, if one has. */
private fun confused(signals: Signals, now: Instant, thresholds: Thresholds): Face? =
    Sensor.entries.mapNotNull { sensor ->
        val lastSeen = signals.lastSeen(sensor)
        val staleAt = lastSeen?.plus(thresholds.staleAfter(sensor))
        when {
            sensor in signals.unavailable -> signals.unavailable.getValue(sensor)
            staleAt == null -> signals.link.since
            staleAt <= now -> staleAt
            else -> null
        }
    }.minOrNull()?.let { Face(Mood.Confused, it) }
