package dev.chemi.flock.planes

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** An airport as a flight route names it. [code] is the IATA code, or the ICAO one when there is none. */
data class Airport(val code: String, val name: String, val city: String?, val country: String?)

/** Where a callsign flies from and to. [flight] is the airline's flight number, such as "BA742". */
data class Route(val flight: String?, val airline: String?, val origin: Airport, val destination: Airport) {
    val label: String get() = "${origin.code} → ${destination.code}"
}

/** The airframe behind an aircraft's transponder. */
data class AircraftInfo(val manufacturer: String?, val model: String?, val registration: String?, val owner: String?)

@Serializable
private data class RawAirport(
    @SerialName("iata_code") val iata: String? = null,
    @SerialName("icao_code") val icao: String,
    val name: String,
    val municipality: String? = null,
    @SerialName("country_name") val country: String? = null,
)

@Serializable
private data class RawAirline(val name: String? = null)

@Serializable
private data class RawRoute(
    @SerialName("callsign_iata") val flight: String? = null,
    val airline: RawAirline? = null,
    val origin: RawAirport,
    val destination: RawAirport,
)

@Serializable
private data class RawAircraft(
    val manufacturer: String? = null,
    val type: String? = null,
    val registration: String? = null,
    @SerialName("registered_owner") val owner: String? = null,
)

@Serializable
private data class RawInfo(val aircraft: RawAircraft? = null, val flightroute: RawRoute? = null)

private fun RawAirport.parse() = Airport(iata?.ifBlank { null } ?: icao, name, municipality, country)

private fun RawRoute.parse() = Route(flight, airline?.name, origin.parse(), destination.parse())

/** The `response` object of an adsbdb answer, or null when it is a "not found" string. */
private fun responseObject(body: String): JsonObject? =
    json.decodeFromString<JsonObject>(body)["response"] as? JsonObject

/** Parses an adsbdb `callsign` answer. Null when adsbdb doesn't know the callsign. */
fun parseRoute(body: String): Route? = responseObject(body)?.let {
    json.decodeFromJsonElement(RawInfo.serializer(), it).flightroute?.parse()
}

/** Parses an adsbdb `aircraft` answer into the airframe and, when asked with a callsign, its route. */
fun parseAircraftInfo(body: String): Pair<AircraftInfo?, Route?> {
    val raw = responseObject(body)?.let { json.decodeFromJsonElement(RawInfo.serializer(), it) }
        ?: return null to null
    val info = raw.aircraft?.let { AircraftInfo(it.manufacturer, it.type, it.registration, it.owner) }
    return info to raw.flightroute?.parse()
}

/**
 * The route adsbdb knows for [callsign], or null when it knows none. Blocking; call it off the main
 * thread. Throws [IOException] when the network or the service fails.
 */
fun fetchRoute(callsign: String): Route? = get("callsign/${encode(callsign)}")?.let(::parseRoute)

/** The airframe with ICAO address [hex], and the route for [callsign] if given. Blocking, like [fetchRoute]. */
fun fetchAircraftInfo(hex: String, callsign: String?): Pair<AircraftInfo?, Route?> {
    val query = callsign?.let { "?callsign=${encode(it)}" }.orEmpty()
    return get("aircraft/${encode(hex)}$query")?.let(::parseAircraftInfo) ?: (null to null)
}

/** The body of an adsbdb answer, or null when adsbdb answers 404 (unknown). */
private fun get(path: String): String? {
    val connection = URL("https://api.adsbdb.com/v0/$path").openConnection() as HttpURLConnection
    return try {
        connection.connectTimeout = TIMEOUT_MS
        connection.readTimeout = TIMEOUT_MS
        connection.setRequestProperty("User-Agent", "Flock")
        when (connection.responseCode) {
            HttpURLConnection.HTTP_OK -> connection.inputStream.bufferedReader().use { it.readText() }
            HttpURLConnection.HTTP_NOT_FOUND -> null
            else -> throw IOException("adsbdb answered ${connection.responseCode}")
        }
    } finally {
        connection.disconnect()
    }
}

private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")

private const val TIMEOUT_MS = 10_000

private val json = Json { ignoreUnknownKeys = true }
