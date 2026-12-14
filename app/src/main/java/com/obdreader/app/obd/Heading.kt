package com.obdreader.app.obd

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Which way the car is heading, for the compass strip across the top of the Dashboard.
 *
 * While the car is moving, the heading is GPS's direction of travel: steady, and not thrown off by
 * the car's metal or where the phone sits. GPS can't tell which way the car faces when it's stopped,
 * so then the phone's own compass takes over, marked as such, because the car around it can pull
 * it a few degrees off. Nothing here is saved, and nothing leaves the phone.
 */
object Heading {

    val POINTS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
    private val NAMES = arrayOf("north", "north-east", "east", "south-east", "south", "south-west", "west", "north-west")

    /** Degrees in 0 until 360. */
    fun wrap(d: Double): Double = ((d % 360.0) + 360.0) % 360.0

    /** The shorter turn from [from] to [to], in -180 until 180 (positive is clockwise). */
    fun diff(from: Double, to: Double): Double = wrap(to - from + 180.0) - 180.0

    private fun index(d: Double) = (wrap(d) / 45.0).roundToInt() % 8

    /** The nearest of the eight compass points: N, NE, E and so on. */
    fun point(d: Double): String = POINTS[index(d)]

    /** What TalkBack reads: "Heading north-east, 47 degrees", with "by the phone's compass" when it isn't GPS. */
    fun spoken(d: Double, compass: Boolean): String =
        "Heading ${NAMES[index(d)]}, ${wrap(d).roundToInt() % 360} degrees" + if (compass) ", by the phone's compass" else ""

    /**
     * The screen's "up", in the phone's own axes (x to the right of the screen in its natural,
     * upright way round, y to its top), for each of Android's screen rotations (0 to 3, Surface.ROTATION_*).
     * The rotation is how the picture is turned, the opposite way to the phone: at 1 (90°) the phone
     * lies on its right-hand side, so the screen's up is the phone's left (-x).
     */
    fun screenUp(rotation: Int): Pair<Float, Float> = when (rotation and 3) {
        1 -> -1f to 0f
        2 -> 0f to -1f
        3 -> 1f to 0f
        else -> 0f to 1f
    }

    /**
     * The way the car points, in degrees from the north of the phone's rotation [r] (Android's 3 × 3
     * rotation matrix, row by row, from the phone's axes to east, north and up), or null if the phone's
     * position gives no clear direction.
     *
     * The driver faces the screen, so forward is "into the screen" when the phone stands up in a mount,
     * and towards the top of the screen when it lies flat. Adding the two covers both and anything in
     * between: the part pointing up or down drops out, and what's left points ahead.
     */
    fun facing(r: FloatArray, upX: Float, upY: Float): Double? {
        if (r.size < 9) return null
        // Forward in the phone's axes: the screen's up plus into the screen (the phone's -z).
        val east = r[0] * upX + r[1] * upY - r[2]
        val north = r[3] * upX + r[4] * upY - r[5]
        if (hypot(east, north) < 0.25f) return null
        return wrap(Math.toDegrees(atan2(east.toDouble(), north.toDouble())))
    }
}

/**
 * Picks the heading to show from GPS fixes and compass readings, which arrive as they come. Call
 * [reading] to ask what to show at a moment; all times are milliseconds on one clock.
 */
class HeadingTracker {

    enum class Source {
        /** GPS's direction of travel: the car is moving. */
        GPS,
        /** The phone's compass: stopped, or GPS has no direction (a tunnel, a car park, no permission). */
        COMPASS,
        /** Neither: no compass on this phone and no GPS direction. */
        NONE,
    }

    data class Reading(val degrees: Double?, val source: Source)

    /** Magnetic north to true north at the car's position, in degrees east (from the phone's model of the Earth's field). */
    var declination: Double = 0.0

    private var moving = false
    private var bearing: Double? = null
    private var bearingAt = Long.MIN_VALUE
    private var compass: Double? = null
    private var compassAt = Long.MIN_VALUE

    /**
     * A GPS fix: its direction of travel ([bearing], null if it has none) and [speedMs] in metres a
     * second (null if unknown), measured at [atMs]. Moving starts above [MOVING_MS] and stops below
     * [STOPPED_MS], so a car creeping in traffic doesn't flick between the two.
     */
    fun gps(bearing: Double?, speedMs: Double?, atMs: Long) {
        moving = when {
            speedMs == null -> false
            moving -> speedMs >= STOPPED_MS
            else -> speedMs >= MOVING_MS
        }
        this.bearing = bearing?.let { Heading.wrap(it) }
        bearingAt = atMs
    }

    /**
     * A compass reading, degrees from magnetic north (null if the phone's position gives none). Smoothed
     * a little, the shorter way round, so the strip doesn't shiver with every small vibration.
     */
    fun compass(magnetic: Double?, atMs: Long) {
        if (magnetic == null) return
        val m = Heading.wrap(magnetic)
        val last = compass
        compass = if (last == null || atMs - compassAt > STALE_COMPASS_MS) m else Heading.wrap(last + Heading.diff(last, m) * COMPASS_SMOOTHING)
        compassAt = atMs
    }

    /** What to show at [nowMs]. */
    fun reading(nowMs: Long): Reading {
        val b = bearing
        if (moving && b != null && nowMs - bearingAt <= STALE_GPS_MS) return Reading(b, Source.GPS)
        val c = compass
        if (c != null && nowMs - compassAt <= STALE_COMPASS_MS) return Reading(Heading.wrap(c + declination), Source.COMPASS)
        return Reading(null, Source.NONE)
    }

    companion object {
        /** About 7 km/h: GPS's direction is dependable from here. */
        const val MOVING_MS = 2.0
        /** About 5 km/h. */
        const val STOPPED_MS = 1.4
        /** GPS fixes come about once a second; three missed and its direction is out of date. */
        const val STALE_GPS_MS = 3_000L
        const val STALE_COMPASS_MS = 2_000L
        /** How far each compass reading moves the shown one towards it (readings come about 15 a second). */
        const val COMPASS_SMOOTHING = 0.2
    }
}
