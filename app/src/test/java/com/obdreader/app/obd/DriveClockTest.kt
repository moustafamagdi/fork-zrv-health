package com.obdreader.app.obd
import org.junit.Assert.*
import org.junit.Test

class DriveClockTest {
    @Test fun wallTimeAndCoverageAreIndependent() {
        val clock = DriveClock()
        clock.transition(true,100); clock.transition(true,600)
        clock.transition(false,10100); clock.transition(true,30100)
        assertEquals(12000L,clock.elapsed(32100))
        assertFalse(DriveClock.reliable(12000,11000,6000))
        assertTrue(DriveClock.reliable(12000,11000,11000))
    }
    @Test fun tolerateSlowRepliesButNeverBridgeDisconnects() {
        val s = DrivingScore()
        val f = FuelTripTracker()
        fun tick(t:Long) {
            s.update(t,36.0,1500.0,null,null,null,limitMs=DriveClock.MAX_MS)
            f.update(t,5.0,1.0,36.0,1500.0,limitMs=DriveClock.MAX_MS)
        }
        tick(100); tick(4100); tick(11000)
        s.interruptSamples(); f.interruptSamples(); tick(12000)
        assertEquals(.04,s.result(DrivingScore.Style.values().first()).distanceKm,.00001)
        assertEquals(4000L,f.pairedMs)
        assertEquals(FuelMath.flowLph(5.0,1.0)!!/900,f.snapshot().litresRaw,.00001)
    }
}
