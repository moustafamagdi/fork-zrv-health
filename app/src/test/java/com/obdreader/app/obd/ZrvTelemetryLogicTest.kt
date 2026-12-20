package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZrvTelemetryLogicTest {
    @Test fun coldWhenCoolantNearAmbient() {
        assertTrue(ZrvTelemetryLogic.isColdStart(30.0, 28.0) == true)
        assertFalse(ZrvTelemetryLogic.isColdStart(85.0, 28.0) == true)
        assertTrue(ZrvTelemetryLogic.isColdStart(25.0, null) == true)
        assertNull(ZrvTelemetryLogic.isColdStart(null, 28.0))
    }

    @Test fun coldCandidateNearAmbientScoresHighest() {
        val scores = ZrvTelemetryLogic.scoreCvtCandidates(
            mapOf(ZrvTelemetryLogic.CVT_REJECTED to 29.0, ZrvTelemetryLogic.CVT_PRIMARY to 75.0), 30.0, 28.0, true)
        assertEquals(ZrvTelemetryLogic.CVT_REJECTED, scores.first().name)
        assertTrue(scores.first().score > scores.last().score)
    }

    @Test fun warmCandidateBelowCoolantScoresHigher() {
        val scores = ZrvTelemetryLogic.scoreCvtCandidates(
            mapOf("a" to 80.0, "b" to 140.0), 90.0, 35.0, false)
        assertEquals("a", scores.first().name)
    }

    @Test fun cvtCandidatesFromBytes() {
        val data = IntArray(30) { 0 }
        data[22] = 180; data[23] = 70; data[26] = 115
        val c = ZrvTelemetryLogic.cvtCandidates(data)
        assertEquals(30.0, c[ZrvTelemetryLogic.CVT_REJECTED]!!, 0.001)
        assertEquals(75.0, c[ZrvTelemetryLogic.CVT_PRIMARY]!!, 0.001)
        assertEquals(180.0, c[ZrvTelemetryLogic.CVT_SENSOR]!!, 0.001)
        // Every telemetry pid must fit the Worker contract (<=16 chars); the old
        // cvt_sensor_raw_b22 (18) silently dropped all readings batches.
        for (k in c.keys) assertTrue(k, ZrvTelemetryLogic.telemetryPidValid(k))
        assertFalse(ZrvTelemetryLogic.telemetryPidValid("cvt_sensor_raw_b22"))
    }
    @Test fun categoriesRequireExplicitConsent() {
        for (kind in listOf("live", "probe", "dtc_read", "cleared_check", "car_scan", "readiness",
            "self_tests", "module_dtcs", "address_scan", "address_scan_ms", "enhanced_readings",
            "battery_check", "android_auto")) {
            org.junit.Assert.assertTrue(ZrvTelemetryLogic.permitted(kind, true, false))
            org.junit.Assert.assertFalse(ZrvTelemetryLogic.permitted(kind, false, true))
        }
        for (kind in listOf("trip", "user_data")) {
            org.junit.Assert.assertFalse(ZrvTelemetryLogic.permitted(kind, true, false))
            org.junit.Assert.assertFalse(ZrvTelemetryLogic.permitted(kind, false, true))
            org.junit.Assert.assertTrue(ZrvTelemetryLogic.permitted(kind, true, true))
        }
        for (kind in listOf("custom_reading", "module_info", "calibration", "unknown"))
            org.junit.Assert.assertFalse(ZrvTelemetryLogic.permitted(kind, true, true))
    }
}
