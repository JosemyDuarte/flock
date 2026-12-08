package dev.chemi.flock.planes

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.chemi.flock.Screen
import dev.chemi.flock.Update
import dev.chemi.flock.ui.CLOCK_COLORS
import dev.chemi.flock.ui.ChoiceRow
import dev.chemi.flock.ui.ColorPicker
import dev.chemi.flock.ui.FlockTheme
import dev.chemi.flock.ui.Heading
import dev.chemi.flock.ui.SwitchRow
import dev.chemi.flock.ui.burnInDrift
import java.io.IOException
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException

/** A radar of the aircraft around the phone, from adsb.lol's live ADS-B feed. */
object PlaneScreen : Screen<PlaneState>("planes", "Plane spotter", PlaneState(), PlaneState.serializer()) {

    @Composable
    override fun Content(state: PlaneState, update: Update<PlaneState>, settingsOpen: Boolean) {
        FollowPhone(state, update)
        val feed = rememberFeed(state.center, state.radiusKm, state.refreshSeconds)
        val shown = if (state.showGrounded) feed.aircraft else feed.aircraft.filterNot { it.onGround }
        val color = Color(state.color)
        val listed = shown.take(LIST_SIZE)
        LookUpRoutes(listed.mapNotNull { it.callsign })
        var selectedId by remember { mutableStateOf<String?>(null) }
        val selected = shown.find { it.id == selectedId }

        Row(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .burnInDrift()
                .windowInsetsPadding(WindowInsets.displayCutout)
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            Radar(shown, selected, state, color, Modifier.fillMaxHeight().aspectRatio(1f))
            val side = Modifier.weight(1f).fillMaxHeight()
            if (selected != null) {
                FlightDetails(selected, state.units, color, side) { selectedId = null }
            } else {
                AircraftList(feed, shown.size, listed, state, color, side) { selectedId = it.id }
            }
        }
    }

    @Composable
    override fun Settings(state: PlaneState, update: Update<PlaneState>) {
        FlockTheme(accent = Color(state.color)) {
            Column {
                Heading("Range", if (state.units == Units.METRIC) "Kilometers" else "Nautical miles")
                ChoiceRow(RADII_KM, state.radiusKm, {
                    distanceText(it.toDouble(), state.units).substringBefore(' ')
                }) { km ->
                    update { it.copy(radiusKm = km) }
                }
                Heading("Refresh every")
                ChoiceRow(REFRESH_SECONDS, state.refreshSeconds, {
                    "$it s"
                }) { s -> update { it.copy(refreshSeconds = s) } }
                Heading("Units")
                ChoiceRow(Units.entries, state.units, { it.label }) { u -> update { it.copy(units = u) } }
                Spacer(Modifier.height(8.dp))
                SwitchRow("Label planes on the radar", state.showLabels) { on -> update { it.copy(showLabels = on) } }
                SwitchRow("Show planes on the ground", state.showGrounded) { on ->
                    update { it.copy(showGrounded = on) }
                }

                Heading("Location", "Sent to adsb.lol to find the planes around it")
                SwitchRow("Follow the phone", state.pinned == null) { follow ->
                    update { it.copy(pinned = if (follow) null else it.lastFix ?: DEFAULT_PIN) }
                }
                state.pinned?.let { pin -> PinFields(pin) { moved -> update { it.copy(pinned = moved) } } }

                Heading("Color")
                ColorPicker(
                    presets = CLOCK_COLORS,
                    color = state.color,
                    onPick = { picked -> update { it.copy(color = picked) } },
                    saturation = 0.65f,
                    brightness = 1f,
                )
            }
        }
    }
}

/** What the radar shows: the latest aircraft and a line on how fresh they are. */
private data class Feed(val aircraft: List<Aircraft>, val status: String, val located: Boolean)

/** Asks for location once, then records a fresh fix every few minutes while following the phone. */
@Composable
private fun FollowPhone(state: PlaneState, update: Update<PlaneState>) {
    if (state.pinned != null) return
    val context = LocalContext.current
    var granted by remember { mutableStateOf(hasLocationPermission(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(granted, lifecycle) {
        if (!granted) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val fix = currentLocation(context)
                if (fix != null) update { it.copy(lastFix = fix) }
                delay(if (fix != null) FIX_PERIOD_MS else FIX_RETRY_MS)
            }
        }
    }
}

/** Polls adsb.lol around [center] every [refreshSeconds] while the page is on screen. */
@Composable
private fun rememberFeed(center: LatLon?, radiusKm: Int, refreshSeconds: Int): Feed {
    var feed by remember {
        mutableStateOf(Feed(emptyList(), "Waiting for a location. Tap to pin one in settings.", located = false))
    }
    val latest by rememberUpdatedState(feed)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(center, radiusKm, refreshSeconds, lifecycle) {
        if (center == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                feed = try {
                    val aircraft = withContext(Dispatchers.IO) { fetchAircraft(center, radiusKm) }
                    Feed(aircraft, "Live from adsb.lol", located = true)
                } catch (e: IOException) {
                    latest.copy(status = "Can't reach adsb.lol, retrying", located = true)
                } catch (e: SerializationException) {
                    latest.copy(status = "adsb.lol sent something unexpected", located = true)
                }
                delay(refreshSeconds * 1000L)
            }
        }
    }
    return feed
}

