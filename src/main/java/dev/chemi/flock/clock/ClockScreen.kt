package dev.chemi.flock.clock

import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.chemi.flock.Screen
import dev.chemi.flock.Update
import dev.chemi.flock.ui.FlockTheme
import dev.chemi.flock.ui.burnInDrift
import dev.chemi.flock.ui.rememberNow
import java.time.LocalTime

/** The split-flap clock, its color moments and the work line. */
object ClockScreen : Screen<ClockSettings>("clock", "Clock", ClockSettings(), ClockSettings.serializer()) {

    @Composable
    override fun Content(state: ClockSettings, update: Update<ClockSettings>, settingsOpen: Boolean) {
        val now = rememberNow()
        val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
        val moment = activeMoment(state, now.hour * 60 + now.minute)
        // A new moment fades in slowly; a color picked in settings should follow the finger.
        val fade = tween<Color>(if (settingsOpen) EDIT_FADE_MS else MOMENT_FADE_MS)
        val color by animateColorAsState(Color(moment?.color ?: state.baseColor), fade, label = "color")
        val background by animateColorAsState(Color(state.background), fade, label = "background")
        val celebration = rememberCelebration(moment?.at ?: -1)

        Column(
            Modifier
                .fillMaxSize()
                .background(background)
                .burnInDrift()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 32.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ClockFace(
                time = now,
                is24Hour = is24Hour,
                animation = state.animation,
                animationSeconds = state.animationSeconds,
                showSeconds = state.showSeconds,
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
            WorkLine(state, now, color)
        }
    }

    @Composable
    override fun Settings(state: ClockSettings, update: Update<ClockSettings>) {
        val now = rememberNow()
        val moment = activeMoment(state, now.hour * 60 + now.minute)
        FlockTheme(accent = Color(moment?.color ?: state.baseColor)) {
            ClockSettingsPanel(state, DateFormat.is24HourFormat(LocalContext.current), update)
        }
    }
}

/**
 * A thin line across the screen that fills as the work slot passes, with a tick in each moment's
 * color where that moment falls inside the slot, and the time left beside it.
 */
@Composable
private fun WorkLine(settings: ClockSettings, now: LocalTime, color: Color) {
    val progress = workProgress(settings.workStart, settings.workEnd, now.toSecondOfDay())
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

private const val MOMENT_FADE_MS = 1500
private const val EDIT_FADE_MS = 250
private const val CELEBRATION_MS = 1200
private const val TEXT_ALPHA = 0.85f
private const val TRACK_ALPHA = 0.18f
