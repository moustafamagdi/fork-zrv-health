package com.obdreader.app.obd

/**
 * What "same route as last time" needs from a recorded drive: its route and its figures
 * ([RouteCompare.Stats]). Worked out from the recording once and kept beside it, in the app's own
 * drives folder (never backed up, never shared, deleted with the drive), so a drive summary
 * doesn't read dozens of older recordings in full each time it opens.
 *
 * The outline says which recording it came from (its size and last change), so a recording that
 * has changed since is read again. A drive without location keeps an outline too, with no route,
 * so it isn't read again just to find that out.
 */
object RouteOutline {

    /** The file extension: the recording's own name with this one instead of csv. */
    const val EXTENSION = "outline"

    private const val MAGIC = "OBD2 Reader route outline 1"

    /** No outline is kept for a route with more points than this (about 8 hours of fixes). */
    const val MAX_POINTS = 30_000

    data class Outline(val route: Route, val stats: RouteCompare.Stats?)

    /** The outline of a recording, from its lines (the same as reading the recording itself). */
    fun of(lines: List<String>): Outline = Outline(Route.parse(lines), RouteCompare.Stats.parse(lines))

    /** The outline as text, for the recording of [sourceLength] bytes last changed at [sourceModified]. Null if it's too big to keep. */
    fun encode(o: Outline, sourceLength: Long, sourceModified: Long): String? {
        if (o.route.points.size > MAX_POINTS) return null
        return buildString {
            append(MAGIC).append('\n')
            append("source=").append(sourceLength).append(',').append(sourceModified).append('\n')
            append("stats=")
            o.stats?.let { s ->
                append(s.seconds).append(',').append(s.drivingSeconds).append(',').append(s.idleSeconds).append(',')
                append(s.averageKmh?.toString().orEmpty()).append(',').append(s.topKmh?.toString().orEmpty())
            }
            append('\n')
            // Every point exactly as worked out from the recording, so comparing outlines gives the same answer.
            for ((lat, lon) in o.route.points) append(lat).append(',').append(lon).append('\n')
        }
    }

    /**
     * The outline in [text], or null when it isn't one, is damaged, or was made from a different
     * version of the recording (another size or last change than [sourceLength] and [sourceModified]).
     */
    fun decode(text: String, sourceLength: Long, sourceModified: Long): Outline? {
        val lines = text.lineSequence().iterator()
        if (!lines.hasNext() || lines.next() != MAGIC) return null
        if (!lines.hasNext() || lines.next() != "source=$sourceLength,$sourceModified") return null
        if (!lines.hasNext()) return null
        val statsLine = lines.next()
        if (!statsLine.startsWith("stats=")) return null
        val statsText = statsLine.removePrefix("stats=")
        val stats = if (statsText.isEmpty()) null else {
            val f = statsText.split(',')
            if (f.size != 5) return null
            fun count(t: String) = t.toIntOrNull()?.takeIf { it >= 0 }
            fun speed(t: String) = t.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }
            RouteCompare.Stats(
                count(f[0]) ?: return null, count(f[1]) ?: return null, count(f[2]) ?: return null,
                if (f[3].isEmpty()) null else speed(f[3]) ?: return null,
                if (f[4].isEmpty()) null else speed(f[4]) ?: return null,
            )
        }
        val points = ArrayList<Pair<Double, Double>>()
        for (line in lines) {
            if (line.isEmpty()) continue
            if (points.size >= MAX_POINTS) return null
            val comma = line.indexOf(',')
            if (comma < 0) return null
            val lat = line.substring(0, comma).toDoubleOrNull() ?: return null
            val lon = line.substring(comma + 1).toDoubleOrNull() ?: return null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
            points += lat to lon
        }
        return Outline(Route.of(points), stats)
    }

    /** The outline file's name for the recording called [recordingName] ("OBD2Reader_2026-12-11_080000.csv"). */
    fun nameFor(recordingName: String): String = recordingName.substringBeforeLast('.') + "." + EXTENSION
}
