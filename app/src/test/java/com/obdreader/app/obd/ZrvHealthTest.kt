package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZrvHealthTest {

    /** The baseline recorded on the car on 2026-12-18: everything should read OK. */
    @Test fun verifiedBaselineIsOk() {
        val s = ZrvHealth.summarise(
            codesTotal = 0,
            readings = mapOf(
                "05" to 70.0, "42" to 14.53, "0C" to 739.0,
                "06" to 0.8, "07" to -2.3, "24" to 1.02, "44" to 1.01,
            ),
        )
        assertEquals(ZrvHealth.State.OK, s.overall)
        assertEquals(5, s.items.size)
        assertTrue(s.items.all { it.state == ZrvHealth.State.OK })
    }

    @Test fun missingDataIsUnknownNotOk() {
        val s = ZrvHealth.summarise(codesTotal = null, readings = emptyMap())
        assertEquals(ZrvHealth.State.UNKNOWN, s.overall)
        assertTrue(s.items.all { it.state == ZrvHealth.State.UNKNOWN })
    }

    @Test fun troubleCodesNeedCheck() {
        val s = ZrvHealth.summarise(
            codesTotal = 2,
            readings = mapOf("05" to 90.0, "42" to 14.4, "0C" to 750.0, "06" to 1.0, "07" to 1.0),
        )
        assertEquals(ZrvHealth.State.CHECK, s.overall)
    }

    @Test fun hotCoolantAndWeakChargingAreFlagged() {
        val s = ZrvHealth.summarise(
            codesTotal = 0,
            readings = mapOf("67" to 112.0, "42" to 12.1, "0C" to 750.0, "06" to 18.0, "07" to 2.0),
        )
        assertEquals(ZrvHealth.State.CHECK, s.overall)
        assertEquals(ZrvHealth.State.CHECK, s.items[1].state) // coolant
        assertEquals(ZrvHealth.State.CHECK, s.items[2].state) // voltage while running
        assertEquals(ZrvHealth.State.CHECK, s.items[3].state) // fuel trims
    }

    @Test fun restingVoltageUsesRestingRange() {
        val s = ZrvHealth.summarise(
            codesTotal = 0,
            readings = mapOf("05" to 30.0, "42" to 12.6, "0C" to 0.0, "06" to 0.0, "07" to 0.0),
        )
        assertEquals(ZrvHealth.State.OK, s.items[2].state)
    }

}
