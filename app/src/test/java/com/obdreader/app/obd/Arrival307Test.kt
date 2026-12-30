package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class Arrival307Test {
    private fun parked()=Arrival().apply {
        reply("0C",800.0,0)
        for(i in 0L..10L) reply("0D",0.0,i*1000)
        lost(15000)
    }

    @Test fun repeatedWaitDoesNotPostponeArrival() {
        val a=parked()
        a.lost(40000)
        assertFalse(a.due(104999,false,false))
        assertTrue(a.due(105000,false,false))
    }
    @Test fun restoredOrMovingOrExemptDisarms() {
        for(i in 0..3) {
            val a=parked()
            if(i==0) a.reply("0C",720.0,40000)
            if(i==1) a.reply("0D",1.0,40000)
            assertFalse(a.due(40000,i==2,i==3))
            assertFalse(a.due(110000,false,false))
        }
    }
    @Test fun missingOrMovingDoesNotArm() {
        val a=Arrival()
        a.lost(0)
        assertFalse(a.due(180000,false,false))
        a.reply("0C",1500.0,190000)
        a.reply("0D",50.0,190000)
        a.lost(195000)
        assertFalse(a.due(295000,false,false))
        a.reply("0D",0.0,300000)
        a.reply("0D",0.0,310000)
        a.lost(311000)
        assertFalse(a.due(411000,false,false))
    }
    @Test fun separatesWaitingFromDrivingAndDoesNotIntegrateGaps() {
        val trip=TripReplay.read(sequenceOf("Seconds,Speed,Engine RPM,Estimated fuel,Age ms FLOW,Age ms CVT,Link event",
            "0,0,850,1,0,0,","1,0,850,1,0,1000,","2,1,850,1,0,2000,",
            "14,0,850,1,0,3000,","15,,,,,,5","105,,,,,,14"))!!
        val r=trip.report
        assertEquals(1.0,r.idle,0.001)
        assertEquals(1.0,r.driving,0.001)
        assertEquals(2.0,r.running,0.001)
        assertEquals(91.0,r.tailWait!!,0.001)
        assertEquals(1.0/3600,r.warmFuel!!,1e-7)
        assertEquals(1,r.gaps.size)
        assertEquals(3000L,trip.frames.last().cvtAge)
        assertEquals(LinkEvent.ARRIVED,trip.linkEvents.last().second)
    }
}
