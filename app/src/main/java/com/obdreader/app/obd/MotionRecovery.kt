package com.obdreader.app.obd

/** A motion hint can trigger a new transport, never a vehicle sample.
 * Owned by one connect job, including its retries. Main dispatcher only. */
internal class MotionRecovery {
    val arrival=Arrival()
    enum class Action { NONE, REOPEN, LIMIT }
    private var since=-1L
    private var fix=-1L
    private var lastReply=0L
    private var healthySince=-1L
    private var attempts=0
    private var due=0L
    private var limited=false
    var moving=false
        private set

    fun opened(now:Long) {
        resetMotion()
        lastReply=now
        healthySince=-1
    }

    private fun resetMotion() {
        since=-1
        fix=-1
        moving=false
    }

    fun engineReply(now:Long) {
        if(now<lastReply) return
        if(healthySince<0 || now-lastReply>5000) healthySince=now
        lastReply=now
        if(now-healthySince>=30000) {
            attempts=0
            limited=false
            due=0
        }
    }

    suspend fun watch(now:()->Long,enabled:()->Boolean,speed:()->Double?,fixAt:()->Long,
                      report:(LinkEvent)->Unit,close:()->Unit,onMotion:(Boolean)->Unit={}) {
        while(true) {
            kotlinx.coroutines.delay(250)
            val active=enabled()
            val hint=if(active) speed() else null
            val before=moving
            val action=tick(now(),hint,fixAt(),active)
            if(before!=moving) onMotion(moving)
            when(action) {
                Action.NONE -> Unit
                Action.LIMIT -> report(LinkEvent.MOTION_LIMIT)
                Action.REOPEN -> {
                    report(LinkEvent.MOTION_RETRY)
                    close()
                    throw java.io.IOException("No engine data during sustained motion")
                }
            }
        }
    }

    fun tick(now:Long,speed:Double?,at:Long,enabled:Boolean):Action {
        if(!enabled || speed==null || speed !in 8.0..300.0 || now-at !in 0L..2000L || at<fix) {
            resetMotion()
            return Action.NONE
        }
        if(since<0 || at-fix>2000) since=at
        fix=at
        moving=at-since>=4000
        if(!moving || now-lastReply<9000 || now<due || limited) return Action.NONE
        if(attempts>=3) {
            limited=true
            return Action.LIMIT
        }
        due=now+(15000L shl attempts)
        attempts++
        return Action.REOPEN
    }
}
