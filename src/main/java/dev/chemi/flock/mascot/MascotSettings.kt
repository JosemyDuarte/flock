package dev.chemi.flock.mascot

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import dev.chemi.flock.Update
import dev.chemi.flock.ha.EntityOption
import dev.chemi.flock.ha.HaEntities
import dev.chemi.flock.ha.HaTransport
import dev.chemi.flock.ha.TokenStore
import dev.chemi.flock.ha.accessToken
import dev.chemi.flock.ha.discoverHomeAssistant
import dev.chemi.flock.ha.fetchSensorOptions
import dev.chemi.flock.ha.haHttp
import dev.chemi.flock.ha.normalizeBaseUrl
import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Sensor
import dev.chemi.flock.signals.Thresholds
import dev.chemi.flock.ui.ChoiceRow
import dev.chemi.flock.ui.FlockTheme
import dev.chemi.flock.ui.Heading
import dev.chemi.flock.ui.Stepper
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The settings panel's line about the connection. */
fun linkStatus(link: Link?): String = when (link) {
    null -> "Not connected"
    is Link.Up -> "Connected"
    is Link.Down -> link.reason ?: "Disconnected"
}

/** [this] after [change], or unchanged if the change would break a [Thresholds] invariant. */
fun Thresholds.edited(change: Thresholds.() -> Thresholds): Thresholds = try {
    change()
} catch (e: IllegalArgumentException) {
    this
}

private val MASCOT_ACCENT = Color(0xFF8FE3B5)
private const val CO2_STEP = 50
private const val TENTHS_STEP = 5

@Composable
internal fun MascotSettings(state: MascotState, update: Update<MascotState>) {
    val context = LocalContext.current
    val tokens = remember { TokenStore(context) }
    val revision = MascotLive.tokenRevision
    val tokenSet = remember(revision) { tokens.isSet }
    var options by remember { mutableStateOf<List<EntityOption>>(emptyList()) }
    val connected = MascotLive.link is Link.Up
    LaunchedEffect(state.ha.url, revision, connected) {
        if (!connected) return@LaunchedEffect
        val token = withContext(Dispatchers.Default) { tokens.load() } ?: return@LaunchedEffect
        fetchSensorOptions(haHttp, state.ha.url, token)?.let { options = it }
    }
    fun changeThresholds(change: Thresholds.() -> Thresholds) =
        update { it.copy(thresholds = it.thresholds.edited(change)) }

    FlockTheme(accent = MASCOT_ACCENT) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Heading("Home Assistant", linkStatus(MascotLive.link))
            UrlField(state.ha.url) { url -> update { it.copy(ha = it.ha.copy(url = url)) } }
            TokenField(
                tokenSet = tokenSet,
                onSave = {
                    tokens.save(it)
                    MascotLive.tokenRevision++
                },
                onClear = {
                    tokens.clear()
                    MascotLive.tokenRevision++
                },
            )

            Heading("Sensors", if (options.isEmpty()) "Type an entity id, or connect to pick one" else null)
            val entities = state.ha.entities
            fun pickEntities(change: (String) -> HaEntities): (String) -> Unit =
                { id -> update { it.copy(ha = it.ha.copy(entities = change(id))) } }
            val co2Options = options.filter { it.sensor == Sensor.Co2 }
            val temperatureOptions = options.filter { it.sensor == Sensor.Temperature }
            EntityField("CO₂ entity", entities.co2, co2Options, pickEntities { entities.copy(co2 = it) })
            EntityField(
                "Temperature entity",
                entities.temperature,
                temperatureOptions,
                pickEntities {
                    entities.copy(temperature = it)
                },
            )

            Heading("Transport", "A prototype setting for comparing the two")
            ChoiceRow(HaTransport.entries, state.transport, ::transportLabel) { t -> update { it.copy(transport = t) } }

            Heading("Air", "CO₂ levels where the mascot starts to struggle")
            val t = state.thresholds
            val stuffy = t.stuffyAt.roundToInt()
            val drowsy = t.drowsyAt.roundToInt()
            val gasping = t.gaspingAt.roundToInt()
            Stepper("Stuffy at", stuffy, 400..drowsy - CO2_STEP, "ppm", { v ->
                changeThresholds { copy(stuffyAt = v.toDouble()) }
            }, step = CO2_STEP)
            Stepper("Drowsy at", drowsy, stuffy + CO2_STEP..gasping - CO2_STEP, "ppm", { v ->
                changeThresholds { copy(drowsyAt = v.toDouble()) }
            }, step = CO2_STEP)
            Stepper("Gasping at", gasping, drowsy + CO2_STEP..5000, "ppm", { v ->
                changeThresholds { copy(gaspingAt = v.toDouble()) }
            }, step = CO2_STEP)

            Heading("Temperature")
            val cold = (t.coldBelow * 10).roundToInt()
            val hot = (t.hotAbove * 10).roundToInt()
            Stepper("Cold below", cold, 100..hot - TENTHS_STEP, "°C", { v ->
                changeThresholds { copy(coldBelow = v / 10.0) }
            }, step = TENTHS_STEP, display = celsius(cold))
            Stepper("Hot above", hot, cold + TENTHS_STEP..350, "°C", { v ->
                changeThresholds { copy(hotAbove = v / 10.0) }
            }, step = TENTHS_STEP, display = celsius(hot))
        }
    }
}

