package dev.chemi.flock.signals

import dev.chemi.flock.decode
import dev.chemi.flock.encode
import java.time.Instant
import kotlin.time.Duration.Companion.seconds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class SignalsTest {

    private val thresholds = Thresholds()
    private val t0 = Instant.parse("2026-12-16T09:00:00Z")
    private val empty = Signals(Link.Up(t0))

    private fun minute(n: Long): Instant = t0.plusSeconds(n * 60)

    @Test
    fun `stored thresholds keep the edited edges and take timings from the code`() {
        val saved = """{"stuffyAt":850.0,"drowsyAt":1000.0,"gaspingAt":1400.0,"co2Hysteresis":50.0,""" +
            """"coldBelow":19.0,"hotAbove":24.2,"temperatureHysteresis":0.3,"dwell":"PT5M",""" +
            """"co2StaleAfter":"PT10M","temperatureStaleAfter":"PT1H30M","lostGrace":"PT30S"}"""
        val loaded = decode(saved, Thresholds.serializer(), Thresholds(stuffyAt = 0.0))
        assertEquals(850.0, loaded.stuffyAt, 0.0)
        assertEquals(60.seconds, loaded.lostGrace)
        assertFalse("lostGrace" in encode(loaded, Thresholds.serializer()))
    }

    @Test
    fun `readings set each sensor's level and latest value`() {
        val signals = empty
            .apply(Reading.Co2(1200.0, minute(0)), thresholds)
            .apply(Reading.AirTemperature(18.0, minute(1)), thresholds)
        assertEquals(AirLevel.Drowsy, signals.air!!.level)
        assertEquals(1200.0, signals.air.ppm, 0.0)
        assertEquals(ThermalLevel.Cold, signals.thermal!!.level)
        assertEquals(minute(1), signals.lastSeen(Sensor.Temperature))
    }

    @Test
    fun `an unavailable sensor keeps its band and clears on its next value`() {
        val down = empty
            .apply(Reading.Co2(900.0, minute(0)), thresholds)
            .apply(Reading.Unavailable(Sensor.Co2, minute(1)), thresholds)
            .apply(Reading.Unavailable(Sensor.Co2, minute(2)), thresholds)
        assertEquals(mapOf(Sensor.Co2 to minute(1)), down.unavailable)
        assertEquals(AirLevel.Stuffy, down.air!!.level)
        val back = down.apply(Reading.Co2(1100.0, minute(3)), thresholds)
        assertEquals(emptyMap<Sensor, Instant>(), back.unavailable)
        assertEquals(AirLevel.Drowsy, back.settled(minute(8), thresholds).air!!.level)
    }

    @Test
    fun `a reading older than the last one is ignored`() {
        val signals = empty.apply(Reading.Co2(600.0, minute(5)), thresholds)
        assertEquals(signals, signals.apply(Reading.Co2(1500.0, minute(4)), thresholds))
        assertNull(signals.thermal)
    }
}
