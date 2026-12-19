package dev.chemi.flock.ha

import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Observation
import dev.chemi.flock.signals.Reading
import java.time.Instant
import java.util.Collections
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The WebSocket client against a scripted Home Assistant on a local MockWebServer. */
class HaWebSocketTest {

    private val server = MockWebServer()
    private val http = OkHttpClient()
    private val log = Collections.synchronizedList(mutableListOf<String>())
    private val seen = Channel<Observation>(Channel.UNLIMITED)
    private val scope = CoroutineScope(Dispatchers.Default)

    @Before
    fun start() = server.start()

    @After
    fun stop() {
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
        server.close()
    }

    private fun connect(
        token: String = TOKEN,
        timing: HaTiming = HaTiming(ping = 1.hours, refresh = 1.hours, backoff = {
            10.milliseconds
        }),
    ) {
        val config = HaConfig(url = server.url("/").toString())
        val flow = haObservations(config, token, HaTransport.WebSocket, http, emptyFlow(), log::add, timing = timing)
        scope.launch { flow.collect { seen.send(it) } }
    }

    private fun next(): Observation = runBlocking {
        withTimeoutOrNull(5_000) { seen.receive() } ?: throw AssertionError("nothing more arrived; log: $log")
    }

    @Test
    fun `events become readings, and a closed socket reconnects and resubscribes`() {
        val first = FakeHa(
            seed = """{"a":{"$CO2":${entity("603", "ppm", T0)},"$TEMP":${entity("19.82", "°C", T0 - 140)}}}""",
            states = """[${state(CO2, "603", "ppm", at(T0 + 60).toString())}]""",
        )
        val second = FakeHa(
            seed = """{"a":{"$CO2":${entity("700", "ppm", T0 + 300)},"$TEMP":${entity(
                "19.82",
                "°C",
                T0 - 140,
            )}}}""",
        )
        server.enqueue(MockResponse.Builder().webSocketUpgrade(first).build())
        server.enqueue(MockResponse.Builder().webSocketUpgrade(second).build())
        connect()

        assertEquals("Connecting", (next() as Link.Down).reason)
        assertTrue(next() is Link.Up)
        assertEquals(Reading.Co2(603.0, at(T0)), next())
        assertEquals(Reading.AirTemperature(19.82, at(T0 - 140)), next())
        assertEquals(Reading.Co2(603.0, at(T0 + 60)), next())

        val subscribe = first.received.poll(5, TimeUnit.SECONDS)!!
        assertEquals("subscribe_entities", subscribe.type)
        assertEquals(listOf(CO2, TEMP), subscribe.getValue("entity_ids").jsonArray.map { it.jsonPrimitive.content })
        assertEquals("get_states", first.received.poll(5, TimeUnit.SECONDS)!!.type)

        val socket = runBlocking { first.socket.await() }
        socket.send("""{"id":1,"type":"event","event":{"c":{"$CO2":{"+":{"s":"650","lc":${T0 + 120}}}}}}""")
        assertEquals(Reading.Co2(650.0, at(T0 + 120)), next())

        socket.close(1001, "restarting")
        assertEquals("Home Assistant closed the connection", (next() as Link.Down).reason)
        assertTrue(next() is Link.Up)
        assertEquals(Reading.Co2(700.0, at(T0 + 300)), next())
        assertEquals("subscribe_entities", second.received.poll(5, TimeUnit.SECONDS)!!.type)

        val events = log.map { it.substringAfter("event=").substringBefore(' ') }
        assertEquals(
            listOf("connect", "auth_ok", "subscribed", "up") + List(4) { "reading" } + listOf("down", "retry"),
            events.take(10),
        )
        assertTrue(log.any { it.startsWith("transport=ws event=down cause=closed_1001") })
        assertTrue(log.none { TOKEN in it })
    }

    @Test
    fun `a rejected token stops without retrying`() {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(FakeHa(seed = "{}")).build())
        connect(token = "wrong")
        next()
        assertEquals("Token rejected: Invalid access token or password", (next() as Link.Down).reason)
        runBlocking { delay(300) }
        assertEquals(1, server.requestCount)
        assertEquals("transport=ws event=down cause=auth_invalid", log.last())
    }

    @Test
    fun `a missing pong drops the link`() {
        server.enqueue(MockResponse.Builder().webSocketUpgrade(FakeHa(seed = "{}", answerPings = false)).build())
        connect(timing = HaTiming(ping = 200.milliseconds, refresh = 1.hours, backoff = { 1.hours }))
        next()
        assertTrue(next() is Link.Up)
        assertEquals("Home Assistant stopped answering", (next() as Link.Down).reason)
        assertTrue(log.contains("transport=ws event=down cause=pong_timeout"))
    }

    /** Plays Home Assistant's side of the WebSocket API for one connection. */
    private class FakeHa(val seed: String, val states: String = "[]", val answerPings: Boolean = true) :
        WebSocketListener() {
        val received = LinkedBlockingQueue<JsonObject>()
        val socket = CompletableDeferred<WebSocket>()

        override fun onOpen(webSocket: WebSocket, response: Response) {
            socket.complete(webSocket)
            webSocket.send("""{"type":"auth_required","ha_version":"2026.12.2"}""")
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            val message = Json.parseToJsonElement(text).jsonObject
            val id = message["id"]?.jsonPrimitive?.int
            when (message.type) {
                "auth" -> webSocket.send(
                    if (message.getValue("access_token").jsonPrimitive.content == TOKEN) {
                        """{"type":"auth_ok","ha_version":"2026.12.2"}"""
                    } else {
                        """{"type":"auth_invalid","message":"Invalid access token or password"}"""
                    },
                )

                "subscribe_entities" -> {
                    received += message
                    webSocket.send("""{"id":$id,"type":"result","success":true,"result":null}""")
                    webSocket.send("""{"id":$id,"type":"event","event":$seed}""")
                }

                "get_states" -> {
                    received += message
                    webSocket.send("""{"id":$id,"type":"result","success":true,"result":$states}""")
                }

                "ping" -> if (answerPings) webSocket.send("""{"id":$id,"type":"pong"}""")
            }
        }
    }

    private companion object {
        const val TOKEN = "secret-token"
        const val CO2 = "sensor.j_office_co2"
        const val TEMP = "sensor.thermometer_j_office_temperature"
        const val T0 = 1797599998L

        val JsonObject.type get() = getValue("type").jsonPrimitive.content

        fun at(epochSecond: Long): Instant = Instant.ofEpochSecond(epochSecond)

        fun entity(state: String, unit: String, lc: Long) =
            """{"s":"$state","a":{"unit_of_measurement":"$unit"},"c":"x","lc":$lc}"""

        fun state(id: String, state: String, unit: String, lastReported: String) =
            """{"entity_id":"$id","state":"$state","attributes":{"unit_of_measurement":"$unit"},""" +
                """"last_changed":"2026-12-18T13:00:00Z","last_updated":"2026-12-18T13:00:00Z","last_reported":"$lastReported"}"""
    }
}
