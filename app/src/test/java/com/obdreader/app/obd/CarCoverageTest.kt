package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarCoverageTest {
    @Test fun pedalStandsInForMissingThrottle() {
        val got = CarCoverage.standInsFor(setOf(0x0C, 0x0D, 0x49))
        assertEquals(listOf("11"), got.map { it.forHex })
    }

    @Test fun noStandInWhenTheRealOneIsThere() {
        assertTrue(CarCoverage.standInsFor(setOf(0x11, 0x49, 0x05, 0x67)).isEmpty())
    }

    @Test fun coolantSensorDecodes() {
        val s = CarCoverage.STAND_INS.first { it.forHex == "05" }
        assertEquals(90.0, s.pid.decode(intArrayOf(0x01, 130, 0)), 1e-9)
        assertEquals(85.0, s.pid.decode(intArrayOf(0x02, 0, 125)), 1e-9)
        assertTrue(s.pid.decode(intArrayOf(0, 0x67, 0xff)).isNaN())
        assertTrue(s.pid.decode(intArrayOf(0, 0, 0)).isNaN())
        assertEquals(63.0, s.pid.decode(intArrayOf(1, 0x67, 0xff)), 1e-9)
        assertEquals(63.0, s.pid.decode(intArrayOf(2, 0xff, 0x67)), 1e-9)
        assertEquals(63.0, s.pid.decode(intArrayOf(3, 0x67, 0x6e)), 1e-9)
    }

    // ZR-V Health: the petrol ZR-V reports 66/68 instead of 10/0F (verified 2026-12-18).
    @Test fun mafAndIntakeStandInsForZrv() {
        val got = CarCoverage.standInsFor(setOf(0x0C, 0x66, 0x68))
        assertEquals(listOf("0F", "10"), got.map { it.forHex }.sorted())
        // No stand-in when the car reports the dashboard reading itself.
        assertTrue(CarCoverage.standInsFor(setOf(0x0F, 0x10, 0x66, 0x68)).isEmpty())
    }

    @Test fun mafSensorDecodes() {
        val s = CarCoverage.STAND_INS.first { it.forHex == "10" }
        // Sensor A fitted: BC = 0x00C8 = 200, 200 / 32 = 6.25 g/s.
        assertEquals(6.25, s.pid.decode(intArrayOf(0x01, 0x00, 0xC8, 0, 0)), 1e-9)
        // Only sensor B fitted: DE = 0x0190 = 400, 400 / 32 = 12.5 g/s.
        assertEquals(12.5, s.pid.decode(intArrayOf(0x02, 0, 0, 0x01, 0x90)), 1e-9)
        assertTrue(s.pid.decode(intArrayOf(0, 0, 0, 0, 0)).isNaN())
    }

    @Test fun intakeSensorDecodes() {
        val s = CarCoverage.STAND_INS.first { it.forHex == "0F" }
        // Sensor 1 fitted: B = 65, 65 - 40 = 25 °C.
        assertEquals(25.0, s.pid.decode(intArrayOf(0x01, 65, 0, 0, 0, 0, 0)), 1e-9)
        // Only sensor 3 fitted: D = 70, 70 - 40 = 30 °C.
        assertEquals(30.0, s.pid.decode(intArrayOf(0x04, 0, 0, 70, 0, 0, 0)), 1e-9)
        assertTrue(s.pid.decode(intArrayOf(0, 0, 0, 0, 0, 0, 0)).isNaN())
    }

    @Test fun fordProbesUsePcmHeaderOnPwm() {
        val list = CarCoverage.enhancedFor("Ford", "Falcon", "1")
        assertTrue(list.isNotEmpty())
        assertTrue(list.all { it.header == "C410F1" && it.request.startsWith("22") })
        assertTrue(CarCoverage.enhancedFor("Mazda", "Tribute", "1").isNotEmpty())   // Ford-built
        assertTrue(CarCoverage.enhancedFor("Mazda", "CX-5", "6").isEmpty())         // Mazda's own electronics
        assertTrue(CarCoverage.enhancedFor("Toyota", "Corolla", "6").isEmpty())
    }

    @Test fun names() {
        assertEquals("Fuel level", CarCoverage.name(0x2F))
        assertEquals("Reading 99", CarCoverage.name(0x99))
    }
}
