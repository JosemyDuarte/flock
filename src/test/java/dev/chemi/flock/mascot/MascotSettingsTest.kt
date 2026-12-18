package dev.chemi.flock.mascot

import dev.chemi.flock.signals.Link
import dev.chemi.flock.signals.Thresholds
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Test

class MascotSettingsTest {

    @Test
    fun `an edit that breaks an invariant leaves the thresholds as they were`() {
        val thresholds = Thresholds()
        assertEquals(thresholds, thresholds.edited { copy(stuffyAt = 1000.0) })
        assertEquals(thresholds, thresholds.edited { copy(coldBelow = 30.0) })
        assertEquals(850.0, thresholds.edited { copy(stuffyAt = 850.0) }.stuffyAt, 0.0)
    }

    @Test
    fun `the status line says why the link is down`() {
        val t = Instant.EPOCH
        assertEquals("Not connected", linkStatus(null))
        assertEquals("Connected", linkStatus(Link.Up(t)))
        assertEquals(
            "Token rejected: Invalid access token or password",
            linkStatus(Link.Down(t, "Token rejected: Invalid access token or password")),
        )
        assertEquals("Disconnected", linkStatus(Link.Down(t)))
    }
}
