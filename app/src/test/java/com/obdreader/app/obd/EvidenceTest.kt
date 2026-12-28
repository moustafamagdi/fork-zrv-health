package com.obdreader.app.obd
import org.junit.Assert.*
import org.junit.Test
class EvidenceTest {
    @Test fun idleUsesFreshAirflowAndMissingTimeBreaksCoverage() {
        val f=FuelTripTracker()
        for(i in 0..10) {
            val before=f.pairedMs
            f.update(i*1000L,3.0,1.0,0.0,750.0)
            f.observeCoverage(i*1000L,f.pairedMs>before)
        }
        assertTrue(f.coveredUntil(10000))
        assertTrue(f.snapshot().idleLitresRaw>0)
        assertFalse(f.coveredUntil(16000))
        f.observeCoverage(17000,true)
        assertFalse(f.coveredUntil(17000))
    }
    @Test fun holdoutNeverTrainsItsOwnPrediction() {
        val id=java.util.UUID.randomUUID().toString()
        val fills=listOf(30.0,22.0,22.0,20.0).mapIndexed { i,l ->
            FillUp(1000L+i*1000L,l,1000.0+i*250,true,4.0,i*20.0,pairedKm=i*250.0,coverageEpoch=id,paidSar=1.0,litresSource="pump")
        }
        for (km in listOf(225.0,275.0)) {
            assertNotNull(FuelCalibration.evidence(listOf(fills[0],fills[1].copy(pairedKm=km)),id).assessment.result)
        }
        for (km in listOf(224.99,275.01)) {
            assertNull(FuelCalibration.evidence(listOf(fills[0],fills[1].copy(pairedKm=km)),id).assessment.result)
        }
        assertNull(FuelCalibration.evidence(fills+fills.last(),id).assessment.result)
        val half=fills.first().copy(atMs=1500,fullTank=false,litres=3.0)
        assertNull(FuelCalibration.evidence(fills.take(2)+half.copy(litresSource="amount"),id).assessment.result)
        assertEquals(25.0,FuelCalibration.evidence(fills.take(2)+half,id).assessment.result!!.actualLitres,1e-6)
        val e=FuelCalibration.evidence(fills,id)
        assertEquals(3,e.intervals)
        assertEquals(10.0,e.errors.last(),1e-6)
        assertEquals(64.0/60,e.assessment.result!!.factor,1e-6)
        assertNull(FuelCalibration.evidence(fills,"other").assessment.result)
        assertNull(FuelCalibration.evidence(fills.take(3)+fills.last().copy(litresSource="amount"),id).assessment.result)
        assertNull(FuelCalibration.evidence(fills.take(3)+fills.last().copy(pairedKm=600.0),id).assessment.result)
    }
}
