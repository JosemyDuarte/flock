package dev.chemi.flock.ha

import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Sensor
import java.math.BigDecimal
import java.time.Instant
import java.time.OffsetDateTime
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** The Home Assistant entities that measure each [Sensor]. */
@Serializable
data class HaEntities(
    val co2: String = "sensor.j_office_co2",
    val temperature: String = "sensor.thermometer_j_office_temperature",
) {
    val ids: List<String> get() = listOf(co2, temperature)

    fun sensorOf(entityId: String): Sensor? = when (entityId) {
        co2 -> Sensor.Co2
        temperature -> Sensor.Temperature
        else -> null
    }
}

/** Where Home Assistant is and what to read from it. The access token is not stored here. */
@Serializable
data class HaConfig(val url: String = "", val entities: HaEntities = HaEntities())

/**
 * Parses the `result` of a WebSocket `get_states` (or the body of REST `/api/states`) into readings
 * for the configured entities. Each reading's time is `last_reported`, else `last_updated`, else
 * `last_changed`: the newest moment Home Assistant vouched for the value.
 */
fun parseStates(states: JsonElement, entities: HaEntities): List<Reading> =
    (states as? JsonArray).orEmpty().mapNotNull { element ->
        val state = element as? JsonObject ?: return@mapNotNull null
        val sensor = state.string("entity_id")?.let(entities::sensorOf) ?: return@mapNotNull null
        reading(sensor, state.string("state"), state.unit(), state.time() ?: return@mapNotNull null)
    }

/**
 * Parses an `/api/history/period` response fetched with `minimal_response`: one array per entity,
 * where only the first row carries `entity_id` and `attributes`, so that row's unit applies to all.
 */
fun parseHistory(history: JsonElement, entities: HaEntities): List<Reading> =
    (history as? JsonArray).orEmpty().flatMap { series ->
        val rows = (series as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val first = rows.firstOrNull() ?: return@flatMap emptyList()
        val sensor = first.string("entity_id")?.let(entities::sensorOf) ?: return@flatMap emptyList()
        val unit = first.unit()
        rows.mapNotNull { row -> reading(sensor, row.string("state"), unit, row.time() ?: return@mapNotNull null) }
    }

/** What Home Assistant last told a `subscribe_entities` subscription about one entity. */
data class EntityState(
    val state: String,
    val attributes: JsonObject,
    val lastChanged: Instant,
    val lastUpdated: Instant,
)

/**
 * The configured entities as a `subscribe_entities` subscription has described them so far. Its
 * events are compressed: `a` adds whole entities, `c` sends only what changed, `r` removes. Feed
 * each event's `event` object to [apply].
 */
data class HaMirror(val entities: HaEntities, val states: Map<String, EntityState> = emptyMap()) {

    /**
     * The mirror after [event], and a reading for each configured entity it added, changed or
     * removed. A reading's time is the entity's `last_updated` (`lu`, which Home Assistant omits when
     * it equals `last_changed`, `lc`). A change that moves `lc` carries no `lu` and moves both; a
     * change with only `lu` (attributes or a re-report) keeps `lc`. A removed entity reads as
     * unavailable at [receivedAt], as the event has no time.
     */
    fun apply(event: JsonElement, receivedAt: Instant): Pair<HaMirror, List<Reading>> {
        val event = event as? JsonObject ?: return this to emptyList()
        val next = states.toMutableMap()
        val readings = mutableListOf<Reading>()

        for ((id, element) in event.obj("a").orEmpty()) {
            val sensor = entities.sensorOf(id) ?: continue
            val added = element as? JsonObject ?: continue
            val lastChanged = added.epoch("lc") ?: continue
            val state = EntityState(
                state = added.string("s") ?: continue,
                attributes = added.obj("a") ?: JsonObject(emptyMap()),
                lastChanged = lastChanged,
                lastUpdated = added.epoch("lu") ?: lastChanged,
            )
            next[id] = state
            readings += state.reading(sensor)
        }

        for ((id, element) in event.obj("c").orEmpty()) {
            val sensor = entities.sensorOf(id) ?: continue
            val old = next[id] ?: continue
            val diff = element as? JsonObject ?: continue
            val plus = diff.obj("+") ?: JsonObject(emptyMap())
            val removed = (diff.obj("-")?.get("a") as? JsonArray).orEmpty().mapNotNull { it.content() }.toSet()
            val changed = plus.epoch("lc")
            val state = EntityState(
                state = plus.string("s") ?: old.state,
                attributes = JsonObject(old.attributes + plus.obj("a").orEmpty() - removed),
                lastChanged = changed ?: old.lastChanged,
                lastUpdated = changed ?: plus.epoch("lu") ?: old.lastUpdated,
            )
            next[id] = state
            readings += state.reading(sensor)
        }

        for (id in (event["r"] as? JsonArray).orEmpty().mapNotNull { it.content() }) {
            val sensor = entities.sensorOf(id) ?: continue
            next.remove(id)
            readings += Reading.Unavailable(sensor, receivedAt)
        }

        return copy(states = next) to readings
    }

    private fun EntityState.reading(sensor: Sensor): Reading =
        reading(sensor, state, attributes.string("unit_of_measurement"), lastUpdated)
}

/**
 * Converts a value in each accepted unit to Flock's unit for the sensor. A unit missing here makes the
 * reading unavailable rather than wrong.
 */
private val UNITS: Map<Sensor, Map<String, (Double) -> Double>> = mapOf(
    Sensor.Co2 to mapOf("ppm" to { it }),
    Sensor.Temperature to mapOf("°C" to { it }, "°F" to { (it - 32.0) * 5.0 / 9.0 }),
)

private fun reading(sensor: Sensor, state: String?, unit: String?, at: Instant): Reading {
    val value = state?.toDoubleOrNull()?.takeIf { it.isFinite() }
    val convert = UNITS.getValue(sensor)[unit]
    if (value == null || convert == null) return Reading.Unavailable(sensor, at)
    return when (sensor) {
        Sensor.Co2 -> Reading.Co2(convert(value), at)
        Sensor.Temperature -> Reading.AirTemperature(convert(value), at)
    }
}

private fun JsonElement.content(): String? = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.contentOrNull

private fun JsonObject.string(key: String): String? = get(key)?.content()

private fun JsonObject.obj(key: String): JsonObject? = get(key) as? JsonObject

private fun JsonObject.unit(): String? = obj("attributes")?.string("unit_of_measurement")

private fun JsonObject.time(): Instant? = (string("last_reported") ?: string("last_updated") ?: string("last_changed"))
    ?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

/** Seconds since the epoch, as the compressed format writes them, to the exact nanosecond. */
private fun JsonObject.epoch(key: String): Instant? {
    val seconds = string(key)?.toBigDecimalOrNull() ?: return null
    return Instant.ofEpochSecond(seconds.toLong(), seconds.remainder(BigDecimal.ONE).movePointRight(9).toLong())
}
