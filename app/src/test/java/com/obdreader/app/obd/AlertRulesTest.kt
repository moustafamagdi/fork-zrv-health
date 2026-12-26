package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRulesTest {
    private fun run(a: AlertRules, from: Long, to: Long, rpm: Double, cool: Double, volts: Double) =
        (from..to step 1000).flatMap { a.readings(it, rpm, cool, null, volts) }

    @Test fun hotCoolantWarnsOnceUntilItCools() {
        val a = AlertRules()
        assertTrue(run(a, 0, 3000, 900.0, 112.0, 14.2).isEmpty())          // not for long enough yet
        assertEquals(listOf(AlertRules.Kind.COOLANT_HOT), run(a, 4000, 20000, 900.0, 112.0, 14.2).map { it.kind })
        assertTrue(run(a, 21000, 30000, 900.0, 108.0, 14.2).isEmpty())     // still warm: no repeat
        run(a, 31000, 32000, 900.0, 95.0, 14.2)                           // properly cooled
        assertEquals(1, run(a, 33000, 40000, 900.0, 111.0, 14.2).size)    // warns again
    }

    @Test fun sustainedLowVoltageWhileRunningWarns() {
        val a = AlertRules()
        val got = run(a, 0, 65000, 2000.0, 90.0, 11.5)
        assertEquals(listOf(AlertRules.Kind.NOT_CHARGING), got.map { it.kind })
    }

    @Test fun smartChargingVoltageIsNotAFault() {
        val a = AlertRules()
        assertTrue(run(a, 0, 90_000, 2000.0, 90.0, 12.3).isEmpty())
        assertEquals(null, a.activeWarning)
    }

    @Test fun heldVoltageAndMissingRpmCannotFire() {
        val a = AlertRules()
        for (ms in 0L..90_000L step 1000L) {
            assertTrue(a.readings(ms, 2000.0, null, null, 11.5, voltageSample = 0L).isEmpty())
        }
        for (ms in 91_000L..180_000L step 1000L) {
            assertTrue(a.readings(ms, null, null, null, 11.2).isEmpty())
        }
        assertEquals(null, a.activeWarning)
    }

    @Test fun interruptedEvidenceDoesNotBridgeGap() {
        val a = AlertRules()
        assertTrue(run(a, 0, 40_000, 2000.0, 90.0, 11.5).isEmpty())
        a.readings(41_000, 2000.0, null, null, null)
        assertTrue(run(a, 42_000, 101_000, 2000.0, 90.0, 11.5).isEmpty())
        assertEquals(listOf(AlertRules.Kind.NOT_CHARGING),
            run(a, 102_000, 102_000, 2000.0, 90.0, 11.5).map { it.kind })
        run(a, 103_000, 104_000, 2000.0, 90.0, 12.3)
        assertEquals(null, a.activeWarning)
    }

    @Test fun normalBatteryWithEngineOffIsFine() {
        assertTrue(run(AlertRules(), 0, 60000, 0.0, 60.0, 12.4).isEmpty())
    }

    @Test fun overcharging() {
        assertEquals(listOf(AlertRules.Kind.OVERCHARGING), run(AlertRules(), 0, 15000, 2000.0, 90.0, 15.4).map { it.kind })
    }

    @Test fun implausibleAdapterVoltageNeverAlerts() {
        // Uncalibrated ELM327 clone ATRV: 17.2 V on a healthy car.
        assertTrue(run(AlertRules(), 0, 60000, 2000.0, 90.0, 17.2).isEmpty())
    }

    @Test fun onlyCodesThatAppearDuringTheDriveAreNew() {
        val a = AlertRules()
        assertTrue(a.codes(listOf("P0133")) { it }.isEmpty())              // already there when we connected
        assertTrue(a.codes(listOf("P0133")) { it }.isEmpty())
        val got = a.codes(listOf("P0133", "P0301")) { "Cylinder 1 misfire" }
        assertEquals(listOf("P0301"), got.map { it.code })
        assertEquals("Cylinder 1 misfire. Tap to see what it means and how soon to get it checked.", got[0].text)
        assertTrue(a.codes(listOf("P0133", "P0301")) { it }.isEmpty())
    }
}
