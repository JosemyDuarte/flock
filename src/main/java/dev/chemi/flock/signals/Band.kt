package dev.chemi.flock.signals

import java.time.Instant
import kotlin.time.Duration
import kotlin.time.toJavaDuration

/**
 * Splits a value into levels at [edges]: level `i` is at least `edges[i - 1]` and below `edges[i]`.
 * A noisy value must be past an edge by more than [hysteresis], for at least [dwell], to change level.
 */
data class BandSpec(val edges: List<Double>, val hysteresis: Double, val dwell: Duration) {
    init {
        require(edges.isNotEmpty() && edges.zipWithNext().all { (a, b) -> a < b })
        require(hysteresis > 0.0 && dwell.isPositive())
    }

    /** The level [value] is clearly in, leaving [current] only when past an edge by more than [hysteresis]. */
    internal fun target(current: Int, value: Double): Int {
        val clearlyAbove = edges.count { value > it + hysteresis }
        val notClearlyBelow = edges.count { value >= it - hysteresis }
        return when {
            clearlyAbove > current -> clearlyAbove
            notClearlyBelow < current -> notClearlyBelow
            else -> current
        }
    }
}

/**
 * Where a value sits in a [BandSpec]: [level], held since [since], and a [pending] change waiting out
 * the dwell. The first value sets the level at once ([start]); after that only [step] moves it.
 */
data class Band(val level: Int, val since: Instant, val pending: Pending? = null) {

    /** The value has been clearly outside [Band.level], toward [level], since [since]. */
    data class Pending(val level: Int, val since: Instant)

    /**
     * The band at [now], assuming the last value still holds: a pending change whose dwell has run
     * out by [now] takes effect at exactly the end of its dwell.
     */
    fun settled(now: Instant, spec: BandSpec): Band {
        val pending = pending ?: return this
        val due = pending.since + spec.dwell
        return if (due <= now) Band(pending.level, due) else this
    }

    /** The band after [value] arrives at [at]. */
    fun step(value: Double, at: Instant, spec: BandSpec): Band {
        val band = settled(at, spec)
        val target = spec.target(band.level, value)
        val pending = band.pending
        return when {
            target == band.level -> band.copy(pending = null)

            pending != null && (pending.level > band.level) == (target > band.level) ->
                band.copy(pending = pending.copy(level = target))

            else -> band.copy(pending = Pending(target, at))
        }
    }

    companion object {
        fun start(value: Double, at: Instant, spec: BandSpec): Band = Band(spec.edges.count { value >= it }, at)
    }
}

internal operator fun Instant.plus(duration: Duration): Instant = plus(duration.toJavaDuration())
