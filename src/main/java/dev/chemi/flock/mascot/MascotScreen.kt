package dev.chemi.flock.mascot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import dev.chemi.flock.Screen
import dev.chemi.flock.Update
import dev.chemi.flock.ha.HaConfig
import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Signals
import dev.chemi.flock.signals.Thresholds
import dev.chemi.flock.ui.Heading
import dev.chemi.flock.ui.burnInDrift
import dev.chemi.flock.ui.rememberNow
import java.time.Instant
import kotlinx.serialization.Serializable

/**
 * Everything the Mascot screen keeps across restarts: settings only. Signals are not stored; on page
 * start they re-seed from the first readings.
 */
@Serializable
data class MascotState(val ha: HaConfig = HaConfig(), val thresholds: Thresholds = Thresholds())

object MascotScreen : Screen<MascotState>("mascot", "Mascot", MascotState(), MascotState.serializer()) {

    @Composable
    override fun Content(state: MascotState, update: Update<MascotState>, settingsOpen: Boolean) {
        val signals = remember { Signals(Link.Down(Instant.now())) }
        rememberNow()
        Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
            Text(
                face(signals, Instant.now(), state.thresholds).mood.name,
                color = Color.White,
                style = MaterialTheme.typography.displayLarge,
                modifier = Modifier.burnInDrift(),
            )
        }
    }

    @Composable
    override fun Settings(state: MascotState, update: Update<MascotState>) {
        Column {
            Heading("Home Assistant", state.ha.url.ifEmpty { "Not connected" })
        }
    }
}
