package dev.chemi.flock.signals

import java.time.Instant
import kotlin.time.Duration.Companion.minutes
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BandTest {

    private val co2 = Thresholds().air
    private val t0 = Instant.parse("2026-12-16T09:00:00Z")

    private fun minute(n: Long): Instant = t0.plusSeconds(n * 60)

    /** Feeds one value per minute from [t0] and returns the level after each. */
    private fun levels(values: List<Double>, spec: BandSpec = co2): List<Int> {
        var band = Band.start(values.first(), t0, spec)
        return values.mapIndexed { i, v ->
            if (i > 0) band = band.step(v, minute(i.toLong()), spec)
            band.level
        }
    }

    @Test
    fun `the first value sets the level at once`() {
        assertEquals(0, Band.start(799.0, t0, co2).level)
        assertEquals(1, Band.start(800.0, t0, co2).level)
        assertEquals(3, Band.start(1500.0, t0, co2).level)
    }

    @Test
    fun `noise around an edge for an hour never changes the level`() {
        val noisy = (0 until 60).map { if (it % 2 == 0) 1030.0 else 970.0 }
        assertEquals(setOf(2), levels(noisy).toSet())
        assertEquals(setOf(1), levels(noisy.drop(1)).toSet())
    }

    @Test
    fun `a real step changes the level after exactly the dwell`() {
        var band = Band.start(900.0, t0, co2)
        band = band.step(1100.0, minute(1), co2)
        assertEquals(1, band.settled(minute(6).minusMillis(1), co2).level)
        val settled = band.settled(minute(6), co2)
        assertEquals(2, settled.level)
        assertEquals(minute(6), settled.since)
        (2..5L).forEach { band = band.step(1100.0, minute(it), co2) }
        assertEquals(1, band.level)
        band = band.step(1100.0, minute(7), co2)
        assertEquals(Band(2, minute(6)), band)
    }

    @Test
    fun `a dip back inside the hysteresis before the dwell cancels the change`() {
        val values = listOf(900.0, 1100.0, 1100.0, 1100.0, 1040.0) + List(6) { 1100.0 }
        assertEquals(List(10) { 1 } + 2, levels(values))
    }

    @Test
    fun `a jump across two edges lands on the far level`() {
        assertEquals(listOf(0, 0, 0, 0, 0, 0, 3), levels(listOf(600.0, 1500.0, 1500.0, 1500.0, 1500.0, 1500.0, 1500.0)))
    }

    @Test
    fun `falling needs the value below the edge by more than the hysteresis`() {
        val values = listOf(1100.0) + List(10) { 955.0 } + List(6) { 940.0 }
        assertEquals(List(16) { 2 } + 1, levels(values))
    }

    @Test
    fun `thresholds keep their invariants and survive a save and load`() {
        assertThrows(IllegalArgumentException::class.java) { Thresholds(stuffyAt = 1000.0, drowsyAt = 1000.0) }
        assertThrows(IllegalArgumentException::class.java) { Thresholds(coldBelow = 25.0) }
        assertThrows(IllegalArgumentException::class.java) { Thresholds(dwell = 0.minutes) }
        val custom = Thresholds(coldBelow = 18.0, dwell = 2.minutes)
        assertEquals(custom, Json.decodeFromString<Thresholds>(Json.encodeToString(custom)))
    }
}
