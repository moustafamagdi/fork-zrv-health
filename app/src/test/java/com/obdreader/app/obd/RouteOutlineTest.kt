package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The outline kept beside a recording gives "same route" exactly what reading the recording would. */
class RouteOutlineTest {

    private val header = "Time,Seconds,Engine RPM (rpm),Speed (km/h),Latitude,Longitude,Location accuracy (m)"

    /** A recording through [ways] (lat, lon), a fix about every 20 m, nudged sideways by [offsetDeg]. */
    private fun recording(ways: List<Pair<Double, Double>>, offsetDeg: Double = 0.0, idleRows: Int = 0): List<String> {
        val rows = mutableListOf(header)
        var t = 0.0
        repeat(idleRows) { rows += String.format(java.util.Locale.US, "t,%.1f,800,0,,,", t); t += 1.0 }
        for (i in 1 until ways.size) {
            val (a, b) = ways[i - 1] to ways[i]
            for (s in 0 until 60) {
                val f = s / 60.0
                rows += String.format(java.util.Locale.US, "t,%.1f,1500,43.7,%.7f,%.7f,5", t, a.first + (b.first - a.first) * f + offsetDeg, a.second + (b.second - a.second) * f)
                t += 1.0
            }
        }
        val last = ways.last()
        rows += String.format(java.util.Locale.US, "t,%.1f,800,0,%.7f,%.7f,5", t, last.first + offsetDeg, last.second)
        return rows
    }

    private val commute = listOf(-33.8800 to 151.2000, -33.8800 to 151.1880, -33.8700 to 151.1880, -33.8700 to 151.1760)

    private fun roundTrip(lines: List<String>, length: Long = 1234, modified: Long = 1_700_000_000_000): RouteOutline.Outline {
        val text = RouteOutline.encode(RouteOutline.of(lines), length, modified)
        assertNotNull(text)
        return RouteOutline.decode(text!!, length, modified)!!
    }

    @Test
    fun theOutlineHoldsExactlyTheRecordingsRouteAndFigures() {
        val lines = recording(commute, idleRows = 30)
        val direct = RouteOutline.of(lines)
        val kept = roundTrip(lines)
        assertEquals(direct.route.points, kept.route.points)
        assertEquals(direct.stats, kept.stats)
        assertNotNull(kept.stats)
    }

    @Test
    fun sameRouteGivesTheSameAnswerFromOutlines() {
        val now = recording(commute)
        for (other in listOf(recording(commute, offsetDeg = 0.0004), recording(commute.reversed()))) {
            assertEquals(
                RouteCompare.sameRoute(Route.parse(now), Route.parse(other)),
                RouteCompare.sameRoute(roundTrip(now).route, roundTrip(other).route),
            )
        }
        assertTrue(RouteCompare.sameRoute(roundTrip(now).route, roundTrip(recording(commute, offsetDeg = 0.0004)).route))
        assertFalse(RouteCompare.sameRoute(roundTrip(now).route, roundTrip(recording(commute.reversed())).route))
    }

    @Test
    fun aDriveWithoutLocationKeepsAnOutlineWithNoRoute() {
        val lines = listOf("Time,Seconds,Engine RPM (rpm),Speed (km/h)", "t,0,800,0", "t,1,1500,20", "t,2,1600,30")
        val kept = roundTrip(lines)
        assertTrue(kept.route.isEmpty)
        assertEquals(RouteOutline.of(lines).stats, kept.stats)
    }

    @Test
    fun anOutlineOfAnotherVersionOfTheRecordingIsntUsed() {
        val text = RouteOutline.encode(RouteOutline.of(recording(commute)), 1234, 99)!!
        assertNull(RouteOutline.decode(text, 1235, 99))
        assertNull(RouteOutline.decode(text, 1234, 100))
        assertNotNull(RouteOutline.decode(text, 1234, 99))
    }

    @Test
    fun aDamagedOrForeignFileIsntUsed() {
        val text = RouteOutline.encode(RouteOutline.of(recording(commute)), 1, 2)!!
        assertNull(RouteOutline.decode("hello", 1, 2))
        assertNull(RouteOutline.decode(text.replaceFirst("OBD2 Reader", "Other app"), 1, 2))
        assertNull(RouteOutline.decode(text + "abc,def\n", 1, 2))
        assertNull(RouteOutline.decode(text + "95.0,10.0\n", 1, 2))
        assertNull(RouteOutline.decode(text.replace("stats=", "stats=1,2,"), 1, 2))
        assertNull(RouteOutline.decode(text.replace("stats=", "stats=-5"), 1, 2))
        assertNull(RouteOutline.decode(text + "NaN,10.0\n", 1, 2))
        val noRoute = RouteOutline.encode(RouteOutline.of(listOf("Time,Seconds,Speed (km/h)", "t,0,0", "t,1,10", "t,2,20")), 1, 2)!!
        assertNull(RouteOutline.decode(noRoute.replace(Regex("stats=.*"), "stats=1,1,0,NaN,"), 1, 2))
    }

    @Test
    fun outlinesAreNamedAfterTheirRecording() {
        assertEquals("OBD2Reader_2026-12-11_080000.outline", RouteOutline.nameFor("OBD2Reader_2026-12-11_080000.csv"))
    }
}
