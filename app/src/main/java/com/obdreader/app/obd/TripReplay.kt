package com.obdreader.app.obd

import java.io.Writer
import kotlin.math.*

class TripReplay private constructor(val frames: List<Frame>) {
    internal val linkEvents=mutableListOf<Pair<Double,LinkEvent>>()
    data class Frame(val time: Double, val speed: Double?, val rpm: Double?, val coolant: Double?,
                     val cvt: Double?, val flow: Double?, val fix: Pair<Double, Double>?, val litres: Double?,
                     val oil: Double? = null, val part: Int = 0, val sample: Int = 0, val localTime: Double = time,
                     val sensors: List<String> = emptyList(), val available: Long = 0L,
                     val load:Double?=null, val maf:Double?=null, val tank:Double?=null,
                     val rpmAge:Long?=null, val speedAge:Long?=null,
                     val coolantAge:Long?=null, val cvtAge:Long?=null, val oilAge:Long?=null)
    internal val report by lazy { TripReport(this) }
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

    val breaks = mutableListOf<Int>()
    private var drivenSeconds = 0.0
    private var pairedKm = 0.0
    private var pairedFuel = 0.0
    val average get() = if (drivenSeconds > 0) distanceKm * 3600 / drivenSeconds else null
    val consumption get() = if (pairedKm > 0) pairedFuel * 100 / pairedKm else null
    val recorded get() = duration - breaks.sumOf { frames[it].time - frames[it-1].time }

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
            val boundary = i > 0 && frames[i-1].part != f.part
            if (boundary) {
                breaks.add(i)
                last = -1
                anchor = i
                moving = false
                stopped = -1
                previous.clear()
            }
            if (f.fix != null) {
                val gap = if (last < 0) Double.POSITIVE_INFINITY else f.time - frames[last].time
                if (last < 0 || gap > 10 || Route.metres(frames[last].fix!!, f.fix) > 150 + 90 * gap)
                    segments.add(mutableListOf())
                segments.last().add(i)
                last = i
            }
            if (i == 0 || boundary) continue
            val prev = frames[i-1]
            val dt = f.time - prev.time
            if (dt <= 2 && prev.flow != null && f.flow != null) fuelSeconds += dt
            if (dt > 2 || prev.speed == null || f.speed == null) {
                anchor = i
                stopped = -1
                moving = false
                continue
            }
            val km = (f.speed + prev.speed) * dt / 7200
            distanceKm += km
            drivenSeconds += dt
            if (prev.flow != null && f.flow != null) {
                pairedKm += km
                pairedFuel += (prev.flow + f.flow) * dt / 7200
            }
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
            if (a.part != b.part || a.flow == null || b.flow == null || b.time - a.time > 2) continue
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

    fun csv(out: Writer) {
        out.write("Seconds,Speed (km/h),Engine RPM,Coolant (C),Oil temp (C),CVT temperature (C),Estimated fuel (L/h),Part,Latitude,Longitude\n")
        for (f in frames) out.write(listOf(f.time - start, f.speed, f.rpm, f.coolant, f.oil, f.cvt, f.flow,
            f.part + 1, f.fix?.first, f.fix?.second).joinToString(",") { it?.toString().orEmpty() } + "\n")
    }

