package dev.chemi.flock

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.chemi.flock.ui.Heading

/** The order of the screens and which ones the swipe passes through. */
@Composable
fun AppSettingsPanel(settings: AppSettings, registry: List<String>, update: Update<AppSettings>) {
    val slots = settings.arrange(registry)
    val shownCount = slots.count { it.visible }
    Heading("Order", "Swipe left and right to move between screens")
    slots.forEachIndexed { i, slot ->
        val title = SCREENS.first { it.id == slot.id }.title
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.run { if (slot.visible) onSurface else onSurfaceVariant },
                modifier = Modifier.weight(1f).padding(start = 4.dp),
            )
            IconButton(onClick = { update { it.moved(slot.id, -1, registry) } }, enabled = i > 0) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Move $title earlier")
            }
            IconButton(onClick = { update { it.moved(slot.id, 1, registry) } }, enabled = i < slots.lastIndex) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Move $title later")
            }
            Switch(
                checked = slot.visible,
                onCheckedChange = { on -> update { it.withVisible(slot.id, on, registry) } },
                // The last shown screen can't be hidden.
                enabled = !(slot.visible && shownCount == 1),
            )
        }
    }
    Heading("Gestures")
    Text(
        "Tap a screen for its settings. Press and hold anywhere for this panel.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
