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
            mapOf("cvt_obdb_b23" to 29.0, "cvt_app_b26" to 75.0), 30.0, 28.0, true)
        assertEquals("cvt_obdb_b23", scores.first().name)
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
        assertEquals(30.0, c["cvt_obdb_b23"]!!, 0.001)
        assertEquals(75.0, c["cvt_app_b26"]!!, 0.001)
        assertEquals(180.0, c["cvt_sensor_raw_b22"]!!, 0.001)
    }
}
