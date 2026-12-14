package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class HeadingTest {

    @Test
    fun pointsAndTurns() {
        assertEquals("N", Heading.point(0.0))
        assertEquals("N", Heading.point(359.0))
        assertEquals("N", Heading.point(-10.0))
        assertEquals("NE", Heading.point(47.0))
        assertEquals("E", Heading.point(90.0))
        assertEquals("SW", Heading.point(225.0))
        assertEquals("NW", Heading.point(330.0))
        assertEquals(20.0, Heading.diff(350.0, 10.0), 1e-9)
        assertEquals(-20.0, Heading.diff(10.0, 350.0), 1e-9)
        assertEquals(-180.0, Heading.diff(0.0, 180.0), 1e-9)
        assertEquals(1.0, Heading.wrap(361.0), 1e-9)
        assertEquals(359.0, Heading.wrap(-1.0), 1e-9)
        assertEquals("Heading north-east, 47 degrees", Heading.spoken(47.2, compass = false))
        assertEquals("Heading north, 0 degrees, by the phone's compass", Heading.spoken(359.7, compass = true))
    }

    /** Android's rotation matrix for a phone turned [yaw] degrees clockwise from north and tilted back [pitch] degrees from flat, row by row. */
    private fun matrix(yaw: Double, pitch: Double): FloatArray {
        // Start flat, screen up, top pointing north; tilt the top up by pitch (about the phone's x), then turn by yaw (about up).
        val p = Math.toRadians(pitch); val y = Math.toRadians(yaw)
        val tilt = arrayOf(doubleArrayOf(1.0, 0.0, 0.0), doubleArrayOf(0.0, cos(p), -sin(p)), doubleArrayOf(0.0, sin(p), cos(p)))
        val turn = arrayOf(doubleArrayOf(cos(y), sin(y), 0.0), doubleArrayOf(-sin(y), cos(y), 0.0), doubleArrayOf(0.0, 0.0, 1.0))
        val r = Array(3) { i -> DoubleArray(3) { j -> (0..2).sumOf { k -> turn[i][k] * tilt[k][j] } } }
        return FloatArray(9) { r[it / 3][it % 3].toFloat() }
    }

    @Test
    fun facingFlatUprightAndInBetween() {
        val (ux, uy) = Heading.screenUp(0)
        // Flat on the seat, top of the phone ahead: the top is the way.
        assertEquals(0.0, Heading.facing(matrix(0.0, 0.0), ux, uy)!!, 0.5)
        assertEquals(90.0, Heading.facing(matrix(90.0, 0.0), ux, uy)!!, 0.5)
        // Standing up in a mount, screen to the driver: into the screen is the way.
        assertEquals(135.0, Heading.facing(matrix(135.0, 90.0), ux, uy)!!, 0.5)
        // Leaning back halfway: still the same way.
        assertEquals(250.0, Heading.facing(matrix(250.0, 45.0), ux, uy)!!, 0.5)
        assertEquals(10.0, Heading.facing(matrix(10.0, 70.0), ux, uy)!!, 0.5)
    }

    @Test
    fun facingSideways() {
        // Landscape, phone on its right-hand side (rotation 1): the screen's up is the phone's left.
        assertEquals(-1f to 0f, Heading.screenUp(1))
        assertEquals(1f to 0f, Heading.screenUp(3))
        assertEquals(0f to -1f, Heading.screenUp(2))
        // A landscape phone standing in a mount, its left side up, screen to the driver, car heading east.
        // Its axes in the world: x points down, into the screen (-z) points east so z points west, and y = z × x points south.
        // Android's matrix holds those as columns; row by row it's the east, north and up parts.
        val r = floatArrayOf(
            0f, 0f, -1f,
            0f, -1f, 0f,
            -1f, 0f, 0f,
        )
        val (ux, uy) = Heading.screenUp(1)
        assertEquals(90.0, Heading.facing(r, ux, uy)!!, 0.5)
    }

    @Test
    fun facingNeedsADirection() {
        assertNull(Heading.facing(FloatArray(4), 0f, 1f))
        // A matrix with no sideways part to "up plus into the screen" gives no way either.
        val r = floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 1f)
        assertNull(Heading.facing(r, 0f, 1f))
    }

    @Test
    fun gpsWhileMovingCompassWhenStopped() {
        val t = HeadingTracker()
        t.declination = 12.0
        t.compass(80.0, 0)
        // Not moving yet: the compass, turned to true north.
        assertEquals(HeadingTracker.Source.COMPASS, t.reading(100).source)
        assertEquals(92.0, t.reading(100).degrees!!, 1e-9)
        // Pulling away: GPS's direction once over 7 km/h.
        t.gps(95.0, 1.5, 1000); t.compass(80.0, 1000)
        assertEquals(HeadingTracker.Source.COMPASS, t.reading(1000).source)
        t.gps(96.0, 3.0, 2000); t.compass(80.0, 2000)
        assertEquals(HeadingTracker.Reading(96.0, HeadingTracker.Source.GPS), t.reading(2000))
        // Slowing to 6 km/h keeps GPS (it only lets go under 5 km/h)...
        t.gps(97.0, 1.6, 3000); t.compass(80.0, 3000)
        assertEquals(HeadingTracker.Source.GPS, t.reading(3000).source)
        // ...and stopping hands over to the compass.
        t.gps(null, 0.0, 4000); t.compass(80.0, 4000)
        assertEquals(HeadingTracker.Source.COMPASS, t.reading(4000).source)
    }

    @Test
    fun lostGpsFallsBackToCompassThenNothing() {
        val t = HeadingTracker()
        t.gps(180.0, 10.0, 0)
        assertEquals(HeadingTracker.Source.GPS, t.reading(2_000).source)
        // A tunnel: no fixes for over three seconds, and no compass on this phone.
        assertEquals(HeadingTracker.Reading(null, HeadingTracker.Source.NONE), t.reading(3_500))
        // With a compass reading, that shows instead.
        t.compass(170.0, 3_400)
        assertEquals(HeadingTracker.Source.COMPASS, t.reading(3_500).source)
        // A compass reading that's gone quiet isn't shown either.
        assertEquals(HeadingTracker.Source.NONE, t.reading(6_000).source)
    }

    @Test
    fun compassIsSmoothedTheShortWayRound() {
        val t = HeadingTracker()
        t.compass(350.0, 0)
        t.compass(10.0, 50) // a jump across north moves a fifth of the 20° the short way, not 340° the long way
        assertEquals(354.0, t.reading(50).degrees!!, 1e-9)
        // After a long gap the new reading is taken as it is.
        t.compass(90.0, 5_000)
        assertEquals(90.0, t.reading(5_000).degrees!!, 1e-9)
    }
}
