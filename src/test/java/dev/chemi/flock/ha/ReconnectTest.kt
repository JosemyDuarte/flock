package dev.chemi.flock.ha

import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Observation
import dev.chemi.flock.signals.Reading
import java.time.Instant
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class ReconnectTest {

    /** Runs [sessions] in order through [reconnecting] (the last one again if they run out). */
    private class Harness(
        val scope: TestScope,
        sessions: List<suspend (Sink) -> Ended>,
        backoff: (Int) -> kotlin.time.Duration,
        network: Flow<Unit> = emptyFlow(),
    ) {
        val seen = mutableListOf<Observation>()
        val starts = mutableListOf<Long>()
        val log = mutableListOf<String>()
        val clock = { Instant.ofEpochMilli(scope.testScheduler.currentTime) }

        init {
            val flow =
                reconnecting(HaEntities(), network, HaLog(HaTransport.WebSocket, log::add), clock, backoff) { sink ->
                    starts += scope.testScheduler.currentTime
                    sessions[(starts.size - 1).coerceAtMost(sessions.lastIndex)](sink)
                }
            scope.backgroundScope.launch { flow.collect { seen += it } }
        }
    }

    private fun at(ms: Long) = Instant.ofEpochMilli(ms)

    @Test
    fun `the link stays down since its first failure while retries back off`() = runTest {
        val h = Harness(
            this,
            listOf(
                { sink ->
                    sink.up()
                    sink.reading(Reading.Co2(600.0, at(1)), "event", at(2))
                    delay(5_000)
                    Ended("closed_1001", "closed")
                },
                { Ended("io_ConnectException", "unreachable") },
                { awaitCancellation() },
            ),
            backoff = { it.seconds },
        )
        advanceTimeBy(1.hours)
        runCurrent()
        assertEquals(listOf(0L, 6_000L, 8_000L), h.starts)
        assertEquals(
            listOf(
                Link.Down(at(0), "Connecting"),
                Link.Up(at(0)),
                Reading.Co2(600.0, at(1)),
                Link.Down(at(5_000), "closed"),
                Link.Down(at(5_000), "unreachable"),
            ),
            h.seen,
        )
        assertEquals(
            listOf(
                "transport=ws event=up",
                "transport=ws event=reading entity=sensor.j_office_co2 src=event value=600.0 " +
                    "at=1970-01-01T00:00:00.001Z recv=1970-01-01T00:00:00.002Z lag_ms=1",
                "transport=ws event=down cause=closed_1001",
                "transport=ws event=retry attempt=1 delay_ms=1000",
                "transport=ws event=down cause=io_ConnectException",
                "transport=ws event=retry attempt=2 delay_ms=2000",
            ),
            h.log,
        )
    }

    @Test
    fun `coming up resets the backoff`() = runTest {
        val h = Harness(
            this,
            listOf(
                { Ended("a", "a") },
                { sink ->
                    sink.up()
                    Ended("b", "b")
                },
                { awaitCancellation() },
            ),
            backoff = { it.seconds },
        )
        advanceTimeBy(1.hours)
        assertEquals(listOf(0L, 1_000L, 2_000L), h.starts)
        assertEquals(Link.Down(at(1_000), "b"), h.seen.last())
    }

    @Test
    fun `a network coming back ends the wait`() = runTest {
        val network = MutableSharedFlow<Unit>()
        val h = Harness(
            this,
            listOf({ Ended("io", "down") }, { awaitCancellation() }),
            backoff = { 30.seconds },
            network = network,
        )
        advanceTimeBy(3_000)
        runCurrent()
        network.emit(Unit)
        runCurrent()
        assertEquals(listOf(0L, 3_000L), h.starts)
        assertEquals("transport=ws event=network_available", h.log.last())
    }

    @Test
    fun `a rejected token is not retried`() = runTest {
        val h =
            Harness(
                this,
                listOf({
                    Ended("auth_invalid", "Token rejected: nope", retry = false)
                }),
                backoff = { 1.seconds },
            )
        advanceTimeBy(1.hours)
        assertEquals(listOf(0L), h.starts)
        assertEquals(Link.Down(at(0), "Token rejected: nope"), h.seen.last())
        assertEquals("transport=ws event=down cause=auth_invalid", h.log.last())
    }

    @Test
    fun `repeated readings are passed on once`() = runTest {
        val co2 = Reading.Co2(600.0, at(1))
        val h = Harness(
            this,
            listOf(
                { sink ->
                    sink.up()
                    sink.reading(co2, "event", at(2))
                    sink.reading(co2, "states", at(3))
                    sink.reading(co2.copy(at = at(4)), "states", at(5))
                    awaitCancellation()
                },
            ),
            backoff = { 1.seconds },
        )
        runCurrent()
        assertEquals(listOf(co2, co2.copy(at = at(4))), h.seen.filterIsInstance<Reading>())
    }
}
