package com.obdreader.app.obd
import org.junit.Test
import org.junit.Assert.*

class QualityTest {
    @Test fun exactTimestampsIdentifyShortGaps() {
        val trip=TripReplay.read(sequenceOf("Time,Seconds,Speed",
            "2026-01-01 23:59:59.980,0,10","2026-01-02 00:00:02.001,2,15"))!!
        assertEquals(2.021,trip.duration,.0001)
        assertEquals(1,TripQuality(trip).speed.gaps)
    }
    @Test fun replyStatsExpireAndReset() {
        val window = ReplyWindow()
        window.add(3000,5,0)
        repeat(60) { window.add(500,4,3) }
        assertEquals(75.0,window.stats()!!.percent,0.0)
        assertEquals(0,window.stats()!!.slow)
        window.reset()
        assertNull(window.stats())
    }
    @Test fun unavailableDoesNotMeanZero() {
        val t=TripReplay.read(sequenceOf("Seconds,Speed,Engine RPM,Estimated fuel,MAF airflow,Age ms FLOW",
            "0,0,750,1,2,0","1,0,750,1,2,0","5,36,1500,,2,6000","6,36,1500,3,2,0","7,36,1500,3,2,0"))!!
        val q=TripQuality(t)
        assertNull(t.frames[2].flow)
        assertEquals(1,q.flow.gaps)
        assertEquals(5.0,q.flow.missing,1e-6)
        assertEquals(1.0/3600,q.stopped,1e-6)
        assertEquals(3.0/3600,q.moving,1e-6)
        assertNull(q.gpsKm)
    }
    @Test fun lowCoverageDisablesOneLearningInterval() {
        val start=DashRange(500,8.0,0.0,1L,blocked=true)
        val end=DashRange(478,8.0,2.0,2L,25.0)
        assertEquals(0,end.learn(DashRange.parse(start.encode()),1.0).observations)
        assertEquals(1,end.learn(start.copy(blocked=false),1.0).observations)
    }
}
