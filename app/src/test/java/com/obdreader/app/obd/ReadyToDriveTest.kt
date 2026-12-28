package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import com.obdreader.app.obd.ReadyToDrive.State

class ReadyToDriveTest {
    private fun ReadyToDrive.read(
        now: Long, rpm: Double? = 850.0, speed: Double? = 0.0,
        rpmAt: Long? = now, speedAt: Long? = now,
        coolant: Double? = null, oil: Double? = null,
        warning: AlertRules.Kind? = null, connected: Boolean = true,
    ) = evaluate(connected, now, rpm, rpmAt, speed, speedAt, coolant, oil, warning)

    @Test fun stationaryBoundaryAndEarlyMovement() {
        val idle=ReadyToDrive()
        assertEquals(State.SETTLING,idle.read(0,1000.0).state)
        assertEquals(State.SETTLING,idle.read(1999,1000.0).state)
        assertEquals(State.READY,idle.read(2000,1000.0).state)
        val early=ReadyToDrive()
        assertEquals(State.FAST_IDLE,early.read(0,1200.0).state)
        assertEquals(State.IN_MOTION,early.read(3000,1080.0,1.0).state)
        assertEquals(State.RUNNING,early.read(6000,900.0).state)
    }
    @Test fun coldStartThenSettledIdleRegardlessOfTemperature() {
        val r = ReadyToDrive()
        assertEquals(State.FAST_IDLE, r.read(0, 1400.0, coolant = 16.0).state)
        assertEquals(State.FAST_IDLE, r.read(1000, 1100.0, coolant = 18.0).state)
        assertEquals(State.SETTLING, r.read(2000, 980.0).state)
        assertEquals(State.SETTLING, r.read(3000, 980.0).state)
        assertEquals(State.READY, r.read(4000, 980.0, coolant = 20.0).state)
        assertEquals(State.READY, r.read(6000, 1100.0, coolant = 79.0).state)
    }

    @Test fun screenshotCaseNoFalseWarmup() {
        val r = ReadyToDrive()
        // 79°C coolant and 44°C CVT; CVT is explicitly not a readiness input.
        assertEquals(State.IN_MOTION, r.read(0, 1870.0, 90.0, coolant = 79.0).state)
        assertEquals(State.RUNNING, r.read(1000, 850.0, 0.0, coolant = 79.0).state)
        assertEquals(State.RUNNING, r.read(2000, 1300.0, 0.0, coolant = 79.0).state)
    }

    @Test fun repeatedHeldPairDoesNotSettle() {
        val r = ReadyToDrive()
        assertEquals(State.SETTLING, r.read(0).state)
        assertEquals(State.SETTLING, r.read(2500, rpmAt = 0, speedAt = 0).state)
        assertEquals(State.SETTLING, r.read(2600, rpmAt = 2600, speedAt = 0).state)
        assertEquals(State.READY, r.read(3000).state)
    }

    @Test fun refreshingOnlySpeedDoesNotInventAnotherRpmSample() {
        val r = ReadyToDrive()
        assertEquals(State.SETTLING, r.read(2500, 950.0, rpmAt = 2500, speedAt = 0).state)
        assertEquals(State.SETTLING, r.read(2600, 950.0, rpmAt = 2500, speedAt = 2600).state)
        assertEquals(State.SETTLING, r.read(4400, 950.0, rpmAt = 4400, speedAt = 4400).state)
        assertEquals(State.READY, r.read(4500, 950.0, rpmAt = 4500, speedAt = 4500).state)
    }

    @Test fun initialHeldRpmCannotBackdateStationaryEvidence() {
        val r = ReadyToDrive()
        assertEquals(State.SETTLING, r.read(2500, 950.0, rpmAt = 0, speedAt = 2500).state)
        assertEquals(State.SETTLING, r.read(2600, 950.0, rpmAt = 2600, speedAt = 2600).state)
        assertEquals(State.SETTLING, r.read(4400, 950.0, rpmAt = 4400, speedAt = 4400).state)
        assertEquals(State.READY, r.read(4500, 950.0, rpmAt = 4500, speedAt = 4500).state)
    }

