package com.obdreader.app.obd

import java.io.StringWriter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TripEditingTest {
    private val a = TripPlan.original("a.csv")
    private val b = TripPlan.original("b.csv")
    private val starts = mapOf("a.csv" to 0L,"b.csv" to 5000L)
    private val merged = TripPlan.merge(listOf(b,a),starts)
    private fun drive(name: String): TripReplay {
        val speed = if (name == "a.csv") 36 else 72
        return TripReplay.read(sequenceOf("Seconds,Speed (km/h),Estimated fuel,Coolant,Oil temp,CVT temperature,Latitude,Longitude") +
            (0..4).map { "$it,$speed,3.6,84,95,71,30.000$it,31.2" })!!
    }
    private fun replay(plan: TripPlan) = TripReplay.compose(plan,starts,::drive)

    @Test fun noBridgeEvenWithOneSecondGap() {
        val trip = replay(merged)
        assertEquals(2,trip.segments.size)
        assertEquals(8.0,trip.recorded,1e-9)
        assertEquals(9.0,trip.duration,1e-9)
        assertEquals(0.12,trip.distanceKm,1e-9)
        assertEquals(54.0,trip.average!!,1e-9)
        assertEquals(0.008,trip.frames.last().litres!!,1e-9)
        assertEquals(0.008,trip.fuelSlices().single().litres!!,1e-9)
        assertEquals(0.8/0.12,trip.consumption!!,1e-9)
        assertTrue(trip.events.isEmpty())
        assertEquals(listOf("a.csv","b.csv"),merged.names.toList())
    }

    @Test fun splitUndoAndMergeConserveMeasurements() {
        val trip = replay(merged)
        val parts = merged.split(trip,7)
        assertEquals(2.0,parts.last().pieces.single().offset,0.0001)
        assertTrue(runCatching { merged.split(trip,9) }.isFailure)
        assertEquals(merged,TripPlan.merge(parts.reversed(),starts))
        assertEquals(trip.distanceKm,parts.sumOf { replay(it).distanceKm },1e-9)
        assertEquals(trip.frames.last().litres!!,parts.sumOf { replay(it).frames.last().litres!! },1e-9)
        val saved = parts.joinToString("\n") { it.encode() }
        assertEquals(parts,TripPlan.library(starts.keys,saved))
        assertEquals(listOf(b),TripPlan.library(b.names,saved))
        assertEquals(setOf(a,b),TripPlan.library(starts.keys,saved+"\n"+saved).toSet())
        assertTrue(runCatching { merged.split(trip,0) }.isFailure)
        assertTrue(runCatching { TripReplay.compose(merged,starts + ("b.csv" to 3000L),::drive) }.isFailure)
    }

    @Test fun exportsPreserveBreaksAndAllTemperatures() {
        val trip = replay(merged)
        for ((gpx,marker) in listOf(true to "<trkseg>", false to "<LineString>")) {
            val out = StringWriter()
            trip.export(out,gpx)
            assertEquals(3,out.toString().split(marker).size)
        }
        val csv = StringWriter()
        trip.csv(csv)
        val read = TripReplay.read(csv.toString().lineSequence())!!
        assertEquals(2,read.segments.size)
        assertEquals(trip.distanceKm,read.distanceKm,1e-9)
        val f = read.frames.last()
        assertEquals(84.0,f.coolant)
        assertEquals(95.0,f.oil)
        assertEquals(71.0,f.cvt)
        val old = TripReplay.read(sequenceOf("Seconds,Coolant,CVT temperature","18,84,"))!!.frames.single()
        assertNull(old.cvt)
        assertNull(old.oil)
    }

    @Test fun strictSuggestions() {
        val point = 30.0 to 31.0
        val x = TripPlan.Edge("car",0,1000,point,point)
        val y = x.copy(firstMs=1200000,lastMs=1201000)
        assertTrue(x.suggests(y,30,500))
        assertFalse(x.suggests(y,10,500))
        assertFalse(x.suggests(y.copy(firstMs=1801000),30,500))
        assertFalse(x.suggests(y.copy(owner=null),30,500))
        assertFalse(x.suggests(y.copy(owner="other"),30,500))
        assertFalse(x.suggests(y.copy(start=null),30,500))
        assertFalse(x.suggests(y.copy(start=30.01 to 31.0),30,500))
    }

    @Test fun hondaTransmissionReplies() = runBlocking {
        suspend fun read(lines: List<String>) = ZrvCvt.read("7",true,1) { commands,restore ->
            assertTrue(commands.all { ReadOnlyGuard.isAllowed(it.first) } && restore.all { ReadOnlyGuard.isAllowed(it) })
            assertEquals("222301" to 6000L,commands.last())
            assertTrue(commands.any { it.first == "ATSH DA1EF1" })
            assertTrue(restore.containsAll(listOf("ATFCSM 0","ATCRA","ATAT1")))
            listOf(lines)
        }
        val cold = listOf("01B","0:6223019E48AF","1:2000000003C400","2:0000000E000000",
            "3:0000005C001A00","4:5E79499100003F")
        val hot = listOf("01B","0:6223019E48AF","1:2000000002E800","2:00000008000000",
            "3:00000080001B00","4:5D366F90000045")
        assertEquals(33.0,read(cold).degrees)
        assertEquals(71.0,read(hot).degrees)
        assertTrue(read(cold.dropLast(1)).retry)
        assertNull(read(cold.dropLast(1)).degrees)
        assertNull(read(listOf("NO DATA")).degrees)
        assertTrue(read(listOf("7F2233")).refused)
    }
}
