package dev.chemi.flock.timer

import kotlin.math.abs
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One instant, read from both clocks at once. [elapsed] is milliseconds since boot, which nobody
 * can set; [wall] is epoch milliseconds, which survive a reboot. [boot] is the device's boot count,
 * so a moment from an earlier boot is recognisable and its [elapsed] is not trusted.
 */
@Serializable
data class Moment(val elapsed: Long, val wall: Long, val boot: Int) {
    operator fun plus(ms: Long) = Moment(elapsed + ms, wall + ms, boot)

    companion object
}

/** The timer's settings: one-tap lengths, how long it rings, and its color. */
@Serializable
data class TimerConfig(
    val presetsSeconds: List<Int> = listOf(60, 180, 300, 600, 1500),
    val ringMinutes: Int = 5,
    val color: Long = 0xFF40C4FF,
) {
    init {
        require(presetsSeconds.size in PRESET_COUNT && presetsSeconds.all { it in PRESET_SECONDS })
        require(ringMinutes in RING_MINUTES)
    }

    val ringMs: Long get() = ringMinutes * MINUTE_MS
}

/**
 * What is stored about the countdown. Ringing and missed are not stored: they follow from a
 * [Running] countdown and the time, so nothing has to be written when the end passes.
 */
@Serializable
sealed interface Countdown {
    @Serializable
    @SerialName("reset")
    data object Reset : Countdown

    /** Counting down to [endsAt], from a length of [totalMs] (which grows with each added minute). */
    @Serializable
    @SerialName("running")
    data class Running(val totalMs: Long, val endsAt: Moment) : Countdown {
        init {
            require(totalMs > 0)
        }
    }

    @Serializable
    @SerialName("paused")
    data class Paused(val totalMs: Long, val remainingMs: Long) : Countdown {
        init {
            require(remainingMs in 1..totalMs)
        }
    }
}

/** The timer screen's whole stored state. */
@Serializable
data class TimerState(val config: TimerConfig = TimerConfig(), val countdown: Countdown = Countdown.Reset)

/** What the timer is doing at one moment, as the screen, notifications and ringing see it. */
sealed interface TimerView {
    data object Reset : TimerView
    data class Running(val remainingMs: Long, val totalMs: Long) : TimerView
    data class Paused(val remainingMs: Long, val totalMs: Long) : TimerView

    /** Ended [overMs] ago and still inside the ring window. */
    data class Ringing(val overMs: Long) : TimerView

    /** Ended [overMs] ago and rang for the whole window unanswered. */
    data class Missed(val overMs: Long) : TimerView
}

/** The timer as it stands at [now]. */
fun TimerState.at(now: Moment): TimerView = when (val c = countdown) {
    Countdown.Reset -> TimerView.Reset

    is Countdown.Paused -> TimerView.Paused(c.remainingMs, c.totalMs)

    is Countdown.Running -> {
        val remaining = c.remainingMs(now)
        when {
            remaining > 0 -> TimerView.Running(remaining, c.totalMs)
            -remaining < config.ringMs -> TimerView.Ringing(-remaining)
            else -> TimerView.Missed(-remaining)
        }
    }
}

/** Starts a countdown of [seconds] from [now], replacing whatever ran before. */
fun TimerState.start(seconds: Int, now: Moment): TimerState =
    copy(countdown = Countdown.Running(seconds * 1000L, now + seconds * 1000L))

/** Pauses a running countdown or resumes a paused one. An ended countdown resets; a reset one stays. */
fun TimerState.toggle(now: Moment): TimerState = copy(
    countdown = when (val v = at(now)) {
        TimerView.Reset, is TimerView.Ringing, is TimerView.Missed -> Countdown.Reset
        is TimerView.Running -> Countdown.Paused(v.totalMs, v.remainingMs)
        is TimerView.Paused -> Countdown.Running(v.totalMs, now + v.remainingMs)
    },
)

/**
 * One more minute, as in AOSP DeskClock: an ended countdown restarts with one minute left, a reset
 * one starts a minute, and a running or paused one gains a minute (up to [MAX_MS] left).
 */
fun TimerState.addMinute(now: Moment): TimerState = copy(
    countdown = when (val v = at(now)) {
        TimerView.Reset, is TimerView.Ringing, is TimerView.Missed -> Countdown.Running(MINUTE_MS, now + MINUTE_MS)

        is TimerView.Running -> {
            val left = (v.remainingMs + MINUTE_MS).coerceAtMost(MAX_MS)
            Countdown.Running(v.totalMs + left - v.remainingMs, now + left)
        }

        is TimerView.Paused -> {
            val left = (v.remainingMs + MINUTE_MS).coerceAtMost(MAX_MS)
            Countdown.Paused(v.totalMs + left - v.remainingMs, left)
        }
    },
)

