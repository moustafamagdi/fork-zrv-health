package com.obdreader.app.obd

import java.io.Writer
import kotlin.math.*

class TripReplay private constructor(val frames: List<Frame>) {
    data class Frame(val time: Double, val speed: Double?, val rpm: Double?, val coolant: Double?,
                     val cvt: Double?, val flow: Double?, val fix: Pair<Double, Double>?, val litres: Double?)
    enum class Kind { BRAKE, ACCEL, STOP }
    data class Event(val index: Int, val kind: Kind)
    val start = frames.first().time
    val duration = frames.last().time - start
    val segments = mutableListOf<MutableList<Int>>()
    val events = mutableListOf<Event>()
    val top = frames.asSequence().mapNotNull { it.speed }.maxOrNull()
    var distanceKm = 0.0
        private set
    var fuelSeconds = 0.0
        private set

    init {
        var last = -1
        var anchor = 0
        var stopped = -1
        var moving = false
        val previous = mutableMapOf<Kind, Double>()
        fun event(i: Int, kind: Kind) {
            if (frames[i].time - (previous[kind] ?: -10.0) >= 4.0) {
                events.add(Event(i, kind))
                previous[kind] = frames[i].time
            }
        }
        for ((i, f) in frames.withIndex()) {
            if (f.fix != null) {
                val gap = if (last < 0) Double.POSITIVE_INFINITY else f.time - frames[last].time
                if (last < 0 || gap > 10 || Route.metres(frames[last].fix!!, f.fix) > 150 + 90 * gap)
                    segments.add(mutableListOf())
                segments.last().add(i)
                last = i
            }
            if (i == 0) continue
            val prev = frames[i-1]
            val dt = f.time - prev.time
            if (dt <= 2 && prev.flow != null && f.flow != null) fuelSeconds += dt
            if (dt > 2 || prev.speed == null || f.speed == null) {
                anchor = i
                stopped = -1
                moving = false
                continue
            }
            distanceKm += (f.speed + prev.speed) * dt / 7200
            if (f.speed >= 5 || prev.speed >= 5) moving = true
            if (f.speed <= 1 && moving) {
                if (stopped < 0) stopped = i
                if (f.time - frames[stopped].time >= 3) {
                    event(stopped, Kind.STOP)
                    moving = false
                }
            } else stopped = -1
            val elapsed = f.time - frames[anchor].time
            if (elapsed >= 1) {
                val change = (f.speed - (frames[anchor].speed ?: f.speed)) / elapsed
                if (change > 10) event(i, Kind.ACCEL)
                if (change < -12) event(i, Kind.BRAKE)
                anchor = i
            }
        }
    }

    data class Slice(val start: Double, val litres: Double?)
    fun fuelSlices(): List<Slice> {
        val width = max(60.0, ceil(duration / 60.0 / 120) * 60)
        val size = max(1,ceil(duration / width).toInt())
        val sum = arrayOfNulls<Double>(size)
        for (i in 1 until frames.size) {
            val a = frames[i-1]
            val b = frames[i]
            if (a.flow == null || b.flow == null || b.time - a.time > 2) continue
            val bucket = floor((a.time - start)/width).toInt().coerceAtMost(size-1)
            val split = min(b.time, start + (bucket+1)*width)
            val perSecond = (a.flow+b.flow)/7200
            sum[bucket] = (sum[bucket] ?: 0.0) + (split-a.time)*perSecond
            if (split < b.time && bucket+1 < size)
                sum[bucket+1] = (sum[bucket+1] ?: 0.0) + (b.time-split)*perSecond
        }
        return sum.mapIndexed { i, litres -> Slice(i*width,litres) }
    }

    fun indexAt(seconds: Double): Int {
        val found = frames.binarySearchBy(seconds + start) { it.time }
        return if (found >= 0) found else (-found - 2).coerceIn(frames.indices)
    }

    fun export(out: Writer, gpx: Boolean) {
        require(segments.any { it.size >= 2 })
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        out.write(if (gpx) "<gpx version=\"1.1\" creator=\"ZR-V Health\" xmlns=\"http://www.topografix.com/GPX/1/1\"><trk>"
            else "<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Placemark><MultiGeometry>")
        for (part in segments.filter { it.size >= 2 }) {
            out.write(if (gpx) "<trkseg>" else "<LineString><coordinates>")
            for (index in part) {
                val (lat, lon) = frames[index].fix!!
                out.write(if (gpx) "<trkpt lat=\"$lat\" lon=\"$lon\"/>\n" else "$lon,$lat\n")
            }
            out.write(if (gpx) "</trkseg>" else "</coordinates></LineString>")
        }
        out.write(if (gpx) "</trk></gpx>" else "</MultiGeometry></Placemark></kml>")
    }

    companion object {
        fun read(lines: Sequence<String>): TripReplay? {
            val input = lines.iterator()
            if (!input.hasNext()) return null
            val header = input.next().removePrefix("\uFEFF")
            val titles = DriveTrack.splitCsv(header)
            fun col(name: String) = titles.indexOfFirst { it.startsWith(name) }
            val seconds = col("Seconds")
            if (seconds < 0) return null
            val rpm = col("Engine RPM")
            val speed = col("Speed")
            val coolant = col("Coolant")
            val cvt = col("CVT temperature")
            val rate = col("Fuel rate")
            val estimated = col("Estimated fuel")
            val maf = col("MAF airflow")
            val lambda = titles.indexOfFirst { it.contains("lambda") }
            val rows = ArrayList<Frame>()
            var total: Double? = null
            // Bound intermediate CSV storage even on multi-hour recordings.
            for (block in input.asSequence().filter { it.isNotBlank() }.chunked(1024)) {
                val fixes = Route.usableFixes(listOf(header) + block)
                for ((i, line) in block.withIndex()) {
                    val cells = if ('"' in line) DriveTrack.splitCsv(line) else line.split(',')
                    fun num(j: Int) = cells.getOrNull(j)?.toDoubleOrNull()?.takeIf { it.isFinite() }
                    val time = num(seconds) ?: continue
                    val prev = rows.lastOrNull()
                    if (time !in 0.0..604800.0 || (prev != null && time <= prev.time)) continue
                    val flow = (num(estimated) ?: num(rate) ?: FuelMath.flowLph(num(maf), num(lambda)))?.takeIf { it in 0.0..500.0 }
                    if (prev?.flow != null && flow != null && time - prev.time <= 2)
                        total = (total ?: 0.0) + (prev.flow + flow) * (time - prev.time) / 7200
                    rows.add(Frame(time, num(speed)?.takeIf { it in 0.0..400.0 }, num(rpm), num(coolant), num(cvt),
                        flow, fixes.getOrNull(i), total))
                }
            }
            return if (rows.isEmpty()) null else TripReplay(rows)
        }
    }
}
