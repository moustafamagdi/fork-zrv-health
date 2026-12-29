package com.obdreader.app.obd

/** Monotonic ECU reply times. Never feed the phone, temperature, or voltage into this clock. */
internal class EngineLink(private val start:Long,private val expected:Set<String>) {
    private val seen=mutableMapOf<String,Long>()
    private var speed=0.0
    private var resumed=start
    var cycleAt=start
        private set
    fun reply(key:String,value:Double,at:Long) {
        if(key !in expected || !value.isFinite() || at<(seen[key] ?: start)) return
        if(key=="0D") speed=value
        seen[key]=at
    }
    fun pause(now:Long) { resumed=now; cycleAt=now }
    fun completed(now:Long) { cycleAt=now }
    fun moving(now:Long)=speed>0 && seen["0D"]?.let { now-it in 0..30000L }==true
    fun age(now:Long)=if(expected.isEmpty() || seen.size!=expected.size) null
        else seen.values.minOrNull()?.let { now-it }
    fun delayed(now:Long)=(age(now) ?: (now-start))>=5000
    fun restart(now:Long):Boolean {
        if(expected.isEmpty() || now-resumed<9000) return false
        // A hung exchange must not keep a connected-looking session alive indefinitely.
        if(now-cycleAt>=18000) return true
        val last=seen.values.maxOrNull() ?: start
        return (moving(now) && now-last>=9000) ||
            (now-last>=15000 && seen.isNotEmpty()) ||
            ((age(now) ?: 0)>=15000 && now-last<5000)
    }
}
