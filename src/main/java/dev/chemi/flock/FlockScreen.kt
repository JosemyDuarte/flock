package dev.chemi.flock

import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalTime
import kotlin.random.Random
import kotlinx.coroutines.delay

/**
 * The clock, the active moment's label and the work line on the chosen background. A tap opens the
 * settings beside the clock, which shrinks to fit so every change shows on it live.
 */
@Composable
fun FlockApp(store: SettingsStore) {
    val settings = store.settings
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    val now = rememberNow()
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val moment = activeMoment(settings, now.hour * 60 + now.minute)
    val target = Color(moment?.color ?: settings.baseColor)
    // A new moment fades in slowly; a color picked in settings should follow the finger.
    val fade = tween<Color>(if (settingsOpen) EDIT_FADE_MS else MOMENT_FADE_MS)
    val color by animateColorAsState(target, fade, label = "color")
    val background by animateColorAsState(Color(settings.background), fade, label = "background")
    val celebration = rememberCelebration(moment?.at ?: -1)
    val shift by rememberBurnInShift()

    BackHandler(enabled = settingsOpen) { settingsOpen = false }
    FlockTheme(accent = target) {
        Row(Modifier.fillMaxSize().background(background)) {
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(interactionSource = null, indication = null) { settingsOpen = !settingsOpen }
                    .graphicsLayer {
                        translationX = shift.x
                        translationY = shift.y
                    }
                    .windowInsetsPadding(WindowInsets.displayCutout)
                    .padding(horizontal = 32.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ClockFace(
                    time = now,
                    is24Hour = is24Hour,
                    animation = settings.animation,
                    animationSeconds = settings.animationSeconds,
                    showSeconds = settings.showSeconds,
                    color = color,
                    background = background,
                    celebration = { celebration.value },
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
                Text(
                    text = moment?.label.orEmpty(),
                    color = color.copy(alpha = TEXT_ALPHA),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(12.dp))
                WorkLine(settings, workProgress(settings.workStart, settings.workEnd, now.toSecondOfDay()), color)
            }
            AnimatedVisibility(settingsOpen) {
                SettingsPanel(
                    settings = settings,
                    is24Hour = is24Hour,
                    update = store::update,
                    onClose = { settingsOpen = false },
                    modifier = Modifier.width(PANEL_WIDTH).fillMaxHeight(),
                )
            }
        }
    }
}

/**
 * A thin line across the screen that fills as the work slot passes, with a tick in each moment's
 * color where that moment falls inside the slot, and the time left beside it.
 */
@Composable
private fun WorkLine(settings: FlockSettings, progress: WorkProgress, color: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.weight(1f).height(16.dp)) {
            val y = size.height / 2f
            val stroke = 3.dp.toPx()
            drawLine(color.copy(alpha = TRACK_ALPHA), Offset(0f, y), Offset(size.width, y), stroke, StrokeCap.Round)
            if (progress.elapsedFraction > 0f) {
                val end = Offset(size.width * progress.elapsedFraction, y)
                drawLine(color, Offset(0f, y), end, stroke, StrokeCap.Round)
            }
            val span = (settings.workEnd - settings.workStart).toFloat()
            val tick = 6.dp.toPx()
            for (moment in settings.moments) {
                if (moment.at !in settings.workStart..settings.workEnd) continue
                val x = size.width * (moment.at - settings.workStart) / span
                drawLine(Color(moment.color), Offset(x, y - tick), Offset(x, y + tick), 2.dp.toPx(), StrokeCap.Round)
            }
        }
        Spacer(Modifier.width(16.dp))
        Text(workText(progress), color = color.copy(alpha = TEXT_ALPHA), style = MaterialTheme.typography.titleMedium)
    }
}

/** The wall-clock time, re-read on each second boundary while the screen is started. */
@Composable
private fun rememberNow(): LocalTime {
    var now by remember { mutableStateOf(LocalTime.now().withNano(0)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now = LocalTime.now().withNano(0)
                delay(1000L - System.currentTimeMillis() % 1000L)
            }
        }
    }
    return now
}

/** Runs from 0 to 1 each time [key] changes after the first composition, and rests at 1. */
@Composable
private fun rememberCelebration(key: Int): Animatable<Float, *> {
    val progress = remember { Animatable(1f) }
    var seen by remember { mutableIntStateOf(key) }
    LaunchedEffect(key) {
        if (key == seen) return@LaunchedEffect
        seen = key
        progress.snapTo(0f)
        progress.animateTo(1f, tween(CELEBRATION_MS, easing = LinearEasing))
    }
    return progress
}

/** Every minute everything drifts to a new offset of up to ±8 px, so no pixel stays lit (OLED burn-in). */
@Composable
private fun rememberBurnInShift(): State<Offset> {
    var target by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(BURN_IN_PERIOD_MS)
            target = Offset(Random.nextFloat() * 2f - 1f, Random.nextFloat() * 2f - 1f) * BURN_IN_PX
        }
    }
    return animateOffsetAsState(target, tween(BURN_IN_DRIFT_MS), label = "burnIn")
}

@Composable
private fun FlockTheme(accent: Color, content: @Composable () -> Unit) {
    val scheme = remember(accent) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color.Black,
            primaryContainer = accent.copy(alpha = 0.3f).compositeOver(Color(0xFF1C1C1C)),
            onPrimaryContainer = Color.White,
            secondaryContainer = Color(0xFF2E2E2E),
            onSecondaryContainer = Color.White,
            background = Color.Black,
            surface = Color(0xFF101010),
            surfaceVariant = Color(0xFF242424),
            surfaceContainer = Color(0xFF141414),
            surfaceContainerHigh = Color(0xFF1C1C1C),
            surfaceContainerHighest = Color(0xFF262626),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private const val MOMENT_FADE_MS = 1500
private const val EDIT_FADE_MS = 250
private val PANEL_WIDTH = 380.dp
private const val CELEBRATION_MS = 1200
private const val TEXT_ALPHA = 0.85f
private const val TRACK_ALPHA = 0.18f
private const val BURN_IN_PX = 8f
private const val BURN_IN_PERIOD_MS = 60_000L
private const val BURN_IN_DRIFT_MS = 4000
