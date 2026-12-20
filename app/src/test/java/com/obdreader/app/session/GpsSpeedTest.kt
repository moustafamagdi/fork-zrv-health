package com.obdreader.app.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GpsSpeedTest {
    @Test fun medianNeedsFiveSamples() {
        assertNull(GpsSpeed.medianRatio(listOf(0.95, 0.96)))
        assertEquals(0.95, GpsSpeed.medianRatio(listOf(0.94, 0.95, 0.95, 0.96, 0.97))!!, 0.001)
    }
    @Test fun outliersRejected() {
        assertEquals(0.95, GpsSpeed.medianRatio(listOf(0.5, 0.94, 0.95, 0.95, 0.95, 0.96, 2.0))!!, 0.001)
    }
    @Test fun steadyDetection() {
        assertTrue(GpsSpeed.isSteady(listOf(80.0, 81.0, 80.5)))
        assertFalse(GpsSpeed.isSteady(listOf(80.0, 90.0, 80.0)))
        assertFalse(GpsSpeed.isSteady(listOf(30.0, 31.0, 30.0)))
    }
    @Test fun measuredExample85Obd88Gps() {
        // Measured steady: dashboard 90, GPS 88, OBD 85 km/h -> factor ~1.035.
        val ratios = List(6) { 88.0 / 85.0 }
        assertEquals(1.035, GpsSpeed.medianRatio(ratios)!!, 0.001)
        val r = GpsSpeed.Reading(gpsKmh = 88.0, obdKmh = 85.0, factor = GpsSpeed.medianRatio(ratios))
        assertEquals(88.0, r.correctedKmh!!, 0.1)
    }
    @Test fun correctedSpeed() {
        val r = GpsSpeed.Reading(gpsKmh = 95.0, obdKmh = 100.0, factor = 0.95)
        assertEquals(95.0, r.correctedKmh!!, 0.001)
        assertEquals(-5.0, r.diffKmh!!, 0.001)
    }
}