    @Test fun missingStaleOrInvalidSpeedCannotClaimStationary() {
        val r = ReadyToDrive()
        assertEquals(State.RUNNING, r.read(0, speed = null).state)
        assertEquals(State.RUNNING, r.read(6000, speedAt = 0).state)
        assertEquals(State.RUNNING, r.read(7000, speed = Double.NaN).state)
        assertEquals(State.RUNNING, r.read(8000, speed = -1.0).state)
        assertEquals(State.UNKNOWN, r.read(9000, rpm = Double.NaN).state)
        assertEquals(State.UNKNOWN, r.read(10000, rpmAt = 0).state)
        assertEquals(State.SETTLING, r.read(11000).state)
        assertEquals(State.READY, r.read(13000).state)
    }

    @Test fun oscillationNearThresholdRestartsSettleWindow() {
        val r = ReadyToDrive()
        assertEquals(State.SETTLING, r.read(0, 970.0).state)
        assertEquals(State.SETTLING, r.read(1000, 1020.0).state)
        assertEquals(State.SETTLING, r.read(2000, 970.0).state)
        assertEquals(State.SETTLING, r.read(3000, 999.0).state)
        assertEquals(State.FAST_IDLE, r.read(3500, 1100.0).state)
        assertEquals(State.SETTLING, r.read(4000, 950.0).state)
        assertEquals(State.READY, r.read(6000, 950.0).state)
    }

    @Test fun dataGapCannotCountAsSettled() {
        val r = ReadyToDrive()
        assertEquals(State.SETTLING, r.read(0).state)
        assertEquals(State.SETTLING, r.read(15000).state)
        assertEquals(State.READY, r.read(17000).state)
    }

    @Test fun offAndDisconnectResetStartupLatch() {
        val r = ReadyToDrive()
        r.read(0)
        assertEquals(State.READY, r.read(2000).state)
        assertEquals(State.ENGINE_OFF, r.read(3000, rpm = 0.0).state)
        assertEquals(State.FAST_IDLE, r.read(4000, 1500.0).state)
        r.read(5000, speed = 20.0)
        assertEquals(State.UNKNOWN, r.read(6000, connected = false).state)
        assertEquals(State.FAST_IDLE, r.read(7000, 1350.0).state)
    }

    @Test fun warmStartStillRequiresSettledRpmAndTemperaturesAreAdvisory() {
        val r = ReadyToDrive()
        assertEquals(State.FAST_IDLE, r.read(0, 1200.0, coolant = 90.0).state)
        assertEquals(State.SETTLING, r.read(1000, 890.0).state)
        val result = r.read(3000, 890.0)
        assertEquals(State.READY, result.state)
        assertFalse(result.reasonEn.contains("warm", ignoreCase = true))
    }

    @Test fun overheatingAndActiveWarningTakePrecedenceAtAnySpeed() {
        val r = ReadyToDrive()
        assertEquals(State.WARNING, r.read(0, 1800.0, 90.0, coolant = 112.0).state)
        assertEquals(State.WARNING, r.read(1000, 850.0, 0.0, oil = 135.0).state)
        assertEquals(State.WARNING, r.read(2000, warning = AlertRules.Kind.NOT_CHARGING).state)
        assertEquals(State.WARNING, r.read(3000, rpm = null, warning = AlertRules.Kind.NEW_CODE).state)
        assertEquals(State.RUNNING, r.read(4000).state)
    }

    @Test fun hotWarningStaysUntilActualRecovery() {
        val r = ReadyToDrive()
        val rules = AlertRules()
        fun status(ms: Long, c: Double?): State {
            rules.readings(ms, 900.0, c, 80.0, 14.0)
            return r.read(ms, 900.0, coolant = c, warning = rules.activeWarning).state
        }
        assertEquals(State.WARNING, status(0, 112.0))
        assertEquals(State.WARNING, status(6000, 112.0))
        assertEquals(State.WARNING, status(7000, null))
        assertEquals(State.WARNING, status(8000, 107.0))
        assertEquals(State.READY, status(9000, 103.0))
        assertEquals(State.READY, status(10000, null))
    }
}
