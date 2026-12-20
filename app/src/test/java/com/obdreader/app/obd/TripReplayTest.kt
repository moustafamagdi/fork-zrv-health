package com.obdreader.app.obd

import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class TripReplayTest {
    private val head = "Time,Seconds,Speed (km/h),Engine RPM (rpm),Coolant (°C),MAF airflow (g/s),Latitude,Longitude,Location accuracy (m)"
    private fun row(s: Int, speed: Int, lat: Double = 30.0, accuracy: Int = 10) =
        "x,$s,$speed,1800,87,12,$lat,31.0,$accuracy"

    @Test fun legacyCsvAndEvents() {
        val trip = TripReplay.read(sequenceOf(head,row(0,0),row(1,30),row(2,0),row(3,0),row(4,0),row(5,0)))!!
        assertEquals(3, trip.events.size)
        assertEquals(TripReplay.Kind.BRAKE,trip.events[1].kind)
        assertEquals(TripReplay.Kind.STOP,trip.events.last().kind)
        assertNull(trip.frames.first().cvt)
        assertEquals(1800.0,trip.frames.first().rpm)
        assertEquals(87.0,trip.frames.first().coolant)
        assertEquals(2,trip.indexAt(2.8))
        assertEquals(5,trip.indexAt(20.0))
        assertEquals(5.0,trip.fuelSeconds,0.01)
        assertEquals(FuelMath.flowLph(12.0,null)!!*5/3600,trip.frames.last().litres!!,1e-9)
    }
    @Test fun timeAndLocationGaps() {
        val trip = TripReplay.read(sequenceOf(head,row(0,50),row(1,50),row(2,50,accuracy=90),
            row(22,50),row(23,50),row(23,50),row(19,50)))!!
        assertEquals(2,trip.segments.size)
        assertNull(trip.frames[2].fix)
        assertEquals(5,trip.frames.size)
        assertEquals(3.0,trip.fuelSeconds,0.001)
        for (gpx in listOf(true,false)) {
            val output = StringWriter().also { trip.export(it,gpx) }.toString()
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(output.byteInputStream())
            assertEquals(2,doc.getElementsByTagName(if (gpx) "trkseg" else "LineString").length)
            if (gpx) assertEquals(4,doc.getElementsByTagName("trkpt").length)
            else assertTrue(output.contains("31.0,30.0"))
            assertFalse(output.contains("1800"))
        }
    }
    @Test fun sensorOnlyWithQuotedHeaderAndFuelSplit() {
        val input = sequenceOf("Time,Seconds,\"Other, units\",CVT temperature (C),Estimated fuel (L/h)") +
            (0..62).asSequence().map { "a,$it,1,63,3.6" }
        val trip = TripReplay.read(input)!!
        assertEquals(63.0,trip.frames.first().cvt)
        assertEquals(0.06,trip.fuelSlices().first().litres!!,1e-7)
        assertEquals(0.002,trip.fuelSlices().last().litres!!,1e-7)
        assertTrue(trip.segments.isEmpty())
        assertTrue(runCatching { trip.export(StringWriter(),true) }.isFailure)
    }
    @Test fun invalidCoordinatesAndMissingData() {
        assertNull(TripReplay.read(sequenceOf("empty")))
        val trip = TripReplay.read(sequenceOf(head,row(0,0,Double.NaN),row(1,20,95.0)))!!
        assertTrue(trip.segments.isEmpty())
        assertNull(TripReplay.read(sequenceOf(head,"x,NaN,0")))
        val missing = TripReplay.read(sequenceOf("Time,Seconds","x,12"))!!
        assertNull(missing.frames.single().flow)
        assertNull(missing.fuelSlices().single().litres)
    }
}
