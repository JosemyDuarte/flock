package dev.chemi.flock.mascot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chemi.flock.Screen
import dev.chemi.flock.Update
import dev.chemi.flock.ha.HaConfig
import dev.chemi.flock.ha.HaTransport
import dev.chemi.flock.ha.TokenStore
import dev.chemi.flock.ha.haHttp
import dev.chemi.flock.ha.haObservations
import dev.chemi.flock.ha.logHa
import dev.chemi.flock.ha.networkAvailable
import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Signals
import dev.chemi.flock.signals.Thresholds
import dev.chemi.flock.ui.burnInDrift
import dev.chemi.flock.ui.rememberNow
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * Everything the Mascot screen keeps across restarts: settings only. Signals are not stored; on page
 * start they re-seed from the first readings. The access token lives in [TokenStore], not here.
 * [transport] is a prototype knob for the WebSocket vs REST bakeoff.
 */
@Serializable
data class MascotState(
    val ha: HaConfig = HaConfig(),
    val thresholds: Thresholds = Thresholds(),
    val transport: HaTransport = HaTransport.WebSocket,
)

/** What the page and its settings panel share while the process lives. Never stored. */
internal object MascotLive {
    /** The link as the page last saw it, for the settings' status line; null before the page ran. */
    var link by mutableStateOf<Link?>(null)

    /** Bumped on every token save or clear, so the page reconnects with the new token. */
    var tokenRevision by mutableIntStateOf(0)
}

object MascotScreen : Screen<MascotState>("mascot", "Mascot", MascotState(), MascotState.serializer()) {

    @Composable
    override fun Content(state: MascotState, update: Update<MascotState>, settingsOpen: Boolean) {
        val context = LocalContext.current
        val tokens = remember { TokenStore(context) }
        val thresholds by rememberUpdatedState(state.thresholds)
        var signals by remember { mutableStateOf(Signals(Link.Down(Instant.now()))) }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(state.ha, state.transport, MascotLive.tokenRevision, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                val token = withContext(Dispatchers.Default) { tokens.load() }
                val missing = when {
                    state.ha.url.isBlank() -> "No Home Assistant URL"
                    token == null -> "No access token"
                    else -> null
                }
                signals = Signals(Link.Down(Instant.now(), missing))
                MascotLive.link = signals.link
                if (missing != null || token == null) return@repeatOnLifecycle
                haObservations(state.ha, token, state.transport, haHttp, networkAvailable(context), ::logHa).collect {
                    signals = signals.apply(it, thresholds)
                    if (it is Link) MascotLive.link = it
                }
            }
        }
        rememberNow()
        val felt = remember(context) { phoneFelt(context) }
        MascotFace(
            face(signals, Instant.now(), state.thresholds),
            Modifier.fillMaxSize().background(Color.Black).burnInDrift(),
            felt,
        )
    }

    @Composable
    override fun Settings(state: MascotState, update: Update<MascotState>) = MascotSettings(state, update)
}
