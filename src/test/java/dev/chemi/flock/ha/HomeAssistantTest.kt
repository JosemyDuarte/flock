package dev.chemi.flock.ha

import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Sensor
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** A recorded Home Assistant response from `src/test/resources/mascot`. */
fun fixture(name: String): JsonElement =
    Json.parseToJsonElement(checkNotNull(HaEntities::class.java.getResource("/mascot/$name")).readText())

class HomeAssistantTest {

    private val entities = HaEntities()
    private val t = Instant.parse("2026-12-18T13:19:58.028787Z")

    @Test
    fun `get_states yields the configured sensors and nothing else`() {
        val readings = parseStates(fixture("ha-states-2026-12-18.json").jsonObject.getValue("states"), entities)
        assertEquals(
            listOf(
                Reading.Co2(603.0, t),
                Reading.AirTemperature(19.82, Instant.parse("2026-12-18T13:17:35.082736Z")),
            ),
            readings,
        )
    }

    @Test
    fun `history applies the first row's unit to the whole series`() {
        val readings = parseHistory(fixture("ha-history-2026-12-16.json"), entities)
        val co2 = readings.filterIsInstance<Reading.Co2>()
        val temperature = readings.filterIsInstance<Reading.AirTemperature>()
        assertEquals(2620 + 150, readings.size)
        assertEquals(2620, co2.size)
        assertEquals(Reading.Co2(751.0, Instant.parse("2026-12-16T13:00:00Z")), co2.first())
        assertEquals(Reading.Co2(750.0, Instant.parse("2026-12-16T13:00:56.422626Z")), co2[1])
        assertEquals(Reading.Co2(511.0, Instant.parse("2026-12-18T12:59:58.034816Z")), co2.last())
        assertEquals(Reading.AirTemperature(20.04, Instant.parse("2026-12-18T12:55:56.347806Z")), temperature.last())
        assertEquals(19.23, temperature.minOf { it.celsius }, 0.0)
    }

    @Test
    fun `unusable states and units read as unavailable`() {
        val states = Json.parseToJsonElement(
            """
            [
              ${state("sensor.j_office_co2", "unavailable", "ppm")},
              ${state("sensor.thermometer_j_office_temperature", "unknown", "°C")},
              ${state("sensor.j_office_co2", "lots", "ppm")},
              ${state("sensor.j_office_co2", "600", "mg/m³")},
              ${state("sensor.thermometer_j_office_temperature", "20", null)},
              ${state("sensor.thermometer_j_office_temperature", "NaN", "°C")}
            ]
            """,
        )
        assertEquals(
            listOf(Sensor.Co2, Sensor.Temperature, Sensor.Co2, Sensor.Co2, Sensor.Temperature, Sensor.Temperature)
                .map { Reading.Unavailable(it, t) },
            parseStates(states, entities),
        )
    }

    @Test
    fun `fahrenheit converts to celsius`() {
        val states = Json.parseToJsonElement("[${state("sensor.thermometer_j_office_temperature", "68.0", "°F")}]")
        val reading = parseStates(states, entities).single() as Reading.AirTemperature
        assertEquals(20.0, reading.celsius, 1e-9)
    }

    @Test
    fun `configured entity ids pick the sensors`() {
        val custom = HaEntities(co2 = "sensor.other_co2", temperature = "sensor.other_temperature")
        val states = Json.parseToJsonElement(
            "[${state("sensor.j_office_co2", "600", "ppm")}, ${state("sensor.other_co2", "700", "ppm")}]",
        )
        assertEquals(listOf(Reading.Co2(700.0, t)), parseStates(states, custom))
    }

    @Test
    fun `subscribe_entities adds, changes and removes entities`() {
        var mirror = HaMirror(entities)
        val added = event(
            """
            {"a": {
              "sensor.j_office_co2": {"s": "603.0", "a": {"unit_of_measurement": "ppm"}, "c": "01MA", "lc": 1797600000.5},
              "sensor.thermometer_j_office_temperature":
                {"s": "68.0", "a": {"unit_of_measurement": "°F"}, "c": "01MB", "lc": 1797599000.0, "lu": 1797599900.25},
              "sensor.thermometer_j_office_humidity": {"s": "58.47", "a": {"unit_of_measurement": "%"}, "c": "01MC", "lc": 1797600000}
            }}
            """,
        )
        mirror.apply(added, received).let { (next, readings) ->
            mirror = next
            assertEquals(
                listOf(Reading.Co2(603.0, epoch(1797600000.5)), Reading.AirTemperature(20.0, epoch(1797599900.25))),
                readings,
            )
        }

        val stateChanged =
            event("""{"c": {"sensor.j_office_co2": {"+": {"s": "640.0", "c": "01MD", "lc": 1797600060.123456}}}}""")
        mirror.apply(stateChanged, received).let { (next, readings) ->
            mirror = next
            assertEquals(listOf(Reading.Co2(640.0, epoch(1797600060.123456))), readings)
        }

        val reReported = event("""{"c": {"sensor.j_office_co2": {"+": {"c": "01ME", "lu": 1797600120}}}}""")
        mirror.apply(reReported, received).let { (next, readings) ->
            mirror = next
            assertEquals(listOf(Reading.Co2(640.0, epoch(1797600120.0))), readings)
            assertEquals(epoch(1797600060.123456), next.states.getValue("sensor.j_office_co2").lastChanged)
        }

        val unitGone =
            event("""{"c": {"sensor.j_office_co2": {"-": {"a": ["unit_of_measurement"]}, "+": {"lu": 1797600180}}}}""")
        mirror.apply(unitGone, received).let { (next, readings) ->
            mirror = next
            assertEquals(listOf(Reading.Unavailable(Sensor.Co2, epoch(1797600180.0))), readings)
        }

        val removed =
            event("""{"r": ["sensor.thermometer_j_office_temperature", "sensor.thermometer_j_office_humidity"]}""")
        mirror.apply(removed, received).let { (next, readings) ->
            assertEquals(listOf(Reading.Unavailable(Sensor.Temperature, received)), readings)
            assertEquals(setOf("sensor.j_office_co2"), next.states.keys)
        }
    }

    @Test
    fun `a change for an entity never added is ignored`() {
        val (next, readings) = HaMirror(
            entities,
        ).apply(event("""{"c": {"sensor.j_office_co2": {"+": {"s": "640"}}}}"""), received)
        assertEquals(HaMirror(entities), next)
        assertEquals(emptyList<Reading>(), readings)
    }

    private val received = Instant.parse("2026-12-18T14:00:00Z")

    private fun epoch(seconds: Double): Instant = Instant.ofEpochSecond(0, Math.round(seconds * 1e6) * 1000)

    private fun event(text: String): JsonElement = Json.parseToJsonElement(text)

    private fun state(entityId: String, state: String, unit: String?): String {
        val attributes = unit?.let { """{"unit_of_measurement": "$it"}""" } ?: "{}"
        return """
            {"entity_id": "$entityId", "state": "$state", "attributes": $attributes,
             "last_changed": "2026-12-18T13:00:00+00:00", "last_reported": "2026-12-18T13:19:58.028787+00:00",
             "last_updated": "2026-12-18T13:10:00+00:00"}
        """
    }
}
