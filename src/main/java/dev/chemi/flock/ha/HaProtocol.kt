package dev.chemi.flock.ha

import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Sensor
import kotlin.math.pow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** How Flock reaches Home Assistant. A prototype knob for the transport bakeoff. */
enum class HaTransport { WebSocket, RestPolling }

/**
 * The base URL typed or discovered for Home Assistant, as `scheme://host[:port][/path]` with no
 * trailing slash, or null if [input] is not an http(s) URL. A bare host gets `https://`.
 */
fun normalizeBaseUrl(input: String): String? {
    val trimmed = input.trim()
    if (trimmed.isEmpty()) return null
    val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
    val url = withScheme.trimEnd('/').toHttpUrlOrNull() ?: return null
    return url.toString().trimEnd('/')
}

/**
 * A long-lived access token as pasted or scanned from the QR code Home Assistant shows when it
 * creates one: a JWT, three base64url segments. Null for anything else, such as a URL or a QR code
 * from somewhere other than Home Assistant.
 */
fun accessToken(input: String): String? = input.trim().takeIf { ACCESS_TOKEN.matches(it) }

private val ACCESS_TOKEN = Regex("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")

/** The WebSocket API endpoint of the Home Assistant at [baseUrl] (`https` → `wss`, `http` → `ws`). */
fun webSocketUrl(baseUrl: String): String {
    val base = baseUrl.trimEnd('/')
    val ws = when {
        base.startsWith("https://") -> "wss://" + base.removePrefix("https://")
        base.startsWith("http://") -> "ws://" + base.removePrefix("http://")
        else -> base
    }
    return "$ws/api/websocket"
}

/** The URL Home Assistant advertises over mDNS: TXT `internal_url`, else `base_url`, else https on [host]:[port]. */
fun discoveredUrl(txt: Map<String, String?>, host: String?, port: Int): String? =
    sequenceOf(txt["internal_url"], txt["base_url"], host?.let { "https://$it:$port" })
        .firstNotNullOfOrNull { it?.let(::normalizeBaseUrl) }

/** Client → server messages of the WebSocket API. None is ever logged: [auth] carries the token. */
object HaMessages {
    fun auth(token: String): String = buildJsonObject {
        put("type", "auth")
        put("access_token", token)
    }.toString()

    fun subscribeEntities(id: Int, entityIds: List<String>): String = buildJsonObject {
        put("id", id)
        put("type", "subscribe_entities")
        putJsonArray("entity_ids") { entityIds.forEach { add(JsonPrimitive(it)) } }
    }.toString()

    fun getStates(id: Int): String = buildJsonObject {
        put("id", id)
        put("type", "get_states")
    }.toString()

    fun ping(id: Int): String = buildJsonObject {
        put("id", id)
        put("type", "ping")
    }.toString()
}

/** A server → client message of the WebSocket API, as far as Flock needs to tell them apart. */
sealed interface HaMessage {
    data object AuthRequired : HaMessage

    data object AuthOk : HaMessage

    data class AuthInvalid(val message: String) : HaMessage

    data class Result(val id: Int, val success: Boolean, val result: JsonElement?, val error: String?) : HaMessage

    /** An event of the subscription with [id]; [event] is what [HaMirror.apply] takes. */
    data class Event(val id: Int, val event: JsonElement) : HaMessage

    data class Pong(val id: Int) : HaMessage
}

/** Reads one WebSocket API message, or null for malformed JSON or a message Flock has no use for. */
fun parseMessage(text: String): HaMessage? {
    val obj = try {
        Json.parseToJsonElement(text) as? JsonObject
    } catch (e: SerializationException) {
        null
    } ?: return null
    val id = (obj["id"] as? JsonPrimitive)?.intOrNull
    return when ((obj["type"] as? JsonPrimitive)?.contentOrNull) {
        "auth_required" -> HaMessage.AuthRequired

        "auth_ok" -> HaMessage.AuthOk

        "auth_invalid" -> HaMessage.AuthInvalid((obj["message"] as? JsonPrimitive)?.contentOrNull.orEmpty())

        "result" -> id?.let {
            val error = (obj["error"] as? JsonObject)?.get("message") as? JsonPrimitive
            HaMessage.Result(
                it,
                (obj["success"] as? JsonPrimitive)?.booleanOrNull == true,
                obj["result"],
                error?.contentOrNull,
            )
        }

        "event" -> id?.let { i -> obj["event"]?.let { HaMessage.Event(i, it) } }

        "pong" -> id?.let { HaMessage.Pong(it) }

        else -> null
    }
}

/**
 * The wait before reconnect [attempt] (1 for the first retry): 1 s doubling to at most 30 s, each
 * scaled by a jitter factor in [0.8, 1.2) from [random] in [0, 1), and never above 30 s.
 */
fun backoff(attempt: Int, random: Double): Duration {
    require(attempt >= 1 && random in 0.0..<1.0)
    val nominal = BACKOFF_FIRST * 2.0.pow((attempt - 1).coerceAtMost(16))
    return (nominal.coerceAtMost(BACKOFF_CAP) * (0.8 + 0.4 * random)).coerceAtMost(BACKOFF_CAP)
}

private val BACKOFF_FIRST = 1.seconds
private val BACKOFF_CAP = 30.seconds

/** The wait before the next poll, when a poll meant to run every [period] took [elapsed]. */
fun nextPollDelay(elapsed: Duration, period: Duration): Duration = (period - elapsed).coerceAtLeast(Duration.ZERO)

/**
 * Whether [next] tells more than [last], the latest reading passed on for the same sensor: a value
 * newer than the last, or a change between a value and unavailable. Repeats are not passed on.
 */
fun isNews(last: Reading?, next: Reading): Boolean = when {
    last == null -> true
    next is Reading.Unavailable -> last !is Reading.Unavailable
    last is Reading.Unavailable -> true
    else -> next.at > last.at
}

/** A Home Assistant entity that could feed [sensor], for the settings' entity pickers. */
data class EntityOption(val id: String, val name: String, val sensor: Sensor)

/**
 * The `sensor.*` entities in a `/api/states` response whose `device_class` is `carbon_dioxide` or
 * `temperature`, sorted by name.
 */
fun sensorOptions(states: JsonElement): List<EntityOption> = (states as? JsonArray).orEmpty().mapNotNull { element ->
    val state = element as? JsonObject ?: return@mapNotNull null
    val id = (state["entity_id"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
    if (!id.startsWith("sensor.")) return@mapNotNull null
    val attributes = state["attributes"] as? JsonObject
    val sensor = when ((attributes?.get("device_class") as? JsonPrimitive)?.contentOrNull) {
        "carbon_dioxide" -> Sensor.Co2
        "temperature" -> Sensor.Temperature
        else -> return@mapNotNull null
    }
    val name = (attributes?.get("friendly_name") as? JsonPrimitive)?.contentOrNull ?: id
    EntityOption(id, name, sensor)
}.sortedBy { it.name }