@Composable
private fun AircraftList(
    feed: Feed,
    count: Int,
    listed: List<Aircraft>,
    state: PlaneState,
    color: Color,
    modifier: Modifier,
    onTap: (Aircraft) -> Unit,
) {
    Column(modifier) {
        Text(headline(feed, count, state), color = color, style = MaterialTheme.typography.titleLarge)
        Text(feed.status, color = color.copy(alpha = 0.6f), style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(12.dp))
        listed.forEach { plane -> AircraftRow(plane, state.units, color) { onTap(plane) } }
    }
}

private fun headline(feed: Feed, count: Int, state: PlaneState): String = when {
    !feed.located -> "Plane spotter"
    count == 0 -> "Clear skies"
    count == 1 -> "1 plane within ${distanceText(state.radiusKm.toDouble(), state.units)}"
    else -> "$count planes within ${distanceText(state.radiusKm.toDouble(), state.units)}"
}

/**
 * Routes by callsign, as adsbdb reported them: a null value means adsbdb doesn't know the callsign,
 * a missing key that it hasn't been asked. Kept for the whole process, since a callsign flies one
 * route a day and swiping back to the radar should not ask again.
 */
private val routes = mutableStateMapOf<String, Route?>()

/** Asks adsbdb for the route of each of [callsigns] not yet asked about. A failed lookup is retried when the list changes. */
@Composable
private fun LookUpRoutes(callsigns: List<String>) {
    LaunchedEffect(callsigns) {
        for (callsign in callsigns) {
            if (callsign in routes) continue
            try {
                routes[callsign] = withContext(Dispatchers.IO) { fetchRoute(callsign) }
            } catch (e: IOException) {
                return@LaunchedEffect
            } catch (e: SerializationException) {
                routes[callsign] = null
            }
        }
    }
}

/** The route when known ("LHR → HER"), else the callsign, registration or ICAO address. */
private fun Aircraft.title(): String = callsign?.let { routes[it] }?.label ?: callsign ?: registration ?: id.uppercase()

@Composable
private fun AircraftRow(aircraft: Aircraft, units: Units, color: Color, onTap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onTap).padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            aircraft.title(),
            color = color,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(124.dp),
        )
        Text(
            aircraft.type.orEmpty(),
            color = color.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(56.dp),
        )
        Text(
            altitudeText(aircraft, units),
            color = color.copy(alpha = 0.7f),
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        Text(distanceText(aircraft.distanceKm, units), color = color, style = MaterialTheme.typography.bodyMedium)
    }
}

/**
 * Everything known about one aircraft: its route and airline, the airframe from adsbdb, and what
 * its transponder says now. A tap anywhere on it goes back to the list.
 */
