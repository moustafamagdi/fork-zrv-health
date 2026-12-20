package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class RecordingPolicyTest {
    @Test fun stopSurvivesPollingAndReconnect() {
        val policy = RecordingPolicy()
        assertTrue(policy.mayStart(0, false, true))
        policy.stop()
        assertFalse(policy.mayStart(5000, false, true))
        assertFalse(policy.mayStart(10000, false, true))
        policy.disconnected(11000)
        assertFalse(policy.mayStart(30000, false, true))
        policy.disconnected(40000)
        assertTrue(policy.mayStart(40000 + TripRules.ENDS_AFTER_OFF_MS, false, true))
        assertFalse(policy.mayStart(300000, true, true))
        assertFalse(policy.mayStart(300000, false, false))
    }

    @Test fun explicitRouteAndFinePermissionRequired() {
        val policy = RecordingPolicy()
        assertFalse(policy.saveRoute(false, true))
        assertFalse(policy.saveRoute(true, false))
        assertTrue(policy.saveRoute(true, true))
    }
}
