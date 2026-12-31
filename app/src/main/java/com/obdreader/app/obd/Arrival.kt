package com.obdreader.app.obd

/** One connection, including reconnects. Silence alone cannot establish arrival. */
internal class Arrival {
    private var ran = false
    private var firstZero = -1L
    private var lastZero = -1L
    private var waiting = -1L
    private var parked=false
    private var gpsStart = -1L
    private var gpsLast = -1L
    val pending get() = waiting>=0
    // A single speed spike can defer expiry but cannot discard the parked evidence.
    fun check(now:Long, gpsKmh:Double?, fixAt:Long, exempt:Boolean):Boolean {
        val hint = gpsKmh!=null && gpsKmh in 8.0..300.0 && now-fixAt in 0L..2000L
        if(!hint) {
            gpsStart=-1
            gpsLast=-1
        } else if(fixAt>gpsLast) {
            if(gpsStart<0 || fixAt-gpsLast>2000) gpsStart=fixAt
            gpsLast=fixAt
        }
        val expired=due(now,hint && gpsLast-gpsStart>=4000,exempt)
        return expired && !hint
    }

    fun motion() {
        parked=false
        firstZero = -1
        lastZero = -1
        waiting = -1
    }
    fun reply(key:String, value:Double, now:Long) {
        if (!value.isFinite()) return
        if (key=="0C" && value>500) {
            ran=true
            waiting=-1
        }
        if (key!="0D") return
        if (value!=0.0) { motion(); return }
        if(now<=lastZero) return
        if(lastZero<0 || now-lastZero>6000) firstZero=now
        lastZero=now
        if(now-firstZero>=8000) parked=true
    }
    fun lost(now:Long) {
        if (waiting<0 && ran && parked &&
            now-lastZero in 0..20000L) waiting=now
    }
    fun due(now:Long, moving:Boolean, exempt:Boolean):Boolean {
        if (moving || exempt) motion()
        return waiting>=0 && now-waiting>=90000
    }
}
