package com.obdreader.app.obd

/** Recorded evidence only. Arrival wait is outside the sensor timeline. */
internal class TripReport(trip:TripReplay) {
    data class Gap(val from:Double,val to:Double,val anchor:Int)
    val gaps=mutableListOf<Gap>()
    var running=0.0
        private set
    var driving=0.0
        private set
    var idle=0.0
        private set
    var warmFuel:Double?=null
        private set
    var warmSeconds=0.0
        private set
    val tailWait:Double?
    init {
        val rows=trip.frames
        val end=trip.linkEvents.lastOrNull()
        tailWait=if(end?.second in listOf(LinkEvent.STOP,LinkEvent.ARRIVED,LinkEvent.ERROR) &&
            trip.linkEvents.any { it.first>=rows.last().time-1 && it.second in
                listOf(LinkEvent.LOST,LinkEvent.IGNITION,LinkEvent.BLUETOOTH) })
            (end!!.first-rows.last().time).takeIf { it>=1 } else null

        var warm=true
        var previous:Double?=null
        var anchor=0
        // Use the older of the two ECU timestamps. Repeated phone rows cannot fill an ECU gap.
        for ((i,b) in rows.withIndex()) {
            if (i>0) {
                val a=rows[i-1]
                val dt=b.time-a.time
                if(a.part!=b.part) { warm=false; previous=null; anchor=i }
                else if(dt>0 && dt<=2) {
                    val on=(a.rpm ?: 0.0)>500 && (b.rpm ?: 0.0)>500
                    if(on) running+=dt
                    if(a.speed!=null && b.speed!=null) {
                        if(a.speed>0 || b.speed>0) driving+=dt
                        else if(on) {
                            idle+=dt
                            if(warm && a.flow!=null && b.flow!=null) {
                                warmFuel=(warmFuel ?: 0.0)+(a.flow+b.flow)*dt/7200
                                warmSeconds+=dt
                            }
                        }
                    }
                } else if(dt>5) warm=false
            }
            if((b.speed ?: 0.0)>0) warm=false
            if(b.rpm==null || b.speed==null) continue
            val fresh=(b.time-trip.start-maxOf(b.rpmAge ?: 0,b.speedAge ?: 0)/1000.0).coerceAtLeast(0.0)
            val last=previous
            if(last!=null && fresh-last>5) {
                gaps.add(Gap(last,fresh,anchor))
                warm=false
            }
            if(last==null || fresh>last) { previous=fresh; anchor=i }
        }
    }
}
