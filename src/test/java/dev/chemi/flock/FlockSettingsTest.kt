package dev.chemi.flock

import org.junit.Assert.assertEquals
import org.junit.Test

class FlockSettingsTest {

    @Test
    fun `stored settings read back unchanged`() {
        val settings = FlockSettings(
            baseColor = 0xFF112233,
            animation = DigitAnimation.SLIDE,
            animationSeconds = 1.2f,
            workStart = 8 * 60 + 30,
            workEnd = 17 * 60,
            showSeconds = true,
            moments = listOf(ColorMoment(7 * 60, 0xFF445566, "Coffee")),
        )
        assertEquals(settings, decodeSettings(encodeSettings(settings)))
    }

    @Test
    fun `missing, malformed or invalid settings fall back to the defaults`() {
        assertEquals(FlockSettings(), decodeSettings(null))
        assertEquals(FlockSettings(), decodeSettings("not json"))
        assertEquals(FlockSettings(), decodeSettings("""{"workStart": 600, "workEnd": 540}"""))
        val unsorted = """{"moments": [{"at": 720, "color": 1, "label": "b"}, {"at": 600, "color": 1, "label": "a"}]}"""
        assertEquals(FlockSettings(), decodeSettings(unsorted))
    }

    @Test
    fun `an edited moment moves to its new time and stays in order`() {
        val a = ColorMoment(8 * 60, 1, "a")
        val b = ColorMoment(12 * 60, 2, "b")
        val moved = FlockSettings(moments = listOf(a, b)).withMoment(a.copy(at = 13 * 60), replacing = a.at)
        assertEquals(listOf(b, a.copy(at = 13 * 60)), moved.moments)
    }

    @Test
    fun `an added moment at a taken minute replaces the old one`() {
        val a = ColorMoment(8 * 60, 1, "a")
        val added = FlockSettings(moments = listOf(a)).withMoment(ColorMoment(8 * 60, 2, "new"))
        assertEquals(listOf(ColorMoment(8 * 60, 2, "new")), added.moments)
    }
}
