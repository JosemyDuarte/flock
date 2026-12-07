package dev.chemi.flock

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreensTest {

    @Test
    fun `screen ids are unique`() {
        val ids = SCREENS.map { it.id }
        assertEquals(ids.distinct(), ids)
    }

    @Test
    fun `every screen's defaults survive a save and load`() {
        for (screen in SCREENS) assertRoundTrip(screen)
    }

    private fun <S : Any> assertRoundTrip(screen: Screen<S>) {
        val restored = Json.decodeFromString(screen.serializer, encode(screen.defaults, screen.serializer))
        assertEquals(screen.id, screen.defaults, restored)
    }
}