/**
 * Silences an ended (ringing or missed) countdown. Anything else is left alone, so a Dismiss tapped
 * on a stale notification cannot cancel a timer that was restarted meanwhile.
 */
fun TimerState.dismiss(now: Moment): TimerState = when (at(now)) {
    is TimerView.Ringing, is TimerView.Missed -> reset()
    else -> this
}

/** Stops the countdown, whatever it was doing. */
fun TimerState.reset(): TimerState = copy(countdown = Countdown.Reset)

/**
 * Re-anchors a running countdown to [now]'s boot and wall clock, keeping what [at] shows. Needed
 * after a reboot (so [Moment.elapsed] counts again) and after the wall clock is set (so an alarm
 * set by wall time fires at the right moment).
 *
 * Returns this same state unless the boot changed or the wall copy is off by more than
 * [REBASE_TOLERANCE_MS]. Two clocks are never read at the same instant, so each reading disagrees
 * by a few milliseconds; without the tolerance every rebase would write, and every write would
 * trigger another rebase.
 */
fun TimerState.rebase(now: Moment): TimerState {
    val c = countdown as? Countdown.Running ?: return this
    val anchored = now + c.remainingMs(now)
    val settled = c.endsAt.boot == now.boot && abs(anchored.wall - c.endsAt.wall) <= REBASE_TOLERANCE_MS
    return if (settled) this else copy(countdown = c.copy(endsAt = anchored))
}

/** How strongly the screen signals the end: calm, wrapping up in the last minute, urgent at the end. */
enum class Cue { CALM, WRAP_UP, URGENT }

fun TimerView.cue(): Cue = when (this) {
    TimerView.Reset -> Cue.CALM
    is TimerView.Running -> cueFor(remainingMs)
    is TimerView.Paused -> cueFor(remainingMs)
    is TimerView.Ringing, is TimerView.Missed -> Cue.URGENT
}

/** Whether the screen pulses, so the last seconds and the ringing do not rely on color alone. */
fun TimerView.pulses(): Boolean = this is TimerView.Ringing || (this is TimerView.Running && cue() == Cue.URGENT)

/**
 * The whole seconds the digits show: what is left rounded up, so 0:00 shows only once it rings, or
 * the time over rounded down. At most 99:59, the most two cards hold.
 */
fun TimerView.shownSeconds(): Int = when (this) {
    TimerView.Reset -> 0
    is TimerView.Running -> ceilSeconds(remainingMs)
    is TimerView.Paused -> ceilSeconds(remainingMs)
    is TimerView.Ringing -> (overMs / 1000).coerceAtMost(MAX_SECONDS.toLong()).toInt()
    is TimerView.Missed -> (overMs / 1000).coerceAtMost(MAX_SECONDS.toLong()).toInt()
}

/** Milliseconds until [shownSeconds] next changes, or null when it only changes with the state. */
fun TimerView.msUntilNextSecond(): Long? = when (this) {
    TimerView.Reset, is TimerView.Paused -> null
    is TimerView.Running -> (remainingMs - 1).mod(1000L) + 1
    is TimerView.Ringing -> 1000 - overMs.mod(1000L)
    is TimerView.Missed -> 1000 - overMs.mod(1000L)
}

/** "5 min" for whole minutes, "1:30" otherwise. */
fun presetLabel(seconds: Int): String =
    if (seconds % 60 == 0) "${seconds / 60} min" else "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"

/** What is left at [now], from elapsed time within one boot and from the wall clock across a reboot. */
private fun Countdown.Running.remainingMs(now: Moment): Long {
    val left = if (now.boot == endsAt.boot) endsAt.elapsed - now.elapsed else endsAt.wall - now.wall
    // A wall clock set back while the phone was off would otherwise show more than the length.
    return left.coerceAtMost(totalMs)
}

private fun cueFor(remainingMs: Long): Cue = when {
    remainingMs <= URGENT_MS -> Cue.URGENT
    remainingMs <= WRAP_UP_MS -> Cue.WRAP_UP
    else -> Cue.CALM
}

private fun ceilSeconds(ms: Long): Int = ((ms + 999) / 1000).toInt()

const val MINUTE_MS = 60_000L
const val MAX_SECONDS = 99 * 60 + 59
const val MAX_MS = MAX_SECONDS * 1000L
const val REBASE_TOLERANCE_MS = 1000L
val PRESET_COUNT = 1..6
val PRESET_SECONDS = 5..MAX_SECONDS
val RING_MINUTES = 1..30
private const val WRAP_UP_MS = 60_000L
private const val URGENT_MS = 10_000L
