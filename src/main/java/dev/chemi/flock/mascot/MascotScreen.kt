package dev.chemi.flock.mascot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.chemi.flock.Screen
import dev.chemi.flock.Update
import dev.chemi.flock.ui.Heading
import dev.chemi.flock.ui.SwitchRow
import dev.chemi.flock.ui.burnInDrift
import kotlinx.serialization.Serializable

/** Everything the Mascot screen keeps across restarts. */
@Serializable
data class MascotState(val big: Boolean = true)

object MascotScreen : Screen<MascotState>("mascot", "Mascot", MascotState(), MascotState.serializer()) {

    @Composable
    override fun Content(state: MascotState, update: Update<MascotState>, settingsOpen: Boolean) {
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(
                "Mascot",
                color = Color.White,
                style = if (state.big) MaterialTheme.typography.displayLarge else MaterialTheme.typography.titleLarge,
                modifier = Modifier.burnInDrift(),
            )
        }
    }

    @Composable
    override fun Settings(state: MascotState, update: Update<MascotState>) {
        Column {
            Heading("Text")
            SwitchRow("Big", state.big) { on -> update { it.copy(big = on) } }
        }
    }
}
