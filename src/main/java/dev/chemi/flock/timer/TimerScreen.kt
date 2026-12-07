package dev.chemi.flock.timer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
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
import dev.chemi.flock.ui.burnInDrift
import java.util.Date
import kotlin.math.hypot
import kotlinx.coroutines.delay

/**
 * A countdown with one-tap presets. It rings when it ends whether or not anyone is looking: the
 * page, the app and even the phone can be off, because the alarm and the ringing live in
 * [reconcile], [TimerReceiver] and [RingService], and this page only shows the stored state.
 */
object TimerScreen : Screen<TimerState>("timer", "Timer", TimerState(), TimerState.serializer()) {

    @Composable
    override fun Content(state: TimerState, update: Update<TimerState>, settingsOpen: Boolean) {
        val context = LocalContext.current
        val askToNotify = rememberNotificationAsk()
        val now = rememberMoment(state)
        val view = state.at(now)
        val target = when (view.cue()) {
            Cue.CALM -> Color(state.config.color)
            Cue.WRAP_UP -> AMBER
            Cue.URGENT -> RED
        }
        val muted = view is TimerView.Paused || view is TimerView.Missed
        val color by animateColorAsState(if (muted) target.copy(alpha = MUTED_ALPHA) else target, label = "color")
        val pulse = rememberPulse(view.pulses())
        val change: (TimerState.(Moment) -> TimerState) -> Unit = { edit -> update { it.edit(Moment.now(context)) } }

        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .burnInDrift()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 32.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(headline(context, view, state.countdown), color = color, style = MaterialTheme.typography.titleLarge)
            if (view is TimerView.Reset) {
                Presets(state.config.presetsSeconds, color, Modifier.weight(1f)) { seconds ->
                    askToNotify()
                    change { start(seconds, it) }
                }
            } else {
                Dial(view, color, pulse, Modifier.weight(1f).fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Controls(view, color, change)
            }
        }
    }

