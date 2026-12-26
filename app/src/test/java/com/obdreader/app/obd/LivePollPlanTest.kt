package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class LivePollPlanTest {
    private val dashboard = Pids.dashboard.filter { it.hex in setOf("0C","0D","04","11","05","0F","10") }
    private fun byHex(hex:String) = (Pids.dashboard + Pids.extra + CarCoverage.STAND_INS.map { it.pid }).first { it.hex == hex }
    private val extras = listOf("42","0E","44","2F").map(::byHex)
    private val core = setOf("0C","0D","10")

    @Test fun deadlineCadenceIsIndependentOfPhoneAutoAndBackgroundFocus() {
        // The field recording had ~1.5s median and 3.7s p95 rounds. Exercise both,
        // with and without focus (phone graphs, AA, background/recording all use same planner).
        for (duration in listOf(1500L,3700L)) for (focus in listOf(emptySet(),setOf("0E"),setOf("42","05","0F"))) {
            val plan=LivePollPlan(dashboard,extras,emptyMap())
            val times=mutableMapOf<String,MutableList<Long>>()
            var now=0L
            for (cycle in 0..180) {
                val wanted=plan.wanted(now,cycle,focus,false)
                val hex=wanted.map{it.hex}
                assertEquals(hex.size,hex.distinct().size)
                assertTrue(hex.containsAll(core))
                assertTrue(hex.take(3).containsAll(core))
                assertTrue(hex.count{it in setOf("42","05","0F")}<=2)
                val samples=wanted.mapIndexed { i,p -> p.hex to (now+100+10L*i) }.toMap()
                samples.forEach { (k,t) -> times.getOrPut(k){mutableListOf()}.add(t) }
                plan.completed(wanted,samples,now+duration)
                now += duration
            }
            for (k in listOf("42","05","0F")) {
                val observed=times.getValue(k)
                assertTrue(k+" "+observed.zipWithNext().map{it.second-it.first},
                    observed.zipWithNext().all{it.second-it.first in 4900L..11500L})
                assertTrue(observed.size>10)
            }
        }
    }

    @Test fun actualSupportedStandInsAreScheduledNotUnsupportedStandardPids() {
        val base=dashboard.filterNot{it.hex in setOf("05","0F","10")} + listOf("67","68","66").map(::byHex)
        val plan=LivePollPlan(base,extras + byHex("67") + byHex("68"),mapOf("67" to "05","68" to "0F","66" to "10"))
        var now=0L
        val observed=mutableSetOf<String>()
        repeat(30) { cycle ->
            val wanted=plan.wanted(now,cycle,setOf("05","0F","67","68","42"),true)
            val hex=wanted.map{it.hex}
            assertFalse(hex.any{it in setOf("05","0F","10")})
            assertTrue(hex.take(3).containsAll(setOf("0C","0D","66")))
            observed.addAll(hex)
            plan.completed(wanted,hex.associateWith{now+20},now+1500)
            now+=1500
        }
        assertTrue(observed.containsAll(setOf("42","67","68","66")))
    }

    @Test fun silentVoltageRetriesAreBoundedAndRecoveryIsPromptWithoutCatchup() {
        val plan=LivePollPlan(dashboard,extras,emptyMap())
        var now=0L
        val tries=mutableListOf<Long>()
        repeat(90) { cycle ->
            val wanted=plan.wanted(now,cycle,setOf("42"),false)
            assertTrue(wanted.map{it.hex}.containsAll(core))
            if(wanted.any{it.hex=="42"}) tries+=now
            val values=wanted.filter{it.hex!="42" || now>=72000}.associate{it.hex to now+500}
            plan.completed(wanted,values,now+1500)
            now+=1500
        }
        assertTrue(tries.size>5)
        assertTrue(tries[1]-tries[0]>=5000)
        assertTrue(tries[2]-tries[1]>=30000)
        assertTrue(tries[3]-tries[2]>=30000)
        assertTrue(tries.zipWithNext().all{it.second-it.first>=5000})
        assertTrue(tries.zipWithNext().any{it.first>=72000 && it.second-it.first in 5000..9000})
    }

    @Test fun sourcesAgeValuesAndFuelGateAreOnePolicy() {
        val r=SampleFreshness.reading("0F",24.0,1000,"ECU_UNIDENTIFIED:68",10310)!!
        assertEquals(9310L,r.age(10310));assertEquals("ECU_UNIDENTIFIED:68",r.source)
        assertNull(SampleFreshness.reading("0F",24.0,1000,"ECU_UNIDENTIFIED:68",16001))
        assertNull(SampleFreshness.reading("0C",800.0,1000,"ECU_UNIDENTIFIED:0C",6001))
        assertNull(SampleFreshness.reading("VOLT",14.5,1000,"ECU_UNIDENTIFIED:42",16001))
        assertNull(SampleFreshness.reading("05",85.0,1000,null,2000))
        val adapter=SampleFreshness.Reading(12.3,1000,"ADAPTER:ATRV")
        assertNull(SampleFreshness.voltage(null,adapter,true))
        assertEquals(adapter,SampleFreshness.voltage(null,adapter,false))
        val module=SampleFreshness.Reading(14.5,1000,"ECU_UNIDENTIFIED:42")
        assertEquals(module,SampleFreshness.voltage(module,adapter,true))
        assertFalse(SampleFreshness.running(null));assertFalse(SampleFreshness.running(0.0))
        assertTrue(SampleFreshness.running(800.0))
    }

    @Test fun stoppedAndUnknownRpmCannotIntegrateFuelAcrossRestart() {
        val tracker=FuelTripTracker()
        fun tick(t:Long,rpm:Double?)=tracker.update(t,4.0,1.0,0.0,rpm,limitMs=5000)
        tick(0,800.0);tick(1500,800.0)
        val observed=tracker.snapshot().litresRaw
        assertTrue(observed>0)
        tick(3000,0.0);tick(4500,null);tick(6000,800.0)
        assertEquals(observed,tracker.snapshot().litresRaw,1e-10)
        tick(7500,800.0);assertTrue(tracker.snapshot().litresRaw>observed)
    }
}
