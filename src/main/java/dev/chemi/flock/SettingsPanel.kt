package dev.chemi.flock

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import kotlin.math.roundToInt

/** Everything the user can change. Each change goes through [update] and shows on the clock at once. */
@Composable
fun SettingsPanel(
    settings: FlockSettings,
    is24Hour: Boolean,
    update: ((FlockSettings) -> FlockSettings) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var editing by remember { mutableStateOf<MomentEdit?>(null) }
    var picking by remember { mutableStateOf<SlotEdge?>(null) }
    val startText = formatTime(settings.workStart, is24Hour)
    val endText = formatTime(settings.workEnd, is24Hour)

    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 20.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Flock", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close settings") }
            }

            Heading("Clock color", "Until the day's first moment")
            ColorPicker(
                presets = CLOCK_COLORS,
                color = settings.baseColor,
                onPick = { picked -> update { it.copy(baseColor = picked) } },
                saturation = CLOCK_SATURATION,
                brightness = 1f,
            )

            Heading("Background")
            ColorPicker(
                presets = BACKGROUND_COLORS,
                color = settings.background,
                onPick = { picked -> update { it.copy(background = picked) } },
                saturation = BACKGROUND_SATURATION,
                brightness = BACKGROUND_BRIGHTNESS,
            )

            Heading("Digits")
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                DigitAnimation.entries.forEachIndexed { i, animation ->
                    SegmentedButton(
                        selected = settings.animation == animation,
                        onClick = { update { it.copy(animation = animation) } },
                        shape = SegmentedButtonDefaults.itemShape(i, DigitAnimation.entries.size),
                    ) { Text(animation.name.lowercase().replaceFirstChar { it.uppercase() }) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Duration", modifier = Modifier.width(80.dp))
                Slider(
                    value = settings.animationSeconds,
                    onValueChange = { seconds -> update { it.copy(animationSeconds = roundSeconds(seconds)) } },
                    valueRange = MIN_ANIMATION_SECONDS..MAX_ANIMATION_SECONDS,
                    steps = 12,
                    enabled = settings.animation != DigitAnimation.NONE,
                    modifier = Modifier.weight(1f),
                )
                Text("%.1f s".format(settings.animationSeconds), modifier = Modifier.padding(start = 12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Show seconds", modifier = Modifier.weight(1f))
                Switch(settings.showSeconds, onCheckedChange = { on -> update { it.copy(showSeconds = on) } })
            }

            Heading("Work day", "The line at the bottom fills through it")
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { picking = SlotEdge.START }, modifier = Modifier.weight(1f)) {
                    Text("Start  $startText")
                }
                OutlinedButton(onClick = { picking = SlotEdge.END }, modifier = Modifier.weight(1f)) {
                    Text("End  $endText")
                }
            }

            Heading("Moments", "The clock changes color at each one")
            settings.moments.forEach { moment ->
                MomentRow(
                    moment = moment,
                    is24Hour = is24Hour,
                    onEdit = { editing = MomentEdit(moment.at, moment) },
                    onDelete = { update { it.withoutMoment(moment.at) } },
                )
            }
            TextButton(onClick = { editing = MomentEdit(null, newMoment(settings)) }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Add moment")
            }
        }
    }

    editing?.let { edit ->
        MomentDialog(
            edit = edit,
            moments = settings.moments,
            is24Hour = is24Hour,
            onSave = { moment ->
                update { it.withMoment(moment, replacing = edit.original) }
                editing = null
            },
            onDismiss = { editing = null },
        )
    }

    when (picking) {
        SlotEdge.START -> TimeDialog(
            title = "Work starts",
            initial = settings.workStart,
            is24Hour = is24Hour,
            onConfirm = { start ->
                update { it.copy(workStart = start) }
                picking = null
            },
            onDismiss = { picking = null },
            validate = { start -> "Must be before $endText".takeIf { start >= settings.workEnd } },
        )

        SlotEdge.END -> TimeDialog(
            title = "Work ends",
            initial = settings.workEnd,
            is24Hour = is24Hour,
            onConfirm = { end ->
                update { it.copy(workEnd = end) }
                picking = null
            },
            onDismiss = { picking = null },
            validate = { end -> "Must be after $startText".takeIf { end <= settings.workStart } },
        )

        null -> Unit
    }
}

private enum class SlotEdge { START, END }

/** A moment being edited; [original] is the minute it had before, or null for a new one. */
private data class MomentEdit(val original: Int?, val moment: ColorMoment)

@Composable
private fun Heading(title: String, caption: String? = null) {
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
private fun MomentRow(moment: ColorMoment, is24Hour: Boolean, onEdit: () -> Unit, onDelete: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onEdit)
            .padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(14.dp).background(Color(moment.color), CircleShape))
        Text(formatTime(moment.at, is24Hour), modifier = Modifier.padding(horizontal = 12.dp).width(76.dp))
        Text(
            moment.label.ifBlank { "No label" },
            color = if (moment.label.isBlank()) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "Delete ${moment.label.ifBlank { "moment" }}")
        }
    }
}

@Composable
private fun MomentDialog(
    edit: MomentEdit,
    moments: List<ColorMoment>,
    is24Hour: Boolean,
    onSave: (ColorMoment) -> Unit,
    onDismiss: () -> Unit,
) {
    var at by remember { mutableIntStateOf(edit.moment.at) }
    var label by remember { mutableStateOf(edit.moment.label) }
    var color by remember { mutableLongStateOf(edit.moment.color) }
    var pickingTime by remember { mutableStateOf(false) }
    val clash = moments.any { it.at == at && it.at != edit.original }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (edit.original == null) "New moment" else "Edit moment") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { pickingTime = true }) { Text("At  ${formatTime(at, is24Hour)}") }
                if (clash) {
                    Text(
                        "Another moment is already at this time",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                ColorPicker(
                    presets = CLOCK_COLORS,
                    color = color,
                    onPick = { color = it },
                    saturation = CLOCK_SATURATION,
                    brightness = 1f,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(ColorMoment(at, color, label.trim())) }, enabled = !clash) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )

    if (pickingTime) {
        TimeDialog(
            title = "Moment time",
            initial = at,
            is24Hour = is24Hour,
            onConfirm = {
                at = it
                pickingTime = false
            },
            onDismiss = { pickingTime = false },
        )
    }
}

/** A fresh moment on the next free full hour from now. */
private fun newMoment(settings: FlockSettings): ColorMoment {
    val taken = settings.moments.map { it.at }.toSet()
    val nextHour = LocalTime.now().hour + 1
    val at = (0 until 24).map { (nextHour + it) % 24 * 60 }.firstOrNull { it !in taken } ?: (nextHour % 24 * 60)
    return ColorMoment(at, CLOCK_COLORS[3], "")
}

/** Snaps to the slider's 0.1 s steps and keeps float error out of the stored range. */
private fun roundSeconds(seconds: Float): Float =
    ((seconds * 10f).roundToInt() / 10f).coerceIn(MIN_ANIMATION_SECONDS, MAX_ANIMATION_SECONDS)

private const val CLOCK_SATURATION = 0.65f
private const val BACKGROUND_SATURATION = 0.6f
private const val BACKGROUND_BRIGHTNESS = 0.18f
