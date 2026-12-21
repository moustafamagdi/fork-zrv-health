package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class InsightsTest {
    @Test fun gapsWarnOnceAndRearm() {
        val w = SignalWatch()
        assertTrue(w.check(0,setOf("CVT","RPM")).isEmpty())
        assertTrue(w.check(14999,setOf("RPM")).isEmpty())
        assertEquals(setOf("CVT"),w.check(15000,setOf("RPM")))
        assertTrue(w.check(18000,setOf("RPM")).isEmpty())
        w.check(19000,setOf("RPM","CVT"))
        assertEquals(setOf("CVT"),w.check(35000,setOf("RPM")))
    }
    @Test fun snapshotsHandleMissingOil() {
        val v = VehicleSnapshot(22,84.0,57.0,null,13.9,0.0,751.0)
        assertEquals(v,VehicleSnapshot.parse(v.encode()))
        assertNull(VehicleSnapshot.parse("22|NaN|||||"))
        assertNull(VehicleSnapshot.parse(""))
    }
    @Test fun learningRequiresMeaningfulIntervals() {
        val first = DashRange(500,10.0,1.0,100,0.0)
        val second = DashRange(476,10.0,3.0,200,20.0).learn(first,1.0)
        assertEquals(1.1,second.gain,1e-8)
        assertEquals(1,second.observations)
        assertEquals(second,DashRange.parse(second.encode()))
        assertEquals(first,DashRange.parse("500|10.0|1.0|100|0.0|"))
        assertEquals(1,second.copy(km=490,atMs=300).learn(second,1.0).observations)
        assertEquals(0,first.copy(km=100,atMs=300,raw=4.0,distanceStart=30.0).learn(first,1.0).observations)
        assertEquals(454.0,second.estimate(5.0,1.0,40.0)!!.km,1e-8)
    }
    @Test fun weeklyBoundariesAndWeightedConsumption() {
        fun drive(end: Long, km: Double, fuel: Double?) =
            TripSummary(0,end,km,600,700,100,null,null,null,emptyMap(),fuelLitres=fuel)
        val week = DriveWeek(listOf(drive(99,1.0,1.0),drive(100,10.0,1.0),
            drive(105,30.0,2.0),drive(108,8.0,null),drive(110,5.0,4.0)),100,110)
        assertEquals(3,week.count)
        assertEquals(48.0,week.km,1e-8)
        assertEquals(40.0,week.measuredKm,1e-8)
        assertEquals(7.5,week.average!!,1e-8)
        assertNull(DriveWeek(emptyList(),100,110).average)
    }
    @Test fun chartNeverBridgesLostSamplesOrRecordings() {
        val trip = TripReplay.read(sequenceOf("Seconds,Speed (km/h),Engine RPM,Estimated fuel,Part",
            "0,20,1200,2,1","1,30,1300,,1","2,30,1400,3,1","3,40,1500,4,2"))!!
        val h = TripHeat(trip)
        assertEquals(listOf(0..0,2..2,3..3),h.stats { it.flow }!!.runs)
        assertEquals(listOf(0..2,3..3),h.stats { it.rpm }!!.runs)
        assertEquals(30.0,h.stats { it.speed }!!.mean,1e-8)
    }
}
