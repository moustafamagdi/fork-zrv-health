package com.obdreader.app.obd

/** One connection, including reconnects. Silence alone cannot establish arrival. */
internal class Arrival {
    private var ran = false
    private var firstZero = -1L
    private var lastZero = -1L
    private var waiting = -1L

    fun motion() {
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
        if (lastZero<0 || now-lastZero !in 0..6000L) firstZero=now
        lastZero=now
    }
    fun lost(now:Long) {
        if (waiting<0 && ran && firstZero>=0 && lastZero-firstZero>=8000 &&
            now-lastZero in 0..20000L) waiting=now
    }
    fun due(now:Long, moving:Boolean, exempt:Boolean):Boolean {
        if (moving || exempt) motion()
        return waiting>=0 && now-waiting>=90000
    }
}
