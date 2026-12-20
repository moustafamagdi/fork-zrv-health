package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Test

class MaintenanceProfileTest {
    @Test
    fun gulfIsDefaultWithOilSixMonths() {
        assertEquals(Maintenance.Profile.GULF_HOT, Maintenance.Profile.DEFAULT)
        assertEquals(Maintenance.Profile.GULF_HOT, Maintenance.Profile.byName(null))
        assertEquals(10_000 to 6, Maintenance.Profile.GULF_HOT.interval(Maintenance.ItemId.OIL))
    }

    @Test
    fun normalOilTwelveMonths() {
        assertEquals(10_000 to 12, Maintenance.Profile.NORMAL.interval(Maintenance.ItemId.OIL))
    }

    @Test
    fun applyingKeepsLastDone() {
        val items = listOf(Maintenance.Item(Maintenance.ItemId.OIL, 10_000, 12, 123L, 32_000.0))
        val applied = Maintenance.Profile.GULF_HOT.applyTo(items).first()
        assertEquals(6, applied.intervalMonths)
        assertEquals(123L, applied.lastDoneMs)
        assertEquals(32_000.0, applied.lastDoneOdoKm!!, 0.0)
    }

    @Test
    fun freshItemsUseGulfDefaults() {
        val oil = Maintenance.parseItems(null).first { it.id == Maintenance.ItemId.OIL }
        assertEquals(10_000, oil.intervalKm)
        assertEquals(6, oil.intervalMonths)
    }
}
