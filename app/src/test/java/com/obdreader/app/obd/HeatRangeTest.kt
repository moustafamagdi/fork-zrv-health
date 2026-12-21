package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class HeatRangeTest {
    private val header = "Seconds,Coolant (C),Oil temp (C),CVT temperature (C),Part"
    @Test fun gapsBoundariesAndZero() {
        val trip = TripReplay.read(sequenceOf(header,"0,0,,12,1","1,10,,13,1","2,,,14,1",
            "3,20,,15,1","4,30,,16,2","8,40,,17,2"))!!
        val data = TripHeat(trip).data
        val water = data.getValue(Temperature.COOLANT)!!
        assertEquals(0,water.low)
        assertEquals(5,water.high)
        assertEquals(5,water.count)
        assertEquals(20.0,water.mean,1e-8)
        assertEquals(listOf(0..1,3..3,4..4,5..5),water.runs)
        assertEquals(listOf(0..3,4..4,5..5),data.getValue(Temperature.CVT)!!.runs)
        assertNull(data[Temperature.OIL])
    }
    @Test fun cutsUseOnlyIncludedSamples() {
        val file = TripReplay.read(sequenceOf(header,"0,,30,,1","1,,40,,1","2,,80,,1","3,,85,,1"))!!
        val plan = TripPlan.original("drive.csv").split(file,2).last()
        val part = TripReplay.compose(plan,mapOf("drive.csv" to 0L)) { file }
        val oil = TripHeat(part).data.getValue(Temperature.OIL)!!
        assertEquals(82.5,oil.mean,1e-9)
        assertEquals(0,oil.low)
    }
    @Test fun adaptiveAverageAndRestarts() {
        val reference = DashRange(553,8.7,10.0,100L,40.0,2055.2)
        assertEquals(reference,DashRange.parse(reference.encode()))
        val result = reference.estimate(11.71,1.0,61.93)!!
        assertEquals(8.69,result.l100,0.01)
        assertEquals(533.9,result.km,0.1)
        assertNull(reference.estimate(12.0,1.0,0.0))
        val counter = DriveFuel("car",false,10.0,40.0)
        counter.update(1.71,21.93)
        counter.update(1.71,21.93)
        assertEquals(61.93,counter.pairedKm,1e-6)
        assertEquals(result.km,reference.estimate(counter.total,1.0,counter.pairedKm)!!.km,1e-6)
        val demo = DriveFuel("car",true,0.0)
        demo.update(4.0,55.0)
        assertEquals(0.0,demo.pairedKm,0.0)
    }

    @Test fun missingFlowIntervalsDoNotRaiseRange() {
        val tracker = FuelTripTracker()
        for (i in 0..4) tracker.update(i*1000L,if (i==2) null else 10.0,1.0,36.0,1500.0)
        assertEquals(0.02,tracker.pairedKm,1e-8)
        tracker.reset()
        assertEquals(0.0,tracker.pairedKm,1e-8)
    }

    @Test fun dashboardReferenceIndependentOfReserve() {
        val d = DashRange(553,8.7,10.0,100L)
        assertEquals(d,DashRange.parse(d.encode()))
        assertEquals(553.0,d.estimate(10.0,1.0,0.0)!!.km,1e-9)
        assertEquals(453.0,d.estimate(18.7,1.0,100.0)!!.km,1e-9)
        assertEquals(0.0,d.estimate(100.0,1.0,100.0)!!.km,1e-9)
        assertNull(d.estimate(9.0,1.0,0.0))
        assertNull(DashRange.parse("553|0|1|123"))
        assertNull(DashRange.parse("553|NaN|1|123"))
        val full = FuelReserve.ranges(57.0,8.7,0)!!
        val reserved = FuelReserve.ranges(57.0,8.7,1)!!
        assertEquals(81.90,full.usableRangeKm-reserved.usableRangeKm,0.01)
        assertEquals(553.0,d.estimate(10.0,1.0,0.0)!!.km,1e-9)
    }
}
