package dev.chemi.flock.ha

import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Observation
import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Sensor
import java.time.Instant
import java.util.Collections
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The REST poller against a scripted Home Assistant on a local MockWebServer. */
class HaRestTest {

    private val server = MockWebServer()
    private val log = Collections.synchronizedList(mutableListOf<String>())
    private val seen = Channel<Observation>(Channel.UNLIMITED)
    private val scope = CoroutineScope(Dispatchers.Default)
    private val answers = Collections.synchronizedMap(mutableMapOf<String, MockResponse>())

    @Before
    fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.headers["Authorization"] != "Bearer $TOKEN") return MockResponse.Builder().code(401).build()
                return answers[request.url.encodedPath] ?: MockResponse.Builder().code(404).build()
            }
        }
        server.start()
    }

    @After
    fun stop() {
        scope.coroutineContext[Job]?.cancel()
        server.close()
    }

    private fun connect(token: String = TOKEN) {
        val config = HaConfig(url = server.url("/").toString())
        val timing = HaTiming(poll = 100.milliseconds, backoff = { 1.hours })
        val flow =
            haObservations(
                config,
                token,
                HaTransport.RestPolling,
                OkHttpClient(),
                emptyFlow(),
                log::add,
                timing = timing,
            )
        scope.launch { flow.collect { seen.send(it) } }
    }

    private fun next(): Observation = runBlocking { withTimeout(5_000) { seen.receive() } }

    private fun answer(entity: String, state: String, unit: String, lastReported: String) {
        answers["/api/states/$entity"] = MockResponse.Builder().body(
            """{"entity_id":"$entity","state":"$state","attributes":{"unit_of_measurement":"$unit"},""" +
                """"last_changed":"2026-12-18T13:00:00Z","last_updated":"2026-12-18T13:00:00Z","last_reported":"$lastReported"}""",
        ).build()
    }

    @Test
    fun `polls each entity, passes on new readings, and drops the link on a server error`() {
        answer(CO2, "603", "ppm", "2026-12-18T13:19:58Z")
        connect()
        assertEquals("Connecting", (next() as Link.Down).reason)
        assertEquals(Reading.Co2(603.0, Instant.parse("2026-12-18T13:19:58Z")), next())
        assertEquals(Sensor.Temperature, (next() as Reading.Unavailable).sensor)
        assertTrue(next() is Link.Up)

        answer(CO2, "640", "ppm", "2026-12-18T13:20:58Z")
        assertEquals(Reading.Co2(640.0, Instant.parse("2026-12-18T13:20:58Z")), next())

        answers["/api/states/$CO2"] = MockResponse.Builder().code(502).build()
        assertEquals("Home Assistant answered 502", (next() as Link.Down).reason)
        assertTrue(log.contains("transport=rest event=down cause=http_502"))
        assertTrue(
            log.any {
                it.startsWith(
                    "transport=rest event=reading entity=$CO2 src=poll value=603.0 at=2026-12-18T13:19:58Z recv=",
                )
            },
        )
    }

    @Test
    fun `a rejected token stops without retrying`() {
        connect(token = "wrong")
        next()
        assertEquals("Token rejected", (next() as Link.Down).reason)
        assertEquals("transport=rest event=down cause=http_401", log.last())
    }

    private companion object {
        const val TOKEN = "secret-token"
        const val CO2 = "sensor.j_office_co2"
    }
}
