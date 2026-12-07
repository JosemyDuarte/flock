package dev.chemi.flock.planes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AircraftTest {

    @Test
    fun `an adsb lol response becomes aircraft sorted by distance`() {
        val body = """
            {"ac":[
              {"hex":"406531","flight":"BAW87ER ","r":"G-EUYL","t":"A320","alt_baro":2525,"alt_geom":3350,"gs":161.0,"track":89.7,
               "dst":10.0,"dir":271.6,"squawk":"5166"},
              {"hex":"4ca9ba","flight":"EIN38A  ","t":"A21N","alt_baro":"ground","dst":1.0,"dir":12.0},
              {"hex":"abcdef","flight":"NOPOS"}
            ],"msg":"No error"}
        """.trimIndent()
        val aircraft = parseAircraft(body)
        assertEquals(listOf("4ca9ba", "406531"), aircraft.map { it.id })
        val near = aircraft[0]
        assertEquals("EIN38A", near.callsign)
        assertNull(near.altitudeFt)
        assertEquals(true, near.onGround)
        assertEquals(false, aircraft[1].onGround)
        assertNull(near.trackDeg)
        val far = aircraft[1]
        assertEquals(3350, far.altitudeFt)
        assertEquals(18.52, far.distanceKm, 1e-9)
        assertEquals(271.6, far.bearingDeg, 1e-9)
    }

    @Test
    fun `units read the way they are written`() {
        assertEquals("ground", altitudeText(null, onGround = true, Units.METRIC))
        assertEquals("10,000 ft", altitudeText(10_000, onGround = false, Units.IMPERIAL))
        assertEquals("—", altitudeText(null, onGround = false, Units.METRIC))
        assertEquals("5.0 km", distanceText(5.0, Units.METRIC))
        assertEquals("10 nm", distanceText(18.52, Units.IMPERIAL))
    }
}
