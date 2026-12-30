package com.obdreader.app.obd

/** Missing seconds refer to CSV coverage, not proof of a disconnected radio. */
class TripQuality(private val trip: TripReplay) {
    data class Coverage(val gaps: Int, val missing: Double, val fraction: Double, val present: Boolean)
    private val rows = trip.frames
    fun coverage(read: (TripReplay.Frame)->Double?): Coverage {
        var lost = 0.0
        var count = 0
        var gap = false
        var present = read(rows.first()) != null
        for (i in 1 until rows.size) {
            val a = rows[i-1]
            val b = rows[i]
            val dt = b.time-a.time
            if (read(b)!=null) present = true
            if (a.part != b.part) { gap = false; continue }
            val missing = dt>2 || read(a)==null || read(b)==null
            if (missing) {
                lost += dt
                if (!gap) count++
            }
            gap = missing
        }
        return Coverage(count,lost, if (trip.recorded>0) (1-lost/trip.recorded).coerceIn(0.0,1.0) else 0.0,present)
    }
    val speed = coverage { it.speed }
    val flow = coverage { it.flow }
    val rpm = coverage { it.rpm }
    val quality = coverage { if (it.flow!=null && it.rpm!=null) it.speed else null }.fraction
    val gpsKm: Double?
    var moving = 0.0
        private set
    var stopped = 0.0
        private set
    var unknown = 0.0
        private set
    init {
        var metres = 0.0
        var fixes = 0
        for (segment in trip.segments) {
            var anchor = rows[segment.first()]
            for (index in segment) {
                val f = rows[index]
                if (f.fix==anchor.fix) continue
                val dt = f.time-anchor.time
                val m = Route.metres(anchor.fix!!,f.fix!!)
                if (dt in 0.1..10.0 && m <= dt*65+10) {
                    if (m>=2 && (f.speed ?: 5.0)>=2) metres+=m
                    fixes++
                }
                anchor=f
            }
        }
        gpsKm = if (fixes>=2) metres/1000 else null
        for (i in 1 until rows.size) {
            val a=rows[i-1]
            val b=rows[i]
            val dt=b.time-a.time
            if (a.part!=b.part || dt>2 || a.flow==null || b.flow==null) continue
            val litres=(a.flow+b.flow)*dt/7200
            when {
                a.speed==null || b.speed==null -> unknown+=litres
                a.speed==0.0 && b.speed==0.0 -> stopped+=litres
                else -> moving+=litres
            }
        }
    }
    fun reached(sensor: Temperature, degrees: Int) =
        rows.firstOrNull { (sensor.read(it) ?: -100.0)>=degrees }?.let { it.time-trip.start }
}
