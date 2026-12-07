package dev.chemi.flock.pomodoro

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class Phase(val label: String) { FOCUS("Focus"), SHORT_BREAK("Short break"), LONG_BREAK("Long break") }

/** Minutes per phase and how many focus sessions come before a long break. */
@Serializable
data class PomodoroConfig(
    val focusMinutes: Int = 25,
    val shortBreakMinutes: Int = 5,
    val longBreakMinutes: Int = 15,
    val rounds: Int = 4,
    val autoStart: Boolean = false,
    val sound: Boolean = true,
    val color: Long = 0xFFFF7043,
) {
    init {
        require(
            focusMinutes in MINUTES_RANGE && shortBreakMinutes in MINUTES_RANGE && longBreakMinutes in MINUTES_RANGE,
        )
        require(rounds in ROUNDS_RANGE)
    }

    fun durationMs(phase: Phase): Long = 60_000L * when (phase) {
        Phase.FOCUS -> focusMinutes
        Phase.SHORT_BREAK -> shortBreakMinutes
        Phase.LONG_BREAK -> longBreakMinutes
    }
}

/**
 * Where the timer stands. [done] counts the focus sessions finished since the last long break.
 * Times are epoch milliseconds, so a running timer keeps running while the page or app is closed.
 * The stored timer is what the user last set; [settle] derives the present from it, and
 * [reconcilePomodoro] sets the alarm that chimes at the end of each phase.
 */
@Serializable
sealed interface Timer {
    val phase: Phase
    val done: Int

    /** Waiting to start [phase] from its full length. */
    @Serializable
    @SerialName("ready")
    data class Ready(override val phase: Phase = Phase.FOCUS, override val done: Int = 0) : Timer

    @Serializable
    @SerialName("running")
    data class Running(override val phase: Phase, override val done: Int, val endsAt: Long) : Timer

    @Serializable
    @SerialName("paused")
    data class Paused(override val phase: Phase, override val done: Int, val remainingMs: Long) : Timer
}

/** The Pomodoro screen's whole stored state. */
@Serializable
data class PomodoroState(val config: PomodoroConfig = PomodoroConfig(), val timer: Timer = Timer.Ready())

/** The phase after [phase], and the focus count that goes with it. */
fun next(phase: Phase, done: Int, rounds: Int): Pair<Phase, Int> = when (phase) {
    Phase.FOCUS -> if ((done + 1) % rounds == 0) Phase.LONG_BREAK to done + 1 else Phase.SHORT_BREAK to done + 1
    Phase.SHORT_BREAK -> Phase.FOCUS to done
    Phase.LONG_BREAK -> Phase.FOCUS to 0
}

/**
 * The timer at [now]: a running phase that has ended moves to the next one, which starts at once
 * with [PomodoroConfig.autoStart] and waits otherwise. Several phases can pass while nobody looks.
 */
fun PomodoroState.settle(now: Long): Timer {
    var timer = timer
    while (timer is Timer.Running && now >= timer.endsAt) {
        val (phase, done) = next(timer.phase, timer.done, config.rounds)
        timer = if (config.autoStart) {
            Timer.Running(phase, done, timer.endsAt + config.durationMs(phase))
        } else {
            Timer.Ready(phase, done)
        }
    }
    return timer
}

/**
 * The end of a running phase that lies in `(from, to]`, counting phases that started by themselves
 * with [PomodoroConfig.autoStart], or null when none ends then. The chime rings for this end.
 */
fun PomodoroState.phaseEndBetween(from: Long, to: Long): Long? =
    (settle(from) as? Timer.Running)?.endsAt?.takeIf { it <= to }

fun PomodoroState.remainingMs(now: Long): Long = when (val t = settle(now)) {
    is Timer.Ready -> config.durationMs(t.phase)
    is Timer.Running -> t.endsAt - now
    is Timer.Paused -> t.remainingMs
}

/** Starts or resumes the current phase; pauses it if it is running. */
fun PomodoroState.toggle(now: Long): PomodoroState = copy(
    timer = when (val t = settle(now)) {
        is Timer.Ready -> Timer.Running(t.phase, t.done, now + config.durationMs(t.phase))
        is Timer.Running -> Timer.Paused(t.phase, t.done, t.endsAt - now)
        is Timer.Paused -> Timer.Running(t.phase, t.done, now + t.remainingMs)
    },
)

/** Ends the current phase now and waits at the start of the next. */
fun PomodoroState.skip(now: Long): PomodoroState {
    val t = settle(now)
    val (phase, done) = next(t.phase, t.done, config.rounds)
    return copy(timer = Timer.Ready(phase, done))
}

/**
 * Applies [config] from the next phase: the phases that passed up to [now] keep the lengths they
 * ran with, and so does the one running now.
 */
fun PomodoroState.withConfig(config: PomodoroConfig, now: Long): PomodoroState =
    copy(config = config, timer = settle(now))

/** Back to the first focus session, stopped. */
fun PomodoroState.reset(): PomodoroState = copy(timer = Timer.Ready())

val MINUTES_RANGE = 1..90
val ROUNDS_RANGE = 1..8
