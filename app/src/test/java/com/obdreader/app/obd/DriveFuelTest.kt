package com.obdreader.app.obd

import org.junit.Assert.*
import org.junit.Test

class DriveFuelTest {
    @Test fun onlyMultipleCarsNeedAssignment() {
        val records = mapOf("zrv_fuel_est_total" to "100.0")
        val cars = listOf(CarProfiles.Profile("a"), CarProfiles.Profile("b"))
        assertEquals(records, CarProfiles.ambiguousOwnership(records + (CarProfiles.PREF to CarProfiles.encode(cars))))
        assertTrue(CarProfiles.ambiguousOwnership(records + (CarProfiles.PREF to CarProfiles.encode(cars.take(1)))).isEmpty())
    }

    @Test fun fillMidDriveAndRetry() {
        val counter = DriveFuel("a", false, 100.0)
        counter.update(4.0)
        assertEquals(36.0, FuelLevel.estimate(40.0, 100.0, counter.total, 1.0, null).litres, 0.001)
        val anchor = counter.total
        counter.update(5.0)
        assertEquals(56.0, FuelLevel.estimate(57.0, anchor, counter.total, 1.0, null).litres, 0.001)
        assertEquals(105.0, counter.finish(5.0)!!, 0.001)
        assertNull(counter.finish(5.0))
        assertNull(DriveFuel("a", true, 100.0).finish(5.0))
        assertNull(FuelLevel.anchorAfterFill(null, 12.0, false))
        assertEquals(57.0, FuelLevel.anchorAfterFill(null, 12.0, true)!!, 0.001)
    }

    @Test fun sharedRangeUsesObservedConsumption() {
        val est = FuelLevel.estimate(21.25, 0.0, 0.0, 1.0, 10.0)
        val snapshot = FuelSnapshot.of(est, 10.0, 2)!!
        assertEquals(70.0, snapshot.ranges.usableRangeKm, 0.001)
        assertEquals(FuelReserve.State.APPROACHING, snapshot.ranges.state)
        assertTrue(FuelSnapshot.of(est, null, 2)!!.fallback)
        assertEquals(FuelReserve.State.OK, FuelSnapshot.of(est, 10.0, 0)!!.ranges.state)
    }
}
