package com.obdreader.app.obd

import java.io.IOException
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MotionRecoveryTest {
    @Test fun exactThresholdRequiresSustainedDistinctFixesAndMissingReplies() {
        val m=MotionRecovery()
        m.opened(0)
        for(t in 4000L..7999L step 500) {
            assertEquals(MotionRecovery.Action.NONE,m.tick(t,8.0,t,true))
            assertFalse(m.moving)
        }
        assertEquals(MotionRecovery.Action.NONE,m.tick(8000,8.0,8000,true))
        assertTrue(m.moving)
        assertEquals(MotionRecovery.Action.NONE,m.tick(8999,8.0,8000,true))
        assertEquals(MotionRecovery.Action.REOPEN,m.tick(9000,8.0,9000,true))
    }

    @Test fun startupWithoutAnyPid() {
        val m=MotionRecovery()
        m.opened(0)
        for(t in 0L..8000L step 1000) assertEquals(MotionRecovery.Action.NONE,m.tick(t,17.0,t,true))
        assertTrue(m.moving)
        assertEquals(MotionRecovery.Action.REOPEN,m.tick(9000,17.0,9000,true))
    }

    @Test fun noMovementOrNoFreshFix() {
        for(speed in listOf(null,0.0,7.9,Double.NaN,301.0,17.0)) {
            val m=MotionRecovery()
            m.opened(0)
            for(t in 0L..30000L step 500) {
                val at=if(speed==17.0) 0L else t
                assertEquals(MotionRecovery.Action.NONE,m.tick(t,speed,at,true))
                assertFalse(m.moving)
            }
        }
    }

    @Test fun backoffAndRecovery() {
        val m=MotionRecovery()
        m.opened(0)
        val attempts=mutableListOf<Long>()
        val limited=mutableListOf<Long>()
        for(t in 0L..150000L step 1000) {
            when(m.tick(t,17.0,t,true)) {
                MotionRecovery.Action.REOPEN -> { attempts.add(t); m.opened(t) }
                MotionRecovery.Action.LIMIT -> limited.add(t)
                else -> Unit
            }
        }
        assertEquals(listOf(9000L,24000L,54000L),attempts)
        assertEquals(listOf(114000L),limited)
        for(t in 151000L..182000L step 1000) {
            m.engineReply(t)
            assertEquals(MotionRecovery.Action.NONE,m.tick(t,17.0,t,true))
        }
        for(t in 183000L..190000L step 1000) m.tick(t,17.0,t,true)
        assertEquals(MotionRecovery.Action.REOPEN,m.tick(191000,17.0,191000,true))
    }

    @Test fun movingDuringIgnitionWaitJournalsBeforeCloseAndReopens() = runTest {
        val events=mutableListOf<String>()
        val m=MotionRecovery()
        val clock={ testScheduler.currentTime }
        val loop=ReconnectLoop<Int>(clock,{true},false,{it.message=="done"},{2},{events.add("wait")})
        loop.run(1,{ transport,connected ->
            connected()
            m.opened(clock())
            if(transport==2) {
                events.add("fresh")
                m.engineReply(clock())
                throw IOException("done")
            }
            coroutineScope {
                launch { m.watch(clock,{true},{if(clock()<12000) null else 17.0},clock,
                    { events.add(it.name) },{ events.add("close") },{ events.add("motion=$it") }) }
                IgnitionWait(clock,1800000L,{12.4},{false}).run()
            }
        },{})
        assertEquals(listOf("motion=true","MOTION_RETRY","close","wait","fresh"),events)
        assertTrue(clock() in 16000L..18000L)
    }

    @Test fun freshEcuDataDoesNotReopenWhileGpsIsMoving() {
        val m=MotionRecovery()
        m.opened(0)
        for(t in 0L..120000L step 1000) {
            if(t%4000==0L) m.engineReply(t)
            assertEquals(MotionRecovery.Action.NONE,m.tick(t,17.0,t,true))
        }
        assertTrue(m.moving)
        m.tick(121000,0.0,121000,true)
        assertFalse(m.moving)
    }

    @Test fun disabledAndManualStopStayStopped() = runTest {
        val m=MotionRecovery()
        val clock={testScheduler.currentTime}
        var allowed=false
        val job=launch { m.watch(clock,{allowed},{17.0},clock,{fail()},{fail()}) }
        advanceTimeBy(30000)
        allowed=true
        advanceTimeBy(3000)
        job.cancelAndJoin()
        advanceTimeBy(30000)
        assertFalse(m.moving)
    }
}
