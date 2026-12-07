package dev.chemi.flock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

const val MINUTES_PER_DAY = 24 * 60

/** Bright presets for the clock and its moments; the first is the default base color. */
val CLOCK_COLORS = listOf(
    0xFFD8F6FF, 0xFFFFFFFF, 0xFF00E5FF, 0xFF40C4FF, 0xFF7C4DFF, 0xFFE040FB,
    0xFFFF4081, 0xFFFF5252, 0xFFFFAB40, 0xFFFFD740, 0xFFB2FF59, 0xFF69F0AE,
)

/** Dark presets for the background, so the cards stay readable. */
val BACKGROUND_COLORS = listOf(
    0xFF000000, 0xFF121212, 0xFF1E1E1E, 0xFF0D1B2A, 0xFF101A33, 0xFF1B1035,
    0xFF2A0F2A, 0xFF2A1010, 0xFF2A1C0A, 0xFF22220A, 0xFF0F2A14, 0xFF0A2A2A,
)

/**
 * Preset swatches plus a hue slider for anything else. A hue from the slider gets [saturation]
 * and [brightness], so the clock's custom colors stay bright and the background's stay dark.
 */
@Composable
fun ColorPicker(
    presets: List<Long>,
    color: Long,
    onPick: (Long) -> Unit,
    saturation: Float,
    brightness: Float,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        presets.chunked(SWATCHES_PER_ROW).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { swatch -> Swatch(swatch, selected = swatch == color, onClick = { onPick(swatch) }) }
            }
        }
        HueSlider(hueOf(color), onHue = { onPick(hsv(it, saturation, brightness)) }, saturation, brightness)
    }
}

@Composable
private fun Swatch(color: Long, selected: Boolean, onClick: () -> Unit) {
    val ring = if (selected) MaterialTheme.colorScheme.onSurface else Color.White.copy(alpha = 0.2f)
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color(color))
            .border(if (selected) 3.dp else 1.dp, ring, CircleShape)
            .clickable(onClick = onClick),
    )
}

@Composable
private fun HueSlider(hue: Float, onHue: (Float) -> Unit, saturation: Float, brightness: Float) {
    val rainbow = remember(saturation, brightness) {
        Brush.horizontalGradient((0..6).map { Color.hsv(it * 60f, saturation, brightness) })
    }
    Box(contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
                .height(12.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(rainbow),
        )
        Slider(
            value = hue,
            onValueChange = onHue,
            valueRange = 0f..360f,
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.onSurface,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
    }
}

/**
 * Pick a time with one tap per part: an hour from a grid (morning row, afternoon row), a minute
 * in steps of 5, and -/+ for the odd minute. OK stays disabled while [validate] returns an error.
 */
@Composable
fun TimeDialog(
    title: String,
    initial: Int,
    is24Hour: Boolean,
    onConfirm: (Int) -> Unit,
    onDismiss: () -> Unit,
    validate: (Int) -> String? = { null },
) {
    var picked by remember { mutableIntStateOf(initial) }
    val error = validate(picked)
    val hour = picked / 60
    val minute = picked % 60
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                Modifier
                    .width(IntrinsicSize.Max)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StepButton("−1 min") { picked = (picked + MINUTES_PER_DAY - 1) % MINUTES_PER_DAY }
                    Text(
                        formatTime(picked, is24Hour),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                    StepButton("+1 min") { picked = (picked + 1) % MINUTES_PER_DAY }
                }
                PartLabel("Hour")
                listOf(0 until 12, 12 until 24).forEach { half ->
                    ChipRow {
                        half.forEach { h ->
                            Choice(hourLabel(h, is24Hour), selected = h == hour) { picked = h * 60 + minute }
                        }
                    }
                }
                PartLabel("Minute")
                ChipRow {
                    (0 until 60 step 5).forEach { m ->
                        Choice(m.toString().padStart(2, '0'), selected = m == minute) { picked = hour * 60 + m }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = error ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    TextButton(onClick = { onConfirm(picked) }, enabled = error == null) { Text("OK") }
                }
            }
        }
    }
}

@Composable
private fun PartLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(width = 52.dp, height = 40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) colors.primary else colors.surfaceContainerHighest)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) colors.onPrimary else colors.onSurface,
        )
    }
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 10.dp)) { Text(label) }
}

/** "07" in 24 h; "7a" / "7p" in 12 h, so each grid row reads as morning or afternoon. */
private fun hourLabel(hour: Int, is24Hour: Boolean): String = if (is24Hour) {
    hour.toString().padStart(2, '0')
} else {
    "${(hour + 11) % 12 + 1}${if (hour < 12) "a" else "p"}"
}

/** "09:05" or "9:05 AM", following the phone's 12/24 h setting. */
fun formatTime(minuteOfDay: Int, is24Hour: Boolean): String {
    val hour = minuteOfDay / 60
    val minute = (minuteOfDay % 60).toString().padStart(2, '0')
    return if (is24Hour) {
        "${hour.toString().padStart(2, '0')}:$minute"
    } else {
        "${(hour + 11) % 12 + 1}:$minute ${if (hour < 12) "AM" else "PM"}"
    }
}

private fun hueOf(argb: Long): Float {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb.toInt(), hsv)
    return hsv[0]
}

private fun hsv(hue: Float, saturation: Float, brightness: Float): Long =
    Color.hsv(hue.coerceIn(0f, 360f), saturation, brightness).toArgb().toLong() and 0xFFFFFFFFL

private const val SWATCHES_PER_ROW = 6
