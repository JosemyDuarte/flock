package dev.chemi.flock.mascot

import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Sensor
import dev.chemi.flock.signals.Signals
import dev.chemi.flock.signals.Thresholds
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class MoodTest {

    private val thresholds = Thresholds()
    private val t0 = Instant.parse("2026-12-16T09:00:00Z")

    private fun minute(n: Long): Instant = t0.plusSeconds(n * 60)

    /** Signals seeded at [t0] with a CO₂ and a temperature reading. */
    private fun room(ppm: Double, celsius: Double, link: Link = Link.Up(t0)): Signals = Signals(link)
        .apply(Reading.Co2(ppm, t0), thresholds)
        .apply(Reading.AirTemperature(celsius, t0), thresholds)

    private fun moodOf(signals: Signals, now: Instant = t0): Mood = face(signals, now, thresholds).mood

    @Test
    fun `every mood is reachable`() {
        assertEquals(Face(Mood.Content, t0), face(room(600.0, 21.0), t0, thresholds))
        assertEquals(Face(Mood.Stuffy, t0, 900.0), face(room(900.0, 21.0), t0, thresholds))
        assertEquals(Face(Mood.Drowsy, t0, 1200.0), face(room(1200.0, 21.0), t0, thresholds))
        assertEquals(Face(Mood.Gasping, t0, 1500.0), face(room(1500.0, 21.0), t0, thresholds))
        assertEquals(Face(Mood.Cold, t0, 18.0), face(room(600.0, 18.0), t0, thresholds))
        assertEquals(Face(Mood.Hot, t0, 25.0), face(room(600.0, 25.0), t0, thresholds))
        assertEquals(Face(Mood.Confused, t0), face(Signals(Link.Up(t0)), t0, thresholds))
        assertEquals(Face(Mood.Lost, t0), face(room(600.0, 21.0, Link.Down(t0)), minute(1), thresholds))
    }

    @Test
    fun `the higher priority mood shows`() {
        val down = Link.Down(t0)
        val past = minute(1)
        assertEquals(
            Mood.Lost,
            moodOf(room(1500.0, 25.0, down).apply(Reading.Unavailable(Sensor.Co2, t0), thresholds), past),
        )
        assertEquals(
            Mood.Confused,
            moodOf(room(1500.0, 25.0).apply(Reading.Unavailable(Sensor.Temperature, t0), thresholds)),
        )
        assertEquals(Mood.Gasping, moodOf(room(1500.0, 25.0)))
        assertEquals(Mood.Drowsy, moodOf(room(1200.0, 25.0)))
        assertEquals(Mood.Hot, moodOf(room(900.0, 25.0)))
        assertEquals(Mood.Cold, moodOf(room(900.0, 18.0)))
        assertEquals(Mood.Stuffy, moodOf(room(900.0, 21.0)))
    }

    @Test
    fun `co2 older than ten minutes is confusing until the next reading`() {
        val signals = room(600.0, 21.0)
        assertEquals(Mood.Content, moodOf(signals, minute(10).minusMillis(1)))
        assertEquals(Face(Mood.Confused, minute(10)), face(signals, minute(10), thresholds))
        val fresh = signals.apply(Reading.Co2(610.0, minute(11)), thresholds)
        assertEquals(Mood.Content, moodOf(fresh, minute(11)))
    }

    @Test
    fun `temperature is stale only after ninety minutes`() {
        val signals = (1..100L).fold(room(600.0, 21.0)) { s, m -> s.apply(Reading.Co2(600.0, minute(m)), thresholds) }
        assertEquals(Mood.Content, moodOf(signals, minute(89)))
        assertEquals(Mood.Confused, moodOf(signals, minute(90)))
    }

    @Test
    fun `an unavailable sensor confuses until it reports again`() {
        val signals = room(600.0, 21.0).apply(Reading.Unavailable(Sensor.Temperature, minute(1)), thresholds)
        assertEquals(Face(Mood.Confused, minute(1)), face(signals, minute(2), thresholds))
        assertEquals(
            Mood.Content,
            moodOf(signals.apply(Reading.AirTemperature(21.0, minute(3)), thresholds), minute(3)),
        )
    }

    @Test
    fun `a home assistant restart is not lost and recovery restores the mood`() {
        val drop = minute(1)
        val signals = room(900.0, 21.0).apply(Link.Down(drop))
        assertEquals(Mood.Stuffy, moodOf(signals, drop.plusSeconds(10)))
        assertEquals(Mood.Stuffy, moodOf(signals, drop.plusMillis(31_500)))
        assertEquals(Mood.Stuffy, moodOf(signals, drop.plusSeconds(59)))
        assertEquals(Face(Mood.Lost, drop), face(signals, drop.plusSeconds(61), thresholds))
        assertEquals(Mood.Stuffy, moodOf(signals.apply(Link.Up(minute(2))), minute(2)))
    }

    @Test
    fun `a band mood starts after the dwell, at its end`() {
        val signals = room(900.0, 21.0).apply(Reading.Co2(1100.0, minute(1)), thresholds)
        assertEquals(Mood.Stuffy, moodOf(signals, minute(5)))
        assertEquals(Face(Mood.Drowsy, minute(6), 1100.0), face(signals, minute(6), thresholds))
    }
}
