package dev.chemi.flock.mascot

import android.view.Surface
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SensesTest {

    private val content = shapeAt(Mood.Content.pose, 2.0)

    /** Gravity's reaction for a screen standing upright, rolled [degrees] clockwise (right side down). */
    private fun rolled(degrees: Double): Felt.Force {
        val a = Math.toRadians(degrees)
        return Felt.Force((-9.81 * sin(a)).toFloat(), (9.81 * cos(a)).toFloat(), 9.81f)
    }

    private val level = rolled(0.0)

    /** [body] fed [felt] at [at], then run on in 30 fps frames to [until]. */
    private fun run(body: Body, felt: List<Pair<Double, Felt>>, until: Double): Body {
        var b = body
        var t = b.t
        val queue = felt.sortedBy { it.first }.toMutableList()
        while (t < until) {
            t += 1.0 / 30
            while (queue.isNotEmpty() && queue.first().first <= t) b = b.feel(queue.removeAt(0).second, t)
            b = b.step(t)
        }
        return b
    }

    private fun Body.kinds() = reactions.map { it.kind }

    @Test
    fun `a body that has felt nothing leaves the shape as it is`() {
        assertEquals(content, content.feeling(Body()))
        assertEquals(content, content.feeling(run(Body(), listOf(0.0 to level), 5.0)))
    }

    @Test
    fun `screen force follows the display rotation`() {
        val upright = 9.81f
        assertEquals(Felt.Force(0f, upright, upright), screenForce(0f, upright, 0f, Surface.ROTATION_0))
        // Landscape with the phone's top on the left: device +x points up the screen.
        assertEquals(Felt.Force(-0f, upright, upright), screenForce(upright, 0f, 0f, Surface.ROTATION_90))
        assertEquals(Felt.Force(0f, upright, upright), screenForce(-upright, 0f, 0f, Surface.ROTATION_270))
    }

    @Test
    fun `tilting the phone leans the mascot downhill and its eyes follow`() {
        val right = content.feeling(run(Body(), listOf(0.0 to rolled(25.0)), 8.0))
        val left = content.feeling(run(Body(), listOf(0.0 to rolled(-25.0)), 8.0))
        assertTrue(right.lean > content.lean + 0.15f)
        assertTrue(left.lean < content.lean - 0.15f)
        assertTrue(right.gazeX > content.gazeX)
        assertTrue(left.gazeX < content.gazeX)
    }

    @Test
    fun `a sideways shove makes the body wobble, then settle`() {
        val shove = Felt.Force(8f, 9.81f, 12.7f)
        val sways = (1..40).map { frame ->
            run(Body(), listOf(0.0 to level, 0.5 to shove, 0.6 to level), 0.6 + frame / 30.0).slosh
        }
        assertTrue("swings both ways", sways.any { it > 0.05f } && sways.any { it < -0.05f })
        val later = run(Body(), listOf(0.0 to level, 0.5 to shove, 0.6 to level), 12.0)
        assertEquals(0f, later.slosh, 0.01f)
    }

    @Test
    fun `a jolt startles it once, wide eyed and off the floor, and it lands`() {
        val bump = Felt.Force(0f, 16f, 16f)
        val body = run(Body(), listOf(0.0 to level, 1.0 to bump, 1.05 to bump, 1.1 to level), 1.2)
        assertEquals(listOf(Reaction.Kind.Startled), body.kinds())
        val startled = content.feeling(body)
        assertTrue(startled.eyeSizeLeft > content.eyeSizeLeft * 1.2f)
        assertTrue(startled.lift > 0.1f)
        assertTrue(startled.mouthOpen > 0.2f)
        val after = run(body, emptyList(), 3.0)
        assertEquals(emptyList<Reaction.Kind>(), after.kinds())
        assertEquals(content, content.feeling(after))
    }

    @Test
    fun `resting on the desk never startles it`() {
        val wobbly = (0 until 300).map { it / 30.0 to Felt.Force(0.2f, 9.7f, 9.83f + (it % 3) * 0.3f) }
        assertEquals(emptyList<Reaction.Kind>(), run(Body(), wobbly, 10.0).kinds())
    }

    @Test
    fun `a dark room dims the mascot and lowers its lids`() {
        val dark = content.feeling(run(Body(), listOf(0.0 to Felt.Light(1f)), 5.0))
        assertTrue(dark.eyeOpenLeft < content.eyeOpenLeft * 0.7f)
        assertTrue(dark.color.red < content.color.red && dark.color.green < content.color.green)
        assertEquals(0f, dark.sleep, 0f)
    }

    @Test
    fun `after a while in the dark it falls asleep, and the lights coming on wake it squinting`() {
        val night = run(Body(), listOf(0.0 to Felt.Light(300f), 1.0 to Felt.Light(1f)), 1.0 + FALL_ASLEEP + 5)
        val asleep = content.feeling(night)
        assertTrue(asleep.eyeOpenLeft < CLOSED)
        assertEquals(1f, asleep.sleep, 0.01f)

        val morning = run(night, listOf(night.t to Felt.Light(400f)), night.t + 0.3)
        assertEquals(listOf(Reaction.Kind.Dazzled), morning.kinds())
        val squinting = content.feeling(morning)
        assertTrue(squinting.squeeze > 0.5f)
        assertTrue(squinting.sleep < 0.5f)
    }

    @Test
    fun `the lights going out startles it`() {
        val body = run(Body(), listOf(0.0 to Felt.Light(300f), 2.0 to Felt.Light(2f)), 2.1)
        assertEquals(listOf(Reaction.Kind.Startled), body.kinds())
    }

    @Test
    fun `light fading slowly, as at dusk, never startles it`() {
        val dusk = (0..600).map { it / 10.0 to Felt.Light(500f * Math.pow(0.99, it.toDouble()).toFloat()) }
        assertEquals(emptyList<Reaction.Kind>(), run(Body(), dusk, 61.0).kinds())
    }

    @Test
    fun `bright sun makes it squint`() {
        val sunny = content.feeling(run(Body(), listOf(0.0 to Felt.Light(50_000f)), 1.0))
        assertTrue(sunny.eyeOpenLeft < content.eyeOpenLeft * 0.6f)
    }

    @Test
    fun `a hand waved over the screen greets it with a smile and a hop, once per wave`() {
        val wave = listOf(
            0.0 to Felt.Near(false),
            1.0 to Felt.Near(true),
            1.1 to Felt.Near(false),
            1.15 to Felt.Near(true),
        )
        val body = run(Body(), wave, 1.2)
        assertEquals(listOf(Reaction.Kind.Greeted), body.kinds())
        val greeted = content.feeling(body)
        assertTrue(greeted.smile > content.smile)
        assertTrue(greeted.lift > 0f)
    }

    @Test
    fun `a reaction wakes a sleeping lost mascot for a moment`() {
        val lost = shapeAt(Mood.Lost.pose, 2.0)
        val body = run(Body(), listOf(0.0 to level, 1.0 to Felt.Force(0f, 16f, 16f)), 1.3)
        val startled = lost.feeling(body)
        assertTrue(startled.eyeOpenLeft > CLOSED)
        assertTrue(startled.sleep < lost.sleep)
    }
}
