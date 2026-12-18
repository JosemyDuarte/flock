package dev.chemi.flock.ha

import java.time.Instant
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** What reaches a WebSocket session, one at a time, from the socket or its timers. */
private sealed interface Inbound {
    data class Text(val text: String) : Inbound

    data class Closed(val code: Int) : Inbound

    data class Failed(val error: Throwable, val status: Int?) : Inbound

    data object PingDue : Inbound

    data object RefreshDue : Inbound
}

/**
 * One connection to the WebSocket API, until it fails: authenticate, `subscribe_entities` for the
 * configured entities, fold the subscription's events through [HaMirror], and `get_states` right
 * after subscribing and then every [HaTiming.refresh] for fresh `last_reported` times. Every
 * [HaTiming.ping] it pings; a ping still unanswered at the next one, or a handshake not done by
 * then, ends the session.
 */
internal suspend fun webSocketSession(
    http: OkHttpClient,
    config: HaConfig,
    token: String,
    timing: HaTiming,
    clock: () -> Instant,
    log: HaLog,
    sink: Sink,
): Ended = coroutineScope {
    val inbox = Channel<Inbound>(Channel.UNLIMITED)
    val url = webSocketUrl(config.url)
    log.connect(url)
    val socket = http.newWebSocket(
        Request.Builder().url(url).build(),
        object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                inbox.trySend(Inbound.Text(text))
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                inbox.trySend(Inbound.Closed(code))
                webSocket.close(code, null)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                inbox.trySend(Inbound.Closed(code))
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                inbox.trySend(Inbound.Failed(t, response?.code))
            }
        },
    )
    val timers = launch {
        launch { tick(timing.ping.inWholeMilliseconds) { inbox.send(Inbound.PingDue) } }
        launch { tick(timing.refresh.inWholeMilliseconds) { inbox.send(Inbound.RefreshDue) } }
    }
    try {
        WebSocketConversation(socket, config, token, clock, log, sink).run(inbox)
    } finally {
        timers.cancel()
        socket.cancel()
    }
}

private suspend fun tick(periodMs: Long, action: suspend () -> Unit) {
    while (true) {
        delay(periodMs)
        action()
    }
}

/** The protocol state of one connection; [run] reads the inbox until the session must end. */
private class WebSocketConversation(
    private val socket: WebSocket,
    private val config: HaConfig,
    private val token: String,
    private val clock: () -> Instant,
    private val log: HaLog,
    private val sink: Sink,
) {
    private var nextId = SUBSCRIPTION + 1
    private var subscribed = false
    private var mirror = HaMirror(config.entities)
    private var awaitingPong: Int? = null
    private val stateRequests = mutableSetOf<Int>()

    suspend fun run(inbox: Channel<Inbound>): Ended {
        while (true) {
            val ended = when (val next = inbox.receive()) {
                is Inbound.Text -> parseMessage(next.text)?.let { handle(it) }

                is Inbound.Closed -> Ended("closed_${next.code}", "Home Assistant closed the connection")

                is Inbound.Failed -> failure(next)

                Inbound.PingDue -> ping()

                Inbound.RefreshDue -> {
                    if (subscribed) requestStates()
                    null
                }
            }
            if (ended != null) return ended
        }
    }

    private suspend fun handle(message: HaMessage): Ended? {
        when (message) {
            HaMessage.AuthRequired -> socket.send(HaMessages.auth(token))

            HaMessage.AuthOk -> {
                log.authOk()
                socket.send(HaMessages.subscribeEntities(SUBSCRIPTION, config.entities.ids))
            }

            is HaMessage.AuthInvalid -> return Ended(
                "auth_invalid",
                "Token rejected: ${message.message}",
                retry = false,
            )

            is HaMessage.Result -> when {
                message.id == SUBSCRIPTION && !message.success ->
                    return Ended("subscribe_failed", "Subscribe failed: ${message.error.orEmpty()}")

                message.id == SUBSCRIPTION -> {
                    subscribed = true
                    log.subscribed()
                    sink.up()
                    requestStates()
                }

                stateRequests.remove(message.id) && message.success -> {
                    val received = clock()
                    message.result?.let {
                        parseStates(it, config.entities)
                    }.orEmpty().forEach { sink.reading(it, "states", received) }
                }
            }

            is HaMessage.Event -> if (message.id == SUBSCRIPTION) {
                val received = clock()
                val (next, readings) = mirror.apply(message.event, received)
                mirror = next
                readings.forEach { sink.reading(it, "event", received) }
            }

            is HaMessage.Pong -> if (message.id == awaitingPong) awaitingPong = null
        }
        return null
    }

    private fun ping(): Ended? {
        if (!subscribed) return Ended("handshake_timeout", "Home Assistant did not finish connecting")
        if (awaitingPong != null) return Ended("pong_timeout", "Home Assistant stopped answering")
        val id = nextId++
        awaitingPong = id
        socket.send(HaMessages.ping(id))
        return null
    }

    private fun requestStates() {
        val id = nextId++
        stateRequests += id
        socket.send(HaMessages.getStates(id))
    }

    private fun failure(failed: Inbound.Failed): Ended {
        val status = failed.status
        return when {
            status == 401 || status == 403 -> Ended("http_$status", "Token rejected", retry = false)
            status != null -> Ended("http_$status", "Home Assistant answered $status")
            else -> Ended("io_${failed.error.javaClass.simpleName}", "Can't reach Home Assistant")
        }
    }

    private companion object {
        const val SUBSCRIPTION = 1
    }
}