    companion object {
        fun compose(plan: TripPlan, starts: Map<String,Long>, load: (String) -> TripReplay): TripReplay {
            if (plan.original) return load(plan.pieces.first().name)
            val result = ArrayList<Frame>()
            var fuel: Double? = null
            val origin = starts.getValue(plan.pieces.first().name)
            for ((part, piece) in plan.pieces.withIndex()) {
                val rows = load(piece.name).frames
                val end = if (piece.last == Int.MAX_VALUE) rows.lastIndex else piece.last
                require(end in (piece.first + 1)..rows.lastIndex)
                val offset = (starts.getValue(piece.name) - origin) / 1000.0
                for (index in piece.first..end) {
                    val f = rows[index]
                    val time = offset + f.time
                    val prev = result.lastOrNull()
                    if (prev != null) {
                        val dt = time - prev.time
                        require(dt >= 0)
                        if (prev.part == part && dt <= 2 && f.flow != null && prev.flow != null)
                            fuel = (fuel ?: 0.0) + (prev.flow + f.flow) * dt / 7200
                    }
                    result.add(f.copy(time = time, part = part, sample = index, litres = fuel))
                }
            }
            return TripReplay(result)
        }

        fun read(lines: Sequence<String>): TripReplay? {
            val input = lines.iterator()
            if (!input.hasNext()) return null
            val header = input.next().removePrefix("\uFEFF")
            val titles = DriveTrack.splitCsv(header)
            fun col(name: String) = titles.indexOfFirst { it.startsWith(name) }
            val seconds = col("Seconds")
            if (seconds < 0) return null
            // Raw logs include milliseconds. Use them only while they agree with
            // the elapsed column (the phone's wall clock can change mid-drive).
            var origin: Long? = null
            fun precise(cell: String, elapsed: Double): Double {
                if (titles.firstOrNull()!="Time" || cell.length!=23) return elapsed
                val stamp = runCatching {
                    val h = cell.substring(11,13).toLong()
                    val m = cell.substring(14,16).toLong()
                    val s = cell.substring(17,19).toLong()
                    ((h*60+m)*60+s)*1000 + cell.substring(20).toLong()
                }.getOrNull() ?: return elapsed
                val base = origin ?: (stamp-(elapsed*1000).roundToLong()).also { origin=it }
                val delta = stamp-base
                val days = ((elapsed*1000-delta)/86400000).roundToLong()
                val actual = (delta+days*86400000)/1000.0
                return if (abs(actual-elapsed)<=.105) actual else elapsed
            }
            val rpm = col("Engine RPM")
            val speed = col("Speed")
            val coolant = col("Coolant")
            val cvt = col("CVT temperature")
            val oil = col("Oil temp")
            val section = titles.indexOf("Part")
            val link=titles.indexOf("Link event")
            val events=mutableListOf<Pair<Double,LinkEvent>>()
            val rate = col("Fuel rate")
            val estimated = col("Estimated fuel")
            val maf = col("MAF airflow")
            val load = col("Engine load")
            val tank = col("Fuel level")
            val rpmAge = titles.indexOf("Age ms 0C")
            val speedAge = titles.indexOf("Age ms 0D")
            val waterAge=titles.indexOf("Age ms 05")
            val cvtAge=titles.indexOf("Age ms CVT")
            val oilAge=titles.indexOf("Age ms 5C")
            val lambda = titles.indexOfFirst { it.contains("lambda") }
            val fields = titles.indices.filter { j ->
                j !in listOf(0,link,seconds,speed,rpm,coolant,cvt,oil,estimated,section) &&
                    !titles[j].startsWith("Age ms ") && !titles[j].startsWith("Lat") &&
                    !titles[j].startsWith("Long") && !titles[j].startsWith("Location")
            }.take(63)
            val sensors = fields.map { titles[it].take(52) }
            val measured = "Age ms FLOW" in titles
            val rows = ArrayList<Frame>()
            var total: Double? = null
            // Bound intermediate CSV storage even on multi-hour recordings.
            for (block in input.asSequence().filter { it.isNotBlank() }.chunked(1024)) {
                val fixes = Route.usableFixes(listOf(header) + block)
                for ((i, line) in block.withIndex()) {
                    val cells = if ('"' in line) DriveTrack.splitCsv(line) else line.split(',')
                    fun num(j: Int) = cells.getOrNull(j)?.toDoubleOrNull()?.takeIf { it.isFinite() }
                    val coarse = num(seconds)?.takeIf { it in 0.0..604800.0 } ?: continue
                    if(link>=0 && !cells.getOrNull(link).isNullOrBlank()) {
                        if(events.size<512) LinkEvent.parse(cells[link])?.let { events.add(coarse to it) }
                        continue
                    }
                    val time = precise(cells.first(),coarse)
                    val prev = rows.lastOrNull()
                    val part = (num(section)?.toInt() ?: 1) - 1
                    if (time !in 0.0..604800.0 || (prev != null &&
                        (time < prev.time || (time == prev.time && part == prev.part)))) continue
                    val flow = (if (estimated >= 0 && measured) num(estimated) else num(estimated) ?: num(rate) ?: FuelMath.flowLph(num(maf), num(lambda)))?.takeIf { it in 0.0..500.0 }
                    if (prev?.flow != null && prev.part == part && flow != null && time - prev.time <= 2)
                        total = (total ?: 0.0) + (prev.flow + flow) * (time - prev.time) / 7200
                    var mask = 0L
                    fields.forEachIndexed { bit,j -> if (num(j)!=null) mask = mask or (1L shl bit) }
                    rows.add(Frame(time, num(speed)?.takeIf { it in 0.0..400.0 }, num(rpm), num(coolant)?.takeIf(CoolantReading::usable), num(cvt),
                        flow, fixes.getOrNull(i), total, num(oil), part, rows.size, sensors=sensors,available=mask,
                        load=num(load)?.takeIf { it in 0.0..100.0 }, maf=num(maf), tank=num(tank)?.takeIf { it in 0.0..100.0 },
                        rpmAge=num(rpmAge)?.takeIf { it in 0.0..60000.0 }?.toLong(),
                        coolantAge=num(waterAge)?.takeIf { it>=0 }?.toLong(),
                        cvtAge=num(cvtAge)?.takeIf { it>=0 }?.toLong(),
                        oilAge=num(oilAge)?.takeIf { it>=0 }?.toLong(),
                        speedAge=num(speedAge)?.takeIf { it in 0.0..60000.0 }?.toLong()))
                }
            }
            return if (rows.isEmpty()) null else TripReplay(rows).also { it.linkEvents.addAll(events) }
        }
    }
}
