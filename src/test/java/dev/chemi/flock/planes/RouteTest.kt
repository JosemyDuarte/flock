package dev.chemi.flock.planes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteTest {

    @Test
    fun `a callsign answer becomes a route labeled by airport codes`() {
        val route = parseRoute(
            """
            {"response":{"flightroute":{"callsign":"BAW742","callsign_iata":"BA742",
              "airline":{"name":"British Airways","icao":"BAW"},
              "origin":{"country_name":"United Kingdom","iata_code":"LHR","icao_code":"EGLL",
                "municipality":"London","name":"London Heathrow Airport","latitude":51.47},
              "destination":{"country_name":"Greece","iata_code":"HER","icao_code":"LGIR",
                "municipality":"Heraklion","name":"Heraklion International Airport"}}}}
            """.trimIndent(),
        )!!
        assertEquals("LHR → HER", route.label)
        assertEquals("BA742", route.flight)
        assertEquals("British Airways", route.airline)
        assertEquals(Airport("LHR", "London Heathrow Airport", "London", "United Kingdom"), route.origin)
    }

    @Test
    fun `an airport without an IATA code goes by its ICAO code`() {
        val route = parseRoute(
            """
            {"response":{"flightroute":{
              "origin":{"iata_code":"","icao_code":"EGTF","name":"Fairoaks"},
              "destination":{"icao_code":"EGLK","name":"Blackbushe"}}}}
            """.trimIndent(),
        )!!
        assertEquals("EGTF → EGLK", route.label)
        assertNull(route.flight)
    }

    @Test
    fun `an unknown callsign has no route`() {
        assertNull(parseRoute("""{"response":"unknown callsign"}"""))
    }

    @Test
    fun `an aircraft answer carries the airframe and the route`() {
        val (info, route) = parseAircraftInfo(
            """
            {"response":{"aircraft":{"type":"A320 232","manufacturer":"Airbus","registration":"G-EUYL",
              "registered_owner":"British Airways","url_photo":null},
             "flightroute":{"callsign_iata":"BA87ER",
              "origin":{"iata_code":"BUD","icao_code":"LHBP","name":"Budapest"},
              "destination":{"iata_code":"LHR","icao_code":"EGLL","name":"Heathrow"}}}}
            """.trimIndent(),
        )
        assertEquals(AircraftInfo("Airbus", "A320 232", "G-EUYL", "British Airways"), info)
        assertEquals("BUD → LHR", route?.label)
        assertEquals(null to null, parseAircraftInfo("""{"response":"unknown aircraft"}"""))
    }

    @Test
    fun `speed reads in the chosen units`() {
        assertEquals("298 km/h", speedText(161.0, Units.METRIC))
        assertEquals("161 kt", speedText(161.0, Units.IMPERIAL))
    }
}
