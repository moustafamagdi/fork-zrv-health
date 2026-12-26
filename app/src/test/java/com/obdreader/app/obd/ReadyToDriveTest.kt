package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Test

class ReadyToDriveTest {
    @Test fun engineOff() =
        assertEquals(ReadyToDrive.State.ENGINE_OFF, ReadyToDrive.evaluate(0.0, 16.0, 15.0, 12.1).state)

    @Test fun coldFastIdleIsDescriptiveNotAnIdlingRequirement() =
        assertEquals(ReadyToDrive.State.READY_GENTLE, ReadyToDrive.evaluate(1400.0, 16.0, 15.0, 14.4, speedKmh = 0.0).state)

    @Test fun coldSettledIdleMovesGently() =
        assertEquals(ReadyToDrive.State.READY_GENTLE, ReadyToDrive.evaluate(1000.0, 25.0, 18.0, 14.4, rpmStable = true).state)

    @Test fun warmCoolantColdCvtStillGentle() =
        assertEquals(ReadyToDrive.State.READY_GENTLE, ReadyToDrive.evaluate(750.0, 72.0, 30.0, 14.5).state)

    @Test fun fullyWarm() =
        assertEquals(ReadyToDrive.State.FULLY_WARM, ReadyToDrive.evaluate(740.0, 88.0, 65.0, 14.6).state)

    @Test fun smartChargingVoltageDoesNotBlockWarmStatus() =
        assertEquals(ReadyToDrive.State.FULLY_WARM, ReadyToDrive.evaluate(1870.0, 85.0, 47.0, 12.3, speedKmh = 90.0).state)

    @Test fun drivingRpmIsNotFastIdle() =
        assertEquals(ReadyToDrive.State.READY_GENTLE, ReadyToDrive.evaluate(1870.0, 55.0, 30.0, 12.3, speedKmh = 90.0).state)

    @Test fun instantTrimDoesNotOverrideThermalStatus() =
        assertEquals(ReadyToDrive.State.FULLY_WARM, ReadyToDrive.evaluate(750.0, 88.0, 65.0, 14.5, longTrimPct = 24.0).state)
    @Test fun hotWarningWinsAndStaysUntilRecovery() {
        val rules = AlertRules()
        fun status(ms: Long, c: Double?) : ReadyToDrive.State {
            rules.readings(ms, 900.0, c, 80.0, 14.0)
            return ReadyToDrive.evaluate(900.0, c, 55.0, 14.0, warning = rules.activeWarning).state
        }
        assertEquals(ReadyToDrive.State.WARNING, status(0, 112.0))
        assertEquals(ReadyToDrive.State.WARNING, status(6000, 112.0))
        assertEquals(ReadyToDrive.State.WARNING, status(7000, null))
        assertEquals(ReadyToDrive.State.WARNING, status(8000, 107.0))
        assertEquals(ReadyToDrive.State.FULLY_WARM, status(9000, 103.0))
        assertEquals(ReadyToDrive.State.UNKNOWN, status(10000, null))
        assertEquals(ReadyToDrive.State.UNKNOWN, ReadyToDrive.evaluate(900.0, 85.0, null, 14.0).state)
        assertEquals(ReadyToDrive.State.WARNING, ReadyToDrive.evaluate(900.0, 85.0, 55.0, 14.0, oilC = 135.0).state)
    }
}
