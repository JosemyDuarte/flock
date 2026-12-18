package dev.chemi.flock.ha

import dev.chemi.flock.signals.Reading
import java.io.IOException
import java.time.Instant
import kotlin.coroutines.resumeWithException
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/**
 * Polls `GET /api/states/<entity_id>` for each configured entity every [HaTiming.poll] until a poll
 * fails. A reading's time is the state's `last_reported`. An entity Home Assistant does not know
 * (404) reads as unavailable. The link is up after the first complete poll.
 */
internal suspend fun restSession(
    http: OkHttpClient,
    config: HaConfig,
    token: String,
    timing: HaTiming,
    clock: () -> Instant,
    log: HaLog,
    sink: Sink,
): Ended {
    log.connect(config.url)
    var up = false
    while (true) {
        val started = TimeSource.Monotonic.markNow()
        for (entity in config.entities.ids) {
            val sensor = config.entities.sensorOf(entity) ?: continue
            val answer = try {
                getJson(http, config.url, "api/states/$entity", token)
            } catch (e: IOException) {
                return Ended("io_${e.javaClass.simpleName}", "Can't reach Home Assistant")
            } catch (e: SerializationException) {
                return Ended("bad_json", "Home Assistant sent something unexpected")
            }
            val received = clock()
            when (answer) {
                is HttpAnswer.Ok ->
                    parseStates(JsonArray(listOf(answer.body)), config.entities).forEach {
                        sink.reading(it, "poll", received)
                    }

                is HttpAnswer.Failed -> when (answer.status) {
                    401, 403 -> return Ended("http_${answer.status}", "Token rejected", retry = false)
                    404 -> sink.reading(Reading.Unavailable(sensor, received), "poll", received)
                    else -> return Ended("http_${answer.status}", "Home Assistant answered ${answer.status}")
                }
            }
        }
        if (!up) {
            up = true
            sink.up()
        }
        delay(nextPollDelay(started.elapsedNow(), timing.poll))
    }
}

/** A REST response: the parsed body of a success, or the status of anything else. */
internal sealed interface HttpAnswer {
    data class Ok(val body: JsonElement) : HttpAnswer

    data class Failed(val status: Int) : HttpAnswer
}

/**
 * `GET [baseUrl]/[path]` with the bearer [token]. Throws [IOException] or [SerializationException].
 * The body is read and parsed on OkHttp's thread, so any dispatcher may call it, the main one too.
 */
internal suspend fun getJson(http: OkHttpClient, baseUrl: String, path: String, token: String): HttpAnswer {
    val url = baseUrl.toHttpUrl().newBuilder().addPathSegments(path).build()
    val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
    return http.newCall(request).await { response ->
        if (!response.isSuccessful) return@await HttpAnswer.Failed(response.code)
        HttpAnswer.Ok(Json.parseToJsonElement(response.body.string()))
    }
}

private suspend fun <T> Call.await(read: (Response) -> T): T = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(
        object : Callback {
            override fun onResponse(call: Call, response: Response) {
                val result = runCatching { response.use(read) }
                continuation.resumeWith(result)
            }

            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }
        },
    )
}

/** The CO₂ and temperature sensors Home Assistant knows ([sensorOptions]), or null if it can't be asked. */
suspend fun fetchSensorOptions(http: OkHttpClient, baseUrl: String, token: String): List<EntityOption>? = try {
    (getJson(http, baseUrl, "api/states", token) as? HttpAnswer.Ok)?.let { sensorOptions(it.body) }
} catch (e: IOException) {
    null
} catch (e: SerializationException) {
    null
}
