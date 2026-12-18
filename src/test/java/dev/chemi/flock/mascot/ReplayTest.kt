package dev.chemi.flock.mascot

import dev.chemi.flock.ha.HaEntities
import dev.chemi.flock.ha.fixture
import dev.chemi.flock.ha.parseHistory
import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Reading
import dev.chemi.flock.signals.Signals
import dev.chemi.flock.signals.Thresholds
import java.io.File
import java.time.Duration
import java.util.Locale
import kotlin.math.abs
import kotlin.time.toJavaDuration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Replays 48 hours of the office's recorded history through [Signals] and [face], and checks the
 * mood timeline against a golden file. After a deliberate change in behavior, regenerate it with
 * `./gradlew testDebugUnitTest --tests '*ReplayTest' -Dmascot.updateGolden=true` and review the diff.
 */
class ReplayTest {

    private val thresholds = Thresholds()
    private val readings = parseHistory(fixture("ha-history-2026-12-16.json"), HaEntities()).sortedBy { it.at }
    private val golden = File("src/test/resources/mascot/mood-timeline-2026-12-16.txt")

    @Test
    fun `the recorded history replays to the golden mood timeline`() {
        val text = timeline(readings).joinToString("") { "${it.line()}\n" }
        if (System.getProperty("mascot.updateGolden") == "true") golden.writeText(text)
        assertEquals(golden.readText(), text)
    }

    @Test
    fun `no band mood lasts less than the dwell`() {
        val faces = timeline(readings)
        val dwell = thresholds.dwell.toJavaDuration()
        faces.zipWithNext().filter { (face, _) -> face.mood in BAND_MOODS }.forEach { (face, next) ->
            assertTrue("$face ended at ${next.since}", Duration.between(face.since, next.since) >= dwell)
        }
        assertTrue(faces.none { it.mood == Mood.Cold || it.mood == Mood.Hot })
    }

    @Test
    fun `sensor noise barely changes the timeline`() {
        val noisy = readings.mapIndexed { i, reading ->
            val sign = if (i % 2 == 0) 1 else -1
            when (reading) {
                is Reading.Co2 -> reading.copy(ppm = reading.ppm + sign * 10.0)
                is Reading.AirTemperature -> reading.copy(celsius = reading.celsius + sign * 0.1)
                is Reading.Unavailable -> reading
            }
        }
        val changes = timeline(readings).size
        val noisyChanges = timeline(noisy).size
        assertTrue("$changes changes, $noisyChanges with noise", abs(changes - noisyChanges) <= 2)
    }

    /**
     * Each change of mood over [readings], in order. The face is read just before each new moment's
     * readings (catching dwells and stale ages that ran out in the gap) and just after them.
     */
    private fun timeline(readings: List<Reading>): List<Face> {
        var signals = Signals(Link.Up(readings.first().at))
        val faces = mutableListOf<Face>()
        fun look(reading: Reading) {
            val face = face(signals, reading.at, thresholds)
            if (faces.lastOrNull()?.mood != face.mood) faces += face
        }
        readings.forEachIndexed { i, reading ->
            if (i > 0 && readings[i - 1].at != reading.at) look(reading)
            signals = signals.apply(reading, thresholds)
            if (readings.getOrNull(i + 1)?.at != reading.at) look(reading)
        }
        return faces
    }

    private fun Face.line(): String {
        val value = when (mood) {
            Mood.Stuffy, Mood.Drowsy, Mood.Gasping -> "%.0f ppm".format(Locale.ROOT, readout)
            Mood.Cold, Mood.Hot -> "%.1f °C".format(Locale.ROOT, readout)
            else -> "-"
        }
        return "$since $mood $value"
    }

    private companion object {
        val BAND_MOODS = setOf(Mood.Stuffy, Mood.Drowsy, Mood.Gasping, Mood.Cold, Mood.Hot)
    }
}
