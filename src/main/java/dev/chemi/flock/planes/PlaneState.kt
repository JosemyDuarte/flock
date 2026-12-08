package dev.chemi.flock.planes

import kotlinx.serialization.Serializable

@Serializable
enum class Units(val label: String) { METRIC("km · m"), IMPERIAL("nm · ft") }

/**
 * The plane spotter's stored state. [pinned] fixes the radar's center; when null the radar follows
 * the phone, and [lastFix] is where the phone was last seen, so the radar opens at once.
 */
@Serializable
data class PlaneState(
    val radiusKm: Int = 25,
    val refreshSeconds: Int = 10,
    val units: Units = Units.METRIC,
    val showLabels: Boolean = true,
    val showGrounded: Boolean = false,
    val color: Long = 0xFF69F0AE,
    val pinned: LatLon? = null,
    val lastFix: LatLon? = null,
) {
    init {
        require(radiusKm in RADII_KM)
        require(refreshSeconds in REFRESH_SECONDS)
    }

    val center: LatLon? get() = pinned ?: lastFix
}

val RADII_KM = listOf(10, 25, 50, 100, 200)
val REFRESH_SECONDS = listOf(5, 10, 30, 60)

fun distanceText(km: Double, units: Units): String = when (units) {
    Units.METRIC -> if (km < 10) "%.1f km".format(km) else "%.0f km".format(km)
    Units.IMPERIAL -> "%.0f nm".format(km / KM_PER_NM)
}

/** Altitude above sea level, "ground", or a dash when unknown. */
fun altitudeText(aircraft: Aircraft, units: Units): String = altitudeText(aircraft.altitudeFt, aircraft.onGround, units)

fun altitudeText(feet: Int?, onGround: Boolean, units: Units): String = when {
    onGround -> "ground"
    feet == null -> "—"
    units == Units.METRIC -> "%,d m".format((feet * METERS_PER_FOOT).toInt() / 10 * 10)
    else -> "%,d ft".format(feet)
}

/** Ground speed: km/h in metric, knots in imperial. */
fun speedText(knots: Double, units: Units): String = when (units) {
    Units.METRIC -> "%.0f km/h".format(knots * KM_PER_NM)
    Units.IMPERIAL -> "%.0f kt".format(knots)
}

private const val METERS_PER_FOOT = 0.3048
