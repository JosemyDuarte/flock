package dev.chemi.flock.mascot

import java.time.Instant
import kotlin.math.abs
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PoseTest {

    private fun still(mood: Mood) = shapeAt(mood.pose, 2.0)

    /** Height over width at [t]: how upright the body stands. */
    private fun upright(mood: Mood, t: Double = 2.0) = shapeAt(mood.pose, t).run { height / width }

    private fun area(mood: Mood) = still(mood).run { width * height }

    @Test
    fun `gasping flattens into a puddle and hot stretches tall, against content`() {
        assertTrue(upright(Mood.Gasping) < upright(Mood.Content) / 2)
        assertTrue(upright(Mood.Hot) > upright(Mood.Content) * 1.3f)
        assertTrue(upright(Mood.Drowsy) < upright(Mood.Stuffy))
        assertTrue(upright(Mood.Stuffy) < upright(Mood.Content))
    }

    @Test
    fun `cold huddles smaller than every other mood`() {
        for (mood in Mood.entries - Mood.Cold) assertTrue(mood.name, area(Mood.Cold) < area(mood))
    }

    @Test
    fun `eyes close further from content through stuffy and drowsy to lost`() {
        val open = listOf(Mood.Content, Mood.Stuffy, Mood.Drowsy, Mood.Lost).map { still(it).eyeOpenLeft }
        assertEquals(open.sortedDescending(), open)
        assertTrue(still(Mood.Lost).eyeOpenLeft < CLOSED)
        assertTrue(still(Mood.Drowsy).eyeOpenLeft >= CLOSED)
    }

    @Test
    fun `only gasping and hot open their mouths wide`() {
        val wide = Mood.entries.filter { still(it).mouthOpen > 0.3f }
        assertEquals(listOf(Mood.Gasping, Mood.Hot), wide)
    }

    @Test
    fun `confused leans its head and its eyes do not match`() {
        val confused = still(Mood.Confused)
        assertTrue(abs(confused.tilt) > 10f)
        assertTrue(abs(confused.eyeSizeLeft - confused.eyeSizeRight) > 0.02f)
    }

    @Test
    fun `calm moods breathe gently while gasping heaves`() {
        fun swing(mood: Mood): Float {
            val heights = (0 until 200).map { shapeAt(mood.pose, it * 0.05).height }
            return (heights.max() - heights.min()) / mood.pose.height
        }
        for (mood in listOf(Mood.Content, Mood.Stuffy, Mood.Lost)) assertTrue(mood.name, swing(mood) < 0.1f)
        assertTrue(swing(Mood.Gasping) > 2 * swing(Mood.Content))
    }

    @Test
    fun `a mood's motion repeats after its breath`() {
        val pose = Mood.Content.pose
        assertEquals(shapeAt(pose, 1.0).height, shapeAt(pose, 1.0 + pose.breathPeriod).height, 1e-4f)
    }

    @Test
    fun `only cold shivers`() {
        val shivering = Mood.entries.filter { mood ->
            (0 until 50).any { abs(shapeAt(mood.pose, it * 0.033).dx) > 0.01f }
        }
        assertEquals(listOf(Mood.Cold), shivering)
    }

    @Test
    fun `every mood has its own color, far apart on screen`() {
        val colors = Mood.entries.map { it.pose.color }
        for (i in colors.indices) {
            for (j in i + 1 until colors.size) {
                val a = colors[i]
                val b = colors[j]
                val distance = sqrt(
                    (a.red - b.red) * (a.red - b.red) + (a.green - b.green) * (a.green - b.green) +
                        (a.blue - b.blue) * (a.blue - b.blue),
                )
                assertTrue("${Mood.entries[i]} vs ${Mood.entries[j]}", distance > 0.25f)
            }
        }
    }

    @Test
    fun `a new mood starts from the old shape and settles on its own`() {
        val layers = listOf(Layer(Mood.Content, Double.NEGATIVE_INFINITY)).then(Mood.Gasping, 10.0)
        assertEquals(still(Mood.Content).color, look(layers, 10.0).color)
        assertEquals(shapeAt(Mood.Gasping.pose, 12.0), look(layers, 12.0))
        val midway = look(layers, 10.0 + BLEND_SECONDS / 2).width
        assertTrue(midway > shapeAt(Mood.Content.pose, 10.375).width)
        assertTrue(midway < shapeAt(Mood.Gasping.pose, 10.375).width)
    }

    @Test
    fun `the body squashes as a new mood arrives`() {
        val layers = listOf(Layer(Mood.Content, Double.NEGATIVE_INFINITY)).then(Mood.Stuffy, 10.0)
        val settled = shapeAt(Mood.Content.pose, 10.1).height
        assertTrue(look(layers, 10.1).height < settled * 0.95f)
    }

    @Test
    fun `a mood interrupting a blend picks up from where the body is`() {
        val first = listOf(Layer(Mood.Content, Double.NEGATIVE_INFINITY)).then(Mood.Hot, 10.0)
        val second = first.then(Mood.Cold, 10.3)
        assertEquals(look(first, 10.3), look(second, 10.3))
        assertEquals(shapeAt(Mood.Cold.pose, 12.0), look(second, 12.0))
    }

    @Test
    fun `finished blends are dropped and a repeated mood is ignored`() {
        val start = listOf(Layer(Mood.Content, Double.NEGATIVE_INFINITY))
        assertEquals(start, start.then(Mood.Content, 5.0))
        val layers = start.then(Mood.Hot, 10.0).then(Mood.Cold, 20.0)
        assertEquals(listOf(Layer(Mood.Hot, 10.0), Layer(Mood.Cold, 20.0)), layers)
    }

    @Test
    fun `the readout shows ppm for air moods and degrees for thermal ones`() {
        assertEquals("1523 ppm", readoutText(Face(Mood.Gasping, SINCE, 1523.4)))
        assertEquals("874 ppm", readoutText(Face(Mood.Stuffy, SINCE, 874.0)))
        assertEquals("18.4 °C", readoutText(Face(Mood.Cold, SINCE, 18.44)))
        assertEquals("27.6 °C", readoutText(Face(Mood.Hot, SINCE, 27.6)))
        assertNull(readoutText(Face(Mood.Content, SINCE, 600.0)))
        assertNull(readoutText(Face(Mood.Drowsy, SINCE)))
    }

    private companion object {
        val SINCE: Instant = Instant.parse("2026-12-18T09:00:00Z")
    }
}