private fun transportLabel(transport: HaTransport) = when (transport) {
    HaTransport.WebSocket -> "WebSocket"
    HaTransport.RestPolling -> "REST polling"
}

private fun celsius(tenths: Int) = String.format(Locale.ROOT, "%.1f °C", tenths / 10.0)

/**
 * A one-line text field that commits its text with [onCommit] on Done or when it loses focus, and
 * only if [parse] accepts it; otherwise it shows [invalid]. Committing on each keystroke would
 * reconnect on every letter of a URL.
 */
@Composable
private fun CommitField(
    label: String,
    value: String,
    keyboardType: KeyboardType,
    parse: (String) -> String?,
    invalid: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    onCommit: (String) -> Unit,
) {
    var text by remember(value) { mutableStateOf(value) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val parsed = parse(text)
    fun commit() {
        if (parsed != null && parsed != value) onCommit(parsed)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        isError = text.isNotBlank() && parsed == null,
        supportingText = if (text.isNotBlank() && parsed == null) ({ Text(invalid) }) else null,
        trailingIcon = trailing,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            imeAction = ImeAction.Done,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onDone = {
            commit()
            focus.clearFocus()
        }),
        modifier = modifier.fillMaxWidth().onFocusChanged {
            if (focused && !it.isFocused) commit()
            focused = it.isFocused
        },
    )
}

@Composable
private fun UrlField(url: String, onCommit: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var searching by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    CommitField("URL", url, KeyboardType.Uri, ::normalizeBaseUrl, "Not an http(s) URL", onCommit = onCommit)
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(
            onClick = {
                searching = true
                note = null
                scope.launch {
                    val found = discoverHomeAssistant(context)
                    searching = false
                    if (found != null) onCommit(found) else note = "No Home Assistant found on this network"
                }
            },
            enabled = !searching,
        ) { Text(if (searching) "Searching…" else "Find on network") }
        note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/**
 * Write-only: a saved token is never shown again, only whether one is set. It is pasted, or scanned
 * from the QR code Home Assistant shows beside a new long-lived token, with Google's code scanner,
 * which needs no camera permission and returns only the scanned text.
 */
@Composable
private fun TokenField(tokenSet: Boolean, onSave: (String) -> Unit, onClear: () -> Unit) {
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val parsed = accessToken(text)
    fun save() {
        val token = parsed ?: return
        onSave(token)
        text = ""
        note = null
        focus.clearFocus()
    }
    fun scan() {
        note = null
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(context, options).startScan()
            .addOnSuccessListener { barcode ->
                val token = barcode.rawValue?.let(::accessToken)
                if (token != null) onSave(token) else note = "That QR code is not an access token"
            }
            .addOnFailureListener { note = "The scanner is not available on this phone" }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(if (tokenSet) "Access token: saved" else "Access token: not set") },
        placeholder = { Text("Paste a long-lived access token") },
        singleLine = true,
        isError = text.isNotBlank() && parsed == null,
        supportingText = if (text.isNotBlank() && parsed == null) ({ Text("Not an access token") }) else null,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            imeAction = ImeAction.Done,
            autoCorrectEnabled = false,
        ),
        keyboardActions = KeyboardActions(onDone = { save() }),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = ::save, enabled = parsed != null) { Text("Save token") }
        FilledTonalButton(onClick = ::scan) { Text("Scan QR") }
        TextButton(onClick = onClear, enabled = tokenSet) { Text("Clear") }
        Text(note ?: if (tokenSet) "Saved" else "Not set", style = MaterialTheme.typography.bodySmall)
    }
}

/** An entity id, typed or picked from [options] once Home Assistant has listed them. */
@Composable
private fun EntityField(label: String, id: String, options: List<EntityOption>, onCommit: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        CommitField(
            label,
            id,
            KeyboardType.Ascii,
            parse = { text -> text.trim().takeIf { ENTITY_ID.matches(it) } },
            invalid = "Like sensor.office_co2",
            trailing = if (options.isEmpty()) {
                null
            } else {
                { TextButton(onClick = { open = true }) { Text("Pick") } }
            },
            onCommit = onCommit,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text("${option.name}\n${option.id}", style = MaterialTheme.typography.bodySmall) },
                    onClick = {
                        open = false
                        onCommit(option.id)
                    },
                )
            }
        }
    }
}

private val ENTITY_ID = Regex("[a-z0-9_]+\\.[a-z0-9_]+")
