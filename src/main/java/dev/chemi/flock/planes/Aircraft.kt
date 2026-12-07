package dev.chemi.flock.planes

import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** A point on Earth in degrees. */
@Serializable
data class LatLon(val lat: Double, val lon: Double) {
    init {
        require(lat in -90.0..90.0 && lon in -180.0..180.0)
    }
}

/**
 * One aircraft seen from the observer. [distanceKm] and [bearingDeg] (clockwise from north) place
 * it on the radar. [altitudeFt], above sea level, is null on the ground or when unknown; [trackDeg] is null when unknown.
 */
data class Aircraft(
    val id: String,
    val callsign: String?,
    val type: String?,
    val registration: String?,
    val altitudeFt: Int?,
    val onGround: Boolean,
    val speedKt: Double?,
    val trackDeg: Double?,
    val distanceKm: Double,
    val bearingDeg: Double,
)

/** The adsb.lol response, as far as Flock reads it. */
@Serializable
private data class Response(val ac: List<Raw> = emptyList())

@Serializable
private data class Raw(
    val hex: String,
    val flight: String? = null,
    val t: String? = null,
    val r: String? = null,
    // A number of feet, or the string "ground".
    @SerialName("alt_baro") val altBaro: JsonElement? = null,
    // GPS altitude; unlike the barometric one it doesn't go negative on high-pressure days.
    @SerialName("alt_geom") val altGeom: Int? = null,
    val gs: Double? = null,
    val track: Double? = null,
    val dst: Double? = null,
    val dir: Double? = null,
)

/** Parses an adsb.lol `point` response. Aircraft without a position are dropped. */
fun parseAircraft(body: String): List<Aircraft> = json.decodeFromString<Response>(body).ac.mapNotNull { raw ->
    val distanceNm = raw.dst ?: return@mapNotNull null
    Aircraft(
        id = raw.hex,
        callsign = raw.flight?.trim()?.ifEmpty { null },
        type = raw.t,
        registration = raw.r,
        altitudeFt = raw.altGeom ?: raw.altBaro?.jsonPrimitive?.intOrNull,
        onGround = raw.altBaro?.jsonPrimitive?.content == "ground",
        speedKt = raw.gs,
        trackDeg = raw.track,
        distanceKm = distanceNm * KM_PER_NM,
        bearingDeg = raw.dir ?: 0.0,
    )
}.sortedBy { it.distanceKm }

/**
 * Every aircraft adsb.lol knows within [radiusKm] of [at]. Blocking; call it off the main thread.
 * Throws [java.io.IOException] when the network or the service fails.
 */
fun fetchAircraft(at: LatLon, radiusKm: Int): List<Aircraft> {
    val radiusNm = (radiusKm / KM_PER_NM).toInt().coerceIn(1, MAX_RADIUS_NM)
    val url = URL(String.format(Locale.ROOT, "https://api.adsb.lol/v2/point/%.4f/%.4f/%d", at.lat, at.lon, radiusNm))
    val connection = url.openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "Flock")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) {
            throw java.io.IOException("adsb.lol answered ${connection.responseCode}")
        }
        parseAircraft(connection.inputStream.bufferedReader().use { it.readText() })
    } finally {
        connection.disconnect()
    }
}

const val KM_PER_NM = 1.852
private const val MAX_RADIUS_NM = 250
private const val TIMEOUT_MS = 10_000

private val json = Json { ignoreUnknownKeys = true }
