package dev.chemi.flock.ui

import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalTime
import kotlin.random.Random
import kotlinx.coroutines.delay

/** Flock's dark Material theme, with [accent] for headings, sliders and selected choices. */
@Composable
fun FlockTheme(accent: Color = DEFAULT_ACCENT, content: @Composable () -> Unit) {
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

val DEFAULT_ACCENT = Color(0xFFD8F6FF)

/** A section title in a settings panel, with an optional line under it. */
@Composable
fun Heading(title: String, caption: String? = null) {
    Column(Modifier.padding(top = 20.dp, bottom = 10.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        if (caption != null) {
            Text(
                caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked, onCheckedChange = onChange)
    }
}

/** One of [options], shown as a segmented row. */
@Composable
fun <T> ChoiceRow(options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onPick(option) },
                shape = SegmentedButtonDefaults.itemShape(i, options.size),
                // The selected fill marks the choice; a check mark would squeeze the labels.
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = MaterialTheme.colorScheme.primary,
                    activeContentColor = MaterialTheme.colorScheme.onPrimary,
                ),
            ) { Text(label(option), maxLines = 1) }
        }
    }
}

/** A whole number in [range], changed one [step] at a time with − and + buttons, shown as [display]. */
@Composable
fun Stepper(
    label: String,
    value: Int,
    range: IntRange,
    unit: String,
    onChange: (Int) -> Unit,
    step: Int = 1,
    display: String = "$value $unit",
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, modifier = Modifier.weight(1f))
        FilledTonalIconButton(onClick = { onChange((value - step).coerceIn(range)) }, enabled = value > range.first) {
            Text("−")
        }
        Text(display, modifier = Modifier.widthIn(min = 64.dp), style = MaterialTheme.typography.bodyLarge)
        FilledTonalIconButton(onClick = { onChange((value + step).coerceIn(range)) }, enabled = value < range.last) {
            Text("+")
        }
    }
}

/** The wall-clock time, re-read on each second boundary while the screen is started. */
@Composable
fun rememberNow(): LocalTime {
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

/**
 * Every minute the element drifts to a new offset of up to ±8 px, so no pixel stays lit (OLED
 * burn-in). Put it on a screen's foreground, not its background, so no edge shows.
 */
fun Modifier.burnInDrift(): Modifier = composed {
    var target by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(BURN_IN_PERIOD_MS)
            target = Offset(Random.nextFloat() * 2f - 1f, Random.nextFloat() * 2f - 1f) * BURN_IN_PX
        }
    }
    val shift by animateOffsetAsState(target, tween(BURN_IN_DRIFT_MS), label = "burnIn")
    graphicsLayer {
        translationX = shift.x
        translationY = shift.y
    }
}

private const val BURN_IN_PX = 8f
private const val BURN_IN_PERIOD_MS = 60_000L
private const val BURN_IN_DRIFT_MS = 4000
