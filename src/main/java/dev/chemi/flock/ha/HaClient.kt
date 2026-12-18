package dev.chemi.flock.ha

import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Observation
import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Sensor
import java.time.Duration as JavaDuration
import java.time.Instant
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * How often the client talks to Home Assistant. [ping] is the WebSocket liveness check (a pong
 * missing by the next ping drops the link) and the handshake deadline; [refresh] re-reads states over
 * the socket so a value re-reported unchanged keeps a fresh time; [poll] is the REST period.
 */
data class HaTiming(
    val ping: Duration = 30.seconds,
    val refresh: Duration = 5.minutes,
    val poll: Duration = 30.seconds,
    val backoff: (attempt: Int) -> Duration = { backoff(it, Random.nextDouble()) },
)

/**
 * Readings and link changes from the Home Assistant at [config] for as long as it is collected,
 * reconnecting after any failure except a rejected [token]. Starts with a `Link.Down` whose reason is
 * "Connecting". [network] emits whenever a network becomes available, which ends a reconnect wait
 * early. Every step is written to [log] as one `key=value` line (see [HaLog]).
 */
fun haObservations(
    config: HaConfig,
    token: String,
    transport: HaTransport,
    http: OkHttpClient,
    network: Flow<Unit>,
    log: (String) -> Unit,
    clock: () -> Instant = Instant::now,
    timing: HaTiming = HaTiming(),
): Flow<Observation> {
    val haLog = HaLog(transport, log)
    return reconnecting(config.entities, network, haLog, clock, timing.backoff) { sink ->
        when (transport) {
            HaTransport.WebSocket -> webSocketSession(http, config, token, timing, clock, haLog, sink)
            HaTransport.RestPolling -> restSession(http, config, token, timing, clock, haLog, sink)
        }
    }.flowOn(Dispatchers.IO)
}

/** Why a session ended: [cause] for the log, [reason] for people, and whether trying again can help. */
internal data class Ended(val cause: String, val reason: String, val retry: Boolean = true)

/** Where a running session reports to. */
internal interface Sink {
    /** The session is connected and delivering readings. */
    suspend fun up()

    /** [reading] arrived at [received], from [source] (`event`, `states` or `poll`). */
    suspend fun reading(reading: Reading, source: String, received: Instant)
}

/**
 * Runs [session] again and again: between runs it reports the link down (keeping the moment it first
 * went down), waits out [backoff] or until [network] says a network is back, and stops retrying after
 * a session that says retrying cannot help. Only readings that are news ([isNews]) are passed on.
 */
internal fun reconnecting(
    entities: HaEntities,
    network: Flow<Unit>,
    log: HaLog,
    clock: () -> Instant,
    backoff: (attempt: Int) -> Duration,
    session: suspend (Sink) -> Ended,
): Flow<Observation> = channelFlow {
    val networkUps = MutableStateFlow(0)
    launch {
        network.collect {
            networkUps.update { it + 1 }
            log.networkAvailable()
        }
    }
    val start = clock()
    var downSince: Instant? = start
    var attempt = 0
    send(Link.Down(start, "Connecting"))
    val sink = SessionSink(this, entities, log, clock) {
        attempt = 0
        downSince = null
    }
    while (true) {
        val ended = session(sink)
        val since = downSince ?: clock().also { downSince = it }
        send(Link.Down(since, ended.reason))
        log.down(ended.cause)
        if (!ended.retry) awaitCancellation()
        attempt++
        val wait = backoff(attempt)
        log.retry(attempt, wait)
        val seen = networkUps.value
        withTimeoutOrNull(wait) { networkUps.first { it > seen } }
    }
}

private class SessionSink(
    private val out: ProducerScope<Observation>,
    private val entities: HaEntities,
    private val log: HaLog,
    private val clock: () -> Instant,
    private val onUp: () -> Unit,
) : Sink {
    private val last = mutableMapOf<Sensor, Reading>()

    override suspend fun up() {
        onUp()
        out.send(Link.Up(clock()))
        log.up()
    }

    override suspend fun reading(reading: Reading, source: String, received: Instant) {
        if (!isNews(last[reading.sensor], reading)) return
        last[reading.sensor] = reading
        out.send(reading)
        log.reading(entities.idOf(reading.sensor), reading, source, received)
    }
}

internal fun HaEntities.idOf(sensor: Sensor): String = when (sensor) {
    Sensor.Co2 -> co2
    Sensor.Temperature -> temperature
}

/**
 * The client's log lines for the transport bakeoff, under the tag `flock.ha` on device: one line per
 * event, `transport=ws|rest event=<name>` then `key=value` pairs with no spaces in values. Never
 * holds the token.
 */
class HaLog(transport: HaTransport, private val write: (String) -> Unit) {
    private val prefix = "transport=" + if (transport == HaTransport.WebSocket) "ws" else "rest"

    private fun line(event: String, vararg pairs: Pair<String, Any>) =
        write(listOf("$prefix event=$event", *pairs.map { (k, v) -> "$k=$v" }.toTypedArray()).joinToString(" "))

    fun connect(url: String) = line("connect", "url" to url)

    fun authOk() = line("auth_ok")

    fun subscribed() = line("subscribed")

    fun up() = line("up")

    fun reading(entity: String, reading: Reading, source: String, received: Instant) = line(
        "reading",
        "entity" to entity,
        "src" to source,
        "value" to when (reading) {
            is Reading.Co2 -> reading.ppm
            is Reading.AirTemperature -> reading.celsius
            is Reading.Unavailable -> "unavailable"
        },
        "at" to reading.at,
        "recv" to received,
        "lag_ms" to JavaDuration.between(reading.at, received).toMillis(),
    )

    fun down(cause: String) = line("down", "cause" to cause)

    fun retry(attempt: Int, delay: Duration) = line(
        "retry",
        "attempt" to attempt,
        "delay_ms" to delay.inWholeMilliseconds,
    )

    fun networkAvailable() = line("network_available")
}
