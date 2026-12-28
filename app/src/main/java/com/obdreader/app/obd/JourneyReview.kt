package com.obdreader.app.obd

import kotlin.math.roundToLong

internal class JourneyReview(trip:TripReplay,val quality:TripQuality=TripQuality(trip)) {
    val gaps=mutableListOf<Pair<Double,Double>>()
    val measured:Double
    val eligible:Boolean
    var ready:Double?=null
        private set
    var move:TripReplay.Frame?=null
        private set
    var first:Double?=null
        private set
    init {
        var seconds=0.0
        val idle=ReadyToDrive()
        var startup=true
        for ((i,f) in trip.frames.withIndex()) {
            if (i>0) {
                val prior=trip.frames[i-1]
                val dt=f.time-prior.time
                if (prior.part!=f.part) startup=false
                else if(dt>2) {
                    gaps.add((prior.time-trip.start) to dt)
                    if (dt>ReadyToDrive.MAX_AGE_MS/1000.0) startup=false
                } else seconds+=dt
            }
            if (!startup) continue
            if ((f.speed ?: 0.0)>0) {
                move=f
                startup=false
                continue
            }
            if (first==null && f.speed==0.0 && (f.rpm ?: 0.0)>500) first=f.rpm
            val now=(f.localTime*1000).roundToLong()
            val result=idle.evaluate(true,now,f.rpm,f.rpmAge?.let { now-it },f.speed,f.speedAge?.let { now-it })
            if (ready==null && result.state==ReadyToDrive.State.READY) ready=f.time-trip.start
        }
        measured=seconds
        eligible=quality.quality>=.90 && gaps.none { it.second>30 } && trip.distanceKm>=1 && trip.consumption!=null
    }
}
