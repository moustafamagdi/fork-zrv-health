package com.obdreader.app.obd

/** One scheduler per user connection. Backoff survives automatic reconnects. */
internal class CvtPace {
    private var due=0L
    private var strikes=0
    private var blocked=false
    var attempt=1
        private set
    fun allowed(now:Long,age:Long?,round:Long)=!blocked && now>=due && age!=null && age in 0L..2500L && round<2200
    fun suspendProbe(now:Long) {
        strikes=2
        due=now+120000
    }
    fun finish(now:Long,elapsed:Long,reply:ZrvCvt.Reply?,restored:Boolean) {
        if(reply?.refused==true) blocked=true
        attempt=if(reply?.retry==true) attempt%3+1 else 1
        if(!restored) { suspendProbe(now); return }
        strikes=if(elapsed>=2500 || reply?.degrees==null) strikes+1 else (strikes-1).coerceAtLeast(0)
        due=now+when {
            strikes>=2 -> 120000L
            strikes==1 -> 30000L
            else -> 10000L
        }
    }
}
