package dev.chemi.flock.ha

import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Sensor
import java.time.Instant
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HaProtocolTest {

    @Test
    fun `base urls are normalized and junk is refused`() {
        assertEquals("https://etherhaos.duckdns.org:8123", normalizeBaseUrl(" https://etherhaos.duckdns.org:8123/ "))
        assertEquals("https://etherhaos.duckdns.org:8123", normalizeBaseUrl("etherhaos.duckdns.org:8123"))
        assertEquals("http://ha.local:8123/prefix", normalizeBaseUrl("http://ha.local:8123/prefix/"))
        assertNull(normalizeBaseUrl(""))
        assertNull(normalizeBaseUrl("ftp://ha.local"))
        assertNull(normalizeBaseUrl("https://"))
    }

    @Test
    fun `an access token is a jwt and anything else is refused`() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJhYmMifQ.c2lnbmF0dXJlX2hlcmUtLQ"
        assertEquals(jwt, accessToken(jwt))
        assertEquals(jwt, accessToken("  $jwt\n"))
        assertNull(accessToken(""))
        assertNull(accessToken("https://etherhaos.duckdns.org:8123"))
        assertNull(accessToken("WIFI:S:Ether;T:WPA;P:secret;;"))
        assertNull(accessToken("$jwt extra"))
        assertNull(accessToken("a.b"))
    }

    @Test
    fun `the websocket url swaps the scheme and adds the api path`() {
        assertEquals(
            "wss://etherhaos.duckdns.org:8123/api/websocket",
            webSocketUrl("https://etherhaos.duckdns.org:8123"),
        )
        assertEquals("ws://10.0.0.2:8123/api/websocket", webSocketUrl("http://10.0.0.2:8123/"))
    }

    @Test
    fun `discovery prefers internal_url, then base_url, then host and port`() {
        val all = mapOf("internal_url" to "https://etherhaos.duckdns.org:8123", "base_url" to "http://b:1")
        assertEquals("https://etherhaos.duckdns.org:8123", discoveredUrl(all, "192.168.68.100", 8123))
        assertEquals("http://b:1", discoveredUrl(mapOf("internal_url" to "", "base_url" to "http://b:1"), "h", 8123))
        assertEquals("https://192.168.68.100:8123", discoveredUrl(emptyMap(), "192.168.68.100", 8123))
        assertNull(discoveredUrl(emptyMap(), null, 8123))
    }

    @Test
    fun `client messages match the websocket api`() {
        assertEquals("""{"type":"auth","access_token":"t"}""", HaMessages.auth("t"))
        assertEquals(
            """{"id":1,"type":"subscribe_entities","entity_ids":["sensor.a","sensor.b"]}""",
            HaMessages.subscribeEntities(1, listOf("sensor.a", "sensor.b")),
        )
        assertEquals("""{"id":2,"type":"get_states"}""", HaMessages.getStates(2))
        assertEquals("""{"id":3,"type":"ping"}""", HaMessages.ping(3))
    }

    @Test
    fun `server messages are told apart`() {
        assertEquals(HaMessage.AuthRequired, parseMessage("""{"type":"auth_required","ha_version":"2026.12.2"}"""))
        assertEquals(HaMessage.AuthOk, parseMessage("""{"type":"auth_ok","ha_version":"2026.12.2"}"""))
        assertEquals(
            HaMessage.AuthInvalid("Invalid access token or password"),
            parseMessage("""{"type":"auth_invalid","message":"Invalid access token or password"}"""),
        )
        assertEquals(
            HaMessage.Result(1, true, Json.parseToJsonElement("[]"), null),
            parseMessage("""{"id":1,"type":"result","success":true,"result":[]}"""),
        )
        assertEquals(
            HaMessage.Result(4, false, null, "Unknown command."),
            parseMessage(
                """{"id":4,"type":"result","success":false,"error":{"code":"unknown_command","message":"Unknown command."}}""",
            ),
        )
        val event = parseMessage("""{"id":1,"type":"event","event":{"a":{}}}""") as HaMessage.Event
        assertEquals(1, event.id)
        assertEquals(Json.parseToJsonElement("""{"a":{}}"""), event.event)
        assertEquals(HaMessage.Pong(7), parseMessage("""{"id":7,"type":"pong"}"""))
        assertNull(parseMessage("""{"type":"something_new"}"""))
        assertNull(parseMessage("not json"))
    }

    @Test
    fun `backoff doubles from one second to a thirty second cap, with bounded jitter`() {
        assertEquals(listOf(1, 2, 4, 8, 16, 30, 30), (1..7).map { backoff(it, 0.5).inWholeSeconds.toInt() })
        assertEquals(800.milliseconds, backoff(1, 0.0))
        assertTrue(backoff(1, 0.999) < 1.2.seconds)
        assertEquals(24.seconds, backoff(6, 0.0))
        assertEquals(30.seconds, backoff(100, 0.999))
    }

    @Test
    fun `a slow poll starts the next one at once`() {
        assertEquals(28.seconds, nextPollDelay(2.seconds, 30.seconds))
        assertEquals(0.seconds, nextPollDelay(31.seconds, 30.seconds))
    }

    @Test
    fun `only newer values and availability changes are news`() {
        val t = Instant.parse("2026-12-18T13:00:00Z")
        val co2 = Reading.Co2(600.0, t)
        assertTrue(isNews(null, co2))
        assertFalse(isNews(co2, co2))
        assertFalse(isNews(co2, Reading.Co2(610.0, t.minusSeconds(1))))
        assertTrue(isNews(co2, Reading.Co2(600.0, t.plusSeconds(60))))
        val gone = Reading.Unavailable(Sensor.Co2, t.plusSeconds(5))
        assertTrue(isNews(co2, gone))
        assertFalse(isNews(gone, gone.copy(at = t.plusSeconds(35))))
        assertTrue(isNews(gone, co2))
    }

    @Test
    fun `sensor options come from device classes`() {
        val options = sensorOptions(fixture("ha-states-2026-12-18.json").jsonObject.getValue("states"))
        assertEquals(
            listOf(
                EntityOption("sensor.j_office_co2", "J Office Presence CO2 Sensor J Office CO2", Sensor.Co2),
                EntityOption(
                    "sensor.thermometer_j_office_temperature",
                    "Thermometer J Office Temperature",
                    Sensor.Temperature,
                ),
            ),
            options,
        )
        assertEquals(emptyList<EntityOption>(), sensorOptions(JsonPrimitive(1)))
    }
}
