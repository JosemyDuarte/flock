package dev.chemi.flock

import org.junit.Assert.assertEquals
import org.junit.Test

class AppSettingsTest {

    private val registry = listOf("clock", "planes", "pomodoro")

    @Test
    fun `with nothing stored every screen shows in registry order`() {
        assertEquals(registry, AppSettings().visible(registry))
    }

    @Test
    fun `a screen added to the registry joins after the stored order`() {
        val stored = AppSettings(order = listOf("pomodoro", "clock"))
        assertEquals(listOf("pomodoro", "clock", "planes"), stored.visible(registry))
    }

    @Test
    fun `ids of removed screens are ignored`() {
        val stored = AppSettings(order = listOf("gone", "planes"), hidden = setOf("gone"))
        assertEquals(listOf("planes", "clock", "pomodoro"), stored.visible(registry))
    }

    @Test
    fun `moving a screen shifts it within the full order and stops at the ends`() {
        val moved = AppSettings().moved("pomodoro", -1, registry)
        assertEquals(listOf("clock", "pomodoro", "planes"), moved.visible(registry))
        assertEquals(listOf("pomodoro", "clock", "planes"), moved.moved("pomodoro", -5, registry).visible(registry))
    }

    @Test
    fun `hidden screens are skipped but keep their place`() {
        val hidden = AppSettings().withVisible("planes", false, registry)
        assertEquals(listOf("clock", "pomodoro"), hidden.visible(registry))
        assertEquals(registry, hidden.withVisible("planes", true, registry).visible(registry))
    }

    @Test
    fun `the last visible screen can't be hidden`() {
        val one = AppSettings(hidden = setOf("planes", "pomodoro"))
        assertEquals(one, one.withVisible("clock", false, registry))
        assertEquals(listOf("clock"), one.visible(registry))
    }
}