@Composable
private fun FlightDetails(aircraft: Aircraft, units: Units, color: Color, modifier: Modifier, onClose: () -> Unit) {
    var info by remember(aircraft.id) { mutableStateOf<AircraftInfo?>(null) }
    LaunchedEffect(aircraft.id) {
        try {
            val (airframe, route) = withContext(Dispatchers.IO) { fetchAircraftInfo(aircraft.id, aircraft.callsign) }
            info = airframe
            aircraft.callsign?.let { if (route != null || it !in routes) routes[it] = route }
        } catch (e: IOException) {
            // The transponder data below still shows; the airframe is a nice-to-have.
        } catch (e: SerializationException) {
        }
    }
    val route = aircraft.callsign?.let { routes[it] }
    val dim = color.copy(alpha = 0.7f)
    Column(modifier.clickable(onClick = onClose), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            listOfNotNull(route?.flight ?: aircraft.callsign, route?.airline).joinToString(" · ").ifEmpty {
                aircraft.title()
            },
            color = dim,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (route != null) {
            Text(route.label, color = color, style = MaterialTheme.typography.displaySmall)
            AirportLine("From", route.origin, dim)
            AirportLine("To", route.destination, dim)
        } else {
            Text(aircraft.title(), color = color, style = MaterialTheme.typography.displaySmall)
            Text("Route unknown", color = dim, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(8.dp))
        val airframe = listOfNotNull(
            info?.manufacturer,
            info?.model ?: aircraft.type,
        ).joinToString(" ").ifEmpty { null }
        val registration = info?.registration ?: aircraft.registration
        Text(
            listOfNotNull(airframe, registration).joinToString(" · ").ifEmpty { "Aircraft ${aircraft.id.uppercase()}" },
            color = color,
            style = MaterialTheme.typography.bodyLarge,
        )
        info?.owner?.let { Text("Operated by $it", color = dim, style = MaterialTheme.typography.bodyMedium) }
        Spacer(Modifier.height(8.dp))
        Text(
            listOfNotNull(
                altitudeText(aircraft, units),
                aircraft.speedKt?.let { speedText(it, units) },
                aircraft.trackDeg?.let { "heading %03.0f°".format(it) },
                "${distanceText(aircraft.distanceKm, units)} away",
            ).joinToString(" · "),
            color = color,
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.weight(1f))
        Text("Tap to go back", color = color.copy(alpha = 0.4f), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun AirportLine(direction: String, airport: Airport, color: Color) {
    val place = listOfNotNull(airport.city, airport.country).joinToString(", ")
    Text(
        "$direction ${airport.name}" + if (place.isEmpty()) "" else " · $place",
        color = color,
        style = MaterialTheme.typography.bodyMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Range rings, north up, with the observer at the center and each aircraft pointing along its track. */
@Composable
private fun Radar(aircraft: List<Aircraft>, selected: Aircraft?, state: PlaneState, color: Color, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    Box(modifier) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = min(size.width, size.height) / 2f - 4.dp.toPx()
            val c = center
            for (ring in 1..RINGS) {
                drawCircle(color.copy(alpha = 0.22f), radius * ring / RINGS, c, style = Stroke(1.dp.toPx()))
            }
            drawLine(color.copy(alpha = 0.12f), Offset(c.x, c.y - radius), Offset(c.x, c.y + radius), 1.dp.toPx())
            drawLine(color.copy(alpha = 0.12f), Offset(c.x - radius, c.y), Offset(c.x + radius, c.y), 1.dp.toPx())
            label(measurer, "N", Offset(c.x + 6.dp.toPx(), c.y - radius), color.copy(alpha = 0.6f))
            val rangeText = distanceText(state.radiusKm.toDouble(), state.units)
            label(measurer, rangeText, Offset(c.x + radius * 0.72f, c.y + radius * 0.72f), color.copy(alpha = 0.5f))
            drawCircle(color, 3.dp.toPx(), c)

            for (plane in aircraft) {
                val r = radius * (plane.distanceKm / state.radiusKm).toFloat()
                if (r > radius) continue
                val angle = Math.toRadians(plane.bearingDeg)
                val at = Offset(c.x + r * sin(angle).toFloat(), c.y - r * cos(angle).toFloat())
                drawPlane(at, plane.trackDeg, color)
                if (plane.id == selected?.id) drawCircle(color, 12.dp.toPx(), at, style = Stroke(1.5.dp.toPx()))
                if (state.showLabels || plane.id == selected?.id) {
                    label(measurer, plane.title(), at + Offset(8.dp.toPx(), 4.dp.toPx()), color.copy(alpha = 0.85f))
                }
            }
        }
    }
}

private fun DrawScope.drawPlane(at: Offset, trackDeg: Double?, color: Color) {
    if (trackDeg == null) {
        drawCircle(color, 3.dp.toPx(), at)
        return
    }
    val s = 7.dp.toPx()
    val arrow = Path().apply {
        moveTo(at.x, at.y - s)
        lineTo(at.x + s * 0.6f, at.y + s * 0.7f)
        lineTo(at.x, at.y + s * 0.3f)
        lineTo(at.x - s * 0.6f, at.y + s * 0.7f)
        close()
    }
    rotate(trackDeg.toFloat(), pivot = at) { drawPath(arrow, color) }
}

private fun DrawScope.label(measurer: TextMeasurer, text: String, at: Offset, color: Color) {
    drawText(measurer, text, at, TextStyle(color = color, fontSize = 11.sp), softWrap = false)
}

/** Latitude and longitude fields for a pinned center; a change applies once both parse. */
@Composable
private fun PinFields(pin: LatLon, onMove: (LatLon) -> Unit) {
    var lat by remember { mutableStateOf("%.4f".format(java.util.Locale.ROOT, pin.lat)) }
    var lon by remember { mutableStateOf("%.4f".format(java.util.Locale.ROOT, pin.lon)) }
    fun apply() {
        val la = lat.toDoubleOrNull() ?: return
        val lo = lon.toDoubleOrNull() ?: return
        if (la in -90.0..90.0 && lo in -180.0..180.0) onMove(LatLon(la, lo))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            lat,
            {
                lat = it
                apply()
            },
            label = { Text("Latitude") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            lon,
            {
                lon = it
                apply()
            },
            label = { Text("Longitude") },
            singleLine = true,
            modifier = Modifier.weight(1f),
        )
    }
}

private val DEFAULT_PIN = LatLon(51.4700, -0.4543)
private const val RINGS = 3
private const val LIST_SIZE = 8
private const val FIX_PERIOD_MS = 5 * 60_000L
private const val FIX_RETRY_MS = 15_000L