    @Composable
    override fun Settings(state: TimerState, update: Update<TimerState>) {
        val config = state.config
        fun change(edit: (TimerConfig) -> TimerConfig) = update { it.copy(config = edit(it.config)) }
        FlockTheme(accent = Color(config.color)) {
            Column {
                Heading("Presets", "Each is one tap on the timer")
                config.presetsSeconds.forEachIndexed { i, seconds ->
                    Stepper("Preset ${i + 1}", seconds / 60, PRESET_MINUTES, "min", { minutes ->
                        change {
                            it.copy(presetsSeconds = it.presetsSeconds.toMutableList().apply { set(i, minutes * 60) })
                        }
                    })
                }
                Row {
                    TextButton(
                        onClick = { change { it.copy(presetsSeconds = it.presetsSeconds + it.presetsSeconds.last()) } },
                        enabled = config.presetsSeconds.size < PRESET_COUNT.last,
                    ) { Text("Add a preset") }
                    TextButton(
                        onClick = { change { it.copy(presetsSeconds = it.presetsSeconds.dropLast(1)) } },
                        enabled = config.presetsSeconds.size > PRESET_COUNT.first,
                    ) { Text("Remove the last") }
                }

                Heading("Ringing", "How long it rings before it counts as missed")
                Stepper("Ring for", config.ringMinutes, RING_MINUTES, "min", { m ->
                    change { it.copy(ringMinutes = m) }
                })

                Heading("Color", "Amber in the last minute, red in the last ten seconds")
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

private fun headline(context: Context, view: TimerView, countdown: Countdown): String {
    val end = (countdown as? Countdown.Running)?.endsAt?.wall?.let {
        DateFormat.getTimeFormat(context).format(Date(it))
    }
    return when (view) {
        TimerView.Reset -> "Timer"
        is TimerView.Running -> "Ends at $end"
        is TimerView.Paused -> "Paused"
        is TimerView.Ringing -> "Time's up"
        is TimerView.Missed -> "Ended at $end"
    }
}

/** One big button per preset; a tap starts it. */
@Composable
private fun Presets(presets: List<Int>, color: Color, modifier: Modifier, onStart: (Int) -> Unit) {
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        presets.forEach { seconds ->
            FilledTonalButton(
                onClick = { onStart(seconds) },
                colors = ButtonDefaults.filledTonalButtonColors(containerColor = color.copy(alpha = 0.25f)),
                shape = MaterialTheme.shapes.large,
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.weight(1f).widthIn(max = 200.dp).height(112.dp),
            ) {
                Text(
                    presetLabel(seconds),
                    color = Color.White,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * The digits over a visual-timer disk: a wedge of what is left that shrinks toward 12 o'clock,
 * drawn large enough to fill the page behind the cards. Ended, the disk is full.
 */
@Composable
private fun Dial(view: TimerView, color: Color, pulse: () -> Float, modifier: Modifier) {
    val seconds = view.shownSeconds()
    val fraction = when (view) {
        is TimerView.Running -> view.remainingMs.toFloat() / view.totalMs
        is TimerView.Paused -> view.remainingMs.toFloat() / view.totalMs
        else -> 1f
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().clipToBounds()) {
            val radius = hypot(size.width, size.height) / 2f
            drawArc(
                color = color.copy(alpha = DISK_ALPHA * pulse()),
                startAngle = -90f,
                sweepAngle = 360f * fraction,
                useCenter = true,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = Size(radius * 2, radius * 2),
            )
        }
        Row(Modifier.fillMaxSize().graphicsLayer { alpha = pulse() }, verticalAlignment = Alignment.CenterVertically) {
            if (view is TimerView.Ringing || view is TimerView.Missed) {
                Text("+", color = color, style = MaterialTheme.typography.displayLarge)
            }
            FlipCards(
                cards = listOf(
                    CardValue(seconds / 60, durationMs = CARD_FLIP_MS),
                    CardValue(seconds % 60, durationMs = CARD_FLIP_MS),
                ),
                animation = DigitAnimation.FLIP,
                color = color,
                background = Color.Black,
                modifier = Modifier.weight(1f).fillMaxHeight(),
            )
        }
    }
}

@Composable
private fun Controls(view: TimerView, color: Color, change: (TimerState.(Moment) -> TimerState) -> Unit) {
    val tonal = ButtonDefaults.filledTonalButtonColors(containerColor = color.copy(alpha = 0.25f))
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        when (view) {
            is TimerView.Running, is TimerView.Paused -> {
                OutlinedButton(onClick = { change { reset() } }) { Text("Cancel") }
                FilledTonalButton(onClick = {
                    change { toggle(it) }
                }, colors = tonal, modifier = Modifier.width(140.dp)) {
                    Text(if (view is TimerView.Running) "Pause" else "Resume", color = Color.White)
                }
                OutlinedButton(onClick = { change { addMinute(it) } }) { Text("+1 min") }
            }

            is TimerView.Ringing, is TimerView.Missed -> {
                FilledTonalButton(
                    onClick = { change { dismiss(it) } },
                    colors = tonal,
                    modifier = Modifier.width(220.dp).height(56.dp),
                ) { Text("Dismiss", color = Color.White, style = MaterialTheme.typography.titleLarge) }
                OutlinedButton(onClick = {
                    change { addMinute(it) }
                }, modifier = Modifier.height(56.dp)) { Text("+1 min") }
            }

            TimerView.Reset -> Unit
        }
    }
}

/** Both clocks, re-read whenever the shown second turns while the page is started, and on any change. */
@Composable
private fun rememberMoment(state: TimerState): Moment {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Moment.now(context)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle, state) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = Moment.now(context)
                delay(state.at(now).msUntilNextSecond() ?: break)
            }
        }
    }
    return now
}

/** A slow fade in and out while [on], read in draw so it costs no recomposition; 1 otherwise. */
@Composable
private fun rememberPulse(on: Boolean): () -> Float {
    if (!on) return { 1f }
    val level by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 1f,
        targetValue = PULSE_LOW,
        animationSpec = infiniteRepeatable(tween(PULSE_MS), RepeatMode.Reverse),
        label = "pulse",
    )
    return { level }
}

/**
 * Asks for the notification permission, which the countdown, the ringing notice and the missed
 * notice need, when a timer starts. Once granted, the notifications catch up.
 */
@Composable
private fun rememberNotificationAsk(): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) reconcile(context)
    }
    return {
        val needed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        if (needed) ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

private val AMBER = Color(0xFFFFAB40)
private val RED = Color(0xFFFF5252)
private val PRESET_MINUTES = 1..MAX_SECONDS / 60
private const val MUTED_ALPHA = 0.55f
private const val DISK_ALPHA = 0.16f
private const val PULSE_LOW = 0.35f
private const val PULSE_MS = 700
private const val CARD_FLIP_MS = 500
