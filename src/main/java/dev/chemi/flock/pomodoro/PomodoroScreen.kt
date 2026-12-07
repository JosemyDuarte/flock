package dev.chemi.flock.pomodoro

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chemi.flock.Screen
import dev.chemi.flock.Update
import dev.chemi.flock.ui.CLOCK_COLORS
import dev.chemi.flock.ui.CardValue
import dev.chemi.flock.ui.ColorPicker
import dev.chemi.flock.ui.DigitAnimation
import dev.chemi.flock.ui.FlipCards
import dev.chemi.flock.ui.FlockTheme
import dev.chemi.flock.ui.Heading
import dev.chemi.flock.ui.Stepper
import dev.chemi.flock.ui.SwitchRow
import dev.chemi.flock.ui.burnInDrift
import kotlinx.coroutines.delay

/** A focus timer: work sessions split by short breaks, with a long break every few rounds. */
object PomodoroScreen : Screen<PomodoroState>("pomodoro", "Pomodoro", PomodoroState(), PomodoroState.serializer()) {

    @Composable
    override fun Content(state: PomodoroState, update: Update<PomodoroState>, settingsOpen: Boolean) {
        val now = rememberTimerNow(state)
        val beep = rememberBeep()
        val timer = state.settle(now)
        // Keep the stored timer current, and chime when a phase ends while the page is on screen.
        LaunchedEffect(timer) {
            if (timer == state.timer) return@LaunchedEffect
            update { it.copy(timer = it.settle(now)) }
            if (state.config.sound) beep()
        }

        val remaining = state.remainingMs(now)
        val seconds = ((remaining + 999) / 1000).toInt()
        val total = state.config.durationMs(timer.phase)
        val target = if (timer.phase == Phase.FOCUS) Color(state.config.color) else BREAK_COLOR
        val color by animateColorAsState(
            if (timer is Timer.Running) target else target.copy(alpha = 0.55f),
            label = "color",
        )

        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .burnInDrift()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 32.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(timer.phase.label, color = color, style = MaterialTheme.typography.titleLarge)
                RoundDots(done = timer.done % state.config.rounds, rounds = state.config.rounds, color = color)
            }
            FlipCards(
                cards = listOf(
                    CardValue(seconds / 60, durationMs = CARD_FLIP_MS),
                    CardValue(seconds % 60, durationMs = CARD_FLIP_MS),
                ),
                animation = DigitAnimation.FLIP,
                color = color,
                background = Color.Black,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
            ProgressLine(fraction = 1f - remaining.toFloat() / total, color = color)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                OutlinedButton(onClick = { update { it.reset() } }) { Text("Reset") }
                FilledTonalButton(
                    onClick = { update { it.toggle(System.currentTimeMillis()) } },
                    colors = ButtonDefaults.filledTonalButtonColors(containerColor = color.copy(alpha = 0.25f)),
                    modifier = Modifier.width(140.dp),
                ) {
                    Text(
                        when (timer) {
                            is Timer.Ready -> "Start"
                            is Timer.Running -> "Pause"
                            is Timer.Paused -> "Resume"
                        },
                        color = Color.White,
                    )
                }
                OutlinedButton(onClick = { update { it.skip(System.currentTimeMillis()) } }) { Text("Skip") }
            }
        }
    }

    @Composable
    override fun Settings(state: PomodoroState, update: Update<PomodoroState>) {
        val config = state.config
        fun change(edit: (PomodoroConfig) -> PomodoroConfig) = update { it.copy(config = edit(it.config)) }
        FlockTheme(accent = Color(config.color)) {
            Column {
                Heading("Lengths", "A change applies from the next phase")
                Stepper("Focus", config.focusMinutes, MINUTES_RANGE, "min", { m ->
                    change { it.copy(focusMinutes = m) }
                })
                Stepper("Short break", config.shortBreakMinutes, MINUTES_RANGE, "min", { m ->
                    change { it.copy(shortBreakMinutes = m) }
                })
                Stepper("Long break", config.longBreakMinutes, MINUTES_RANGE, "min", { m ->
                    change { it.copy(longBreakMinutes = m) }
                })
                Stepper("Rounds", config.rounds, ROUNDS_RANGE, "", { r -> change { it.copy(rounds = r) } })

                Heading("Flow")
                SwitchRow("Start the next phase by itself", config.autoStart) { on ->
                    change { it.copy(autoStart = on) }
                }
                SwitchRow("Chime when a phase ends", config.sound) { on -> change { it.copy(sound = on) } }

                Heading("Focus color", "Breaks are green")
                ColorPicker(
                    presets = CLOCK_COLORS,
                    color = config.color,
                    onPick = { picked -> change { it.copy(color = picked) } },
                    saturation = 0.65f,
                    brightness = 1f,
                )
            }
        }
    }
}

/** The wall clock in milliseconds, refreshed whenever the shown second of [state]'s timer turns. */
@Composable
private fun rememberTimerNow(state: PomodoroState): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val latest by rememberUpdatedState(state)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = System.currentTimeMillis()
                val untilNextSecond = (latest.remainingMs(now) - 1).mod(1000L) + 1
                delay(untilNextSecond)
            }
        }
    }
    // A tap on start or pause changes the timer between ticks; read the clock again for it.
    LaunchedEffect(state.timer) { now = System.currentTimeMillis() }
    return now
}

@Composable
private fun rememberBeep(): () -> Unit {
    val tone = remember { ToneGenerator(AudioManager.STREAM_ALARM, 80) }
    DisposableEffect(tone) { onDispose { tone.release() } }
    return { tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 600) }
}

@Composable
private fun RoundDots(done: Int, rounds: Int, color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(rounds) { i ->
            Spacer(Modifier.size(8.dp).background(if (i < done) color else color.copy(alpha = 0.2f), CircleShape))
        }
    }
}

@Composable
private fun ProgressLine(fraction: Float, color: Color) {
    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
        val y = size.height / 2f
        val stroke = 3.dp.toPx()
        drawLine(color.copy(alpha = 0.18f), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
        val end = size.width * fraction.coerceIn(0f, 1f)
        if (end > 0f) drawLine(color, Offset(0f, y), Offset(end, y), stroke, StrokeCap.Round)
    }
}

private val BREAK_COLOR = Color(0xFF69F0AE)
private const val CARD_FLIP_MS = 500
