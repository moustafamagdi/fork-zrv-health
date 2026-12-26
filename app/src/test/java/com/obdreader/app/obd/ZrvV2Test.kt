package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ZrvFuelTest {
    @Test fun flowFromMafAndLambda() {
        // 14.7 g/s air at lambda 1 = 1 g/s fuel = 3600/740 L/h.
        assertEquals(4.8649, FuelMath.flowLph(14.7, 1.0)!!, 0.001)
        // Warm-idle-like: 2.2 g/s, lambda 1.02.
        assertEquals(0.7138, FuelMath.flowLph(2.2, 1.02)!!, 0.001)
        // Richer mixture burns more for the same air.
        assertTrue(FuelMath.flowLph(14.7, 0.85)!! > FuelMath.flowLph(14.7, 1.0)!!)
    }

    @Test fun missingLambdaAssumesStoichMissingMafIsNoEstimate() {
        assertEquals(4.8649, FuelMath.flowLph(14.7, null)!!, 0.001)
        assertEquals(4.8649, FuelMath.flowLph(14.7, 9.9)!!, 0.001)
        assertNull(FuelMath.flowLph(null, 1.0))
        assertNull(FuelMath.flowLph(Double.NaN, 1.0))
        assertEquals(0.0, FuelMath.flowLph(0.0, 1.0)!!, 0.0)
    }

    @Test fun correctionIsClamped() {
        assertEquals(4.8649 * 1.4, FuelMath.flowLph(14.7, 1.0, correction = 2.0)!!, 0.001)
        assertEquals(4.8649 * 0.7, FuelMath.flowLph(14.7, 1.0, correction = 0.1)!!, 0.001)
    }

    @Test fun instantNeedsSpeed() {
        assertEquals(10.0, FuelMath.instantL100(6.0, 60.0)!!, 0.001)
        assertNull(FuelMath.instantL100(6.0, 3.0))
        assertNull(FuelMath.instantL100(null, 60.0))
    }

    @Test fun trackerIntegratesIdleAndMoving() {
        val idle = FuelTripTracker()
        for (s in 0..3600) idle.update(s * 1000L, 14.7, 1.0, 0.0, 750.0, coolantC = 90.0)
        val i = idle.snapshot()
        assertEquals(4.8649, i.litresRaw, 0.01)
        assertEquals(i.litresRaw, i.idleLitresRaw, 0.001)
        assertEquals(0.0, i.distanceKm, 0.001)

        val moving = FuelTripTracker()
        for (s in 0..600) moving.update(s * 1000L, 29.4, 1.0, 60.0, 2000.0, coolantC = 90.0)
        val m = moving.snapshot()
        assertEquals(10.0, m.distanceKm, 0.01)
        assertEquals(1.6216, m.litresRaw, 0.01)
        assertEquals(16.216, m.avgL100(1.0)!!, 0.05)
        assertEquals(0.0, m.idleLitresRaw, 0.001)
    }

    @Test fun trackerIgnoresGapsAndCountsSeverity() {
        val t = FuelTripTracker()
        t.update(0, 14.7, null, 0.0, 900.0, loadPct = 80.0, coolantC = 20.0)
        t.update(1000, 14.7, null, 0.0, 900.0, loadPct = 80.0, coolantC = 105.0)
        t.update(60_000, 14.7, 1.0, 0.0, 900.0) // long gap: not counted
        val s = t.snapshot()
        assertTrue(s.coldStart)
        assertEquals(1, s.highLoadSeconds)
        assertEquals(1, s.hotSeconds)
        assertEquals(1.0, s.lambdaMissingShare, 0.001)
        assertTrue(s.litresRaw < 0.01)
    }

    @Test fun newRangeNeverUsesLegacyOrInsufficientCoverageTotals() {
        val legacy=TripSummary(1,2,100.0,3000,3010,20,null,null,null,emptyMap(),fuelLitres=4.0)
        val valid=legacy.copy(fuelLitres=8.0,fuelCoveragePct=95,fuelObservedRawLitres=8.0,fuelEstimatorVersion="v3-maf")
        assertNull(FuelAverages.recentCoveredL100(listOf(legacy,valid.copy(fuelCoveragePct=20)),1.0))
        assertNull(FuelAverages.recentCoveredL100(listOf(valid.copy(fuelLitres=null)),1.0))
        assertEquals(8.8,FuelAverages.recentCoveredL100(listOf(legacy,valid),1.1)!!,0.001)
    }

    @Test fun receiptAndMaintenanceHistoryAreNoLongerSilentlyCapped() {
        val fillings=(1..121).map { FillUp(it.toLong(),10.0,null,false,2.33,0.0) }
        assertEquals(fillings, FillUp.parse(FillUp.encodeAll(fillings)))
        val services=(1..251).map { Maintenance.HistoryEntry(Maintenance.ItemId.OIL,it.toLong(),null,null,null) }
        assertEquals(services.reversed(),Maintenance.parseHistory(Maintenance.encodeHistory(services)))
    }

    @Test fun receiptFromActualPaymentAndPrice() {
        assertEquals(76.47 / 2.33, FuelReceipt.litres(null, 76.47, 2.33)!!, 0.0001)
        assertEquals(32.3, FuelReceipt.litres(32.3, 76.47, 2.33)!!, 0.001)
        assertTrue(FuelReceipt.inconsistent(32.3, 76.47, 2.33))
        assertNull(FuelReceipt.litres(null, 76.47, null))
        assertEquals(32.82, FuelReceipt.litres(32.82, 76.47, 2.33)!!, 0.001)
    }

    @Test fun v3CalibrationRequiresSameUninterruptedTrackingEpoch() {
        val epoch = "11111111-1111-1111-1111-111111111111"
        val a = FillUp(1, 40.0, 50000.0, true, 2.33, 100.0, pairedKm=0.0, coverageEpoch=epoch, litresSource="pump")
        val b = a.copy(atMs=2, odometerKm=50400.0, estTotalRaw=140.0, pairedKm=400.0)
        assertEquals(FuelCalibration.State.ACCEPTED, FuelCalibration.assess(listOf(a,b), true).state)
        assertEquals(FuelCalibration.State.INCOMPLETE_COVERAGE, FuelCalibration.assess(listOf(a,b.copy(coverageEpoch=null)), true).state)
        assertEquals(FuelCalibration.State.INCOMPLETE_COVERAGE, FuelCalibration.assess(listOf(a,b.copy(coverageEpoch=java.util.UUID.randomUUID().toString())), true).state)
        assertEquals(FuelCalibration.State.NEED_PUMP_LITRES, FuelCalibration.assess(listOf(a,b.copy(litresSource="amount")), true).state)
        assertEquals(b, FillUp.decode(b.encode()))
    }

    @Test fun calibrationFromFullFillUps() {
        val fills = listOf(
            FillUp(1, 40.0, 50_000.0, true, 2.18, 100.0, pairedKm = 0.0),
            FillUp(2, 10.0, 50_200.0, false, 2.18, 110.0, pairedKm = 200.0),
            FillUp(3, 30.0, 50_600.0, true, 2.18, 140.0, pairedKm = 600.0),
        )
        val r = FuelCalibration.factor(fills)!!
        assertEquals(40.0, r.actualLitres, 0.001)
        assertEquals(40.0, r.estimatedLitres, 0.001)
        assertEquals(1.0, r.factor, 0.001)
        // Encode/decode round trip.
        assertEquals(fills, FillUp.parse(FillUp.encodeAll(fills)))
    }

    @Test fun calibrationRejectsIncompleteAndExtremeFills() {
        val start = FillUp(1, 40.0, 50_000.0, true, null, 100.0, pairedKm = 0.0)
        assertNull(FuelCalibration.factor(listOf(start)))
        val legacy = start.copy(pairedKm = null)
        assertEquals(FuelCalibration.State.NEED_ACTUAL_ODOMETER, FuelCalibration.assess(listOf(
            legacy, start.copy(atMs = 2, odometerKm = 50_400.0, estTotalRaw = 130.0, pairedKm = 400.0))).state)
        val incomplete = start.copy(atMs = 2, litres = 32.3, odometerKm = 50_400.0,
            estTotalRaw = 115.0, predictedLitres = 15.0, pairedKm = 190.0)
        assertEquals(FuelCalibration.State.INCOMPLETE_COVERAGE, FuelCalibration.assess(listOf(start, incomplete)).state)
        assertNull(FuelCalibration.factor(listOf(start, incomplete)))
        val extreme = incomplete.copy(pairedKm = 400.0)
        assertEquals(FuelCalibration.State.OUT_OF_RANGE, FuelCalibration.assess(listOf(start, extreme)).state)
        assertNull(FuelCalibration.factor(listOf(start, extreme)))
        val sufficient = extreme.copy(estTotalRaw = 130.0)
        assertEquals(32.3 / 30.0, FuelCalibration.factor(listOf(start, sufficient))!!.factor, 0.001)
    }
}

class ZrvMaintenanceTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    @Test fun dueByKmAndDateWhicheverFirst() {
        val oil = Maintenance.Item(Maintenance.ItemId.OIL, 10_000, 12, now - 30 * day, 50_000.0)
        val d = Maintenance.due(oil, now, 55_000.0)
        assertEquals(Maintenance.Status.OK, d.status)
        assertEquals(5_000.0, d.remainingKm!!, 0.1)
        assertTrue(d.remainingDays!! in 330..340)
        // Date overdue even though km remain.
        val old = oil.copy(lastDoneMs = now - 400 * day)
        assertEquals(Maintenance.Status.OVERDUE, Maintenance.due(old, now, 55_000.0).status)
        // Km overdue even though date remains.
        assertEquals(Maintenance.Status.OVERDUE, Maintenance.due(oil, now, 61_000.0).status)
        // Soon within 1,000 km.
        assertEquals(Maintenance.Status.SOON, Maintenance.due(oil, now, 59_500.0).status)
    }

    @Test fun unknownWithoutBaseline() {
        val item = Maintenance.Item(Maintenance.ItemId.AIR_FILTER)
        assertEquals(Maintenance.Status.UNKNOWN, Maintenance.due(item, now, 60_000.0).status)
        assertNull(Maintenance.nextDue(listOf(item), now, 60_000.0))
    }

    @Test fun itemsAndHistoryRoundTrip() {
        val items = Maintenance.parseItems(null).map {
            if (it.id == Maintenance.ItemId.OIL) it.copy(intervalKm = 8_000, lastDoneMs = now, lastDoneOdoKm = 55_000.0) else it
        }
        assertEquals(items, Maintenance.parseItems(Maintenance.encodeItems(items)))
        val history = listOf(Maintenance.HistoryEntry(Maintenance.ItemId.OIL, now, 55_000.0, 320.0, "وكيل"))
        assertEquals(history, Maintenance.parseHistory(Maintenance.encodeHistory(history)))
    }

    @Test fun odometerAdvancesAndCorrects() {
        val odo = OdometerEstimate(55_000.0, now).advanced(12.5).advanced(-3.0)
        assertEquals(55_012.5, odo.currentKm, 0.001)
        assertEquals(56_000.0, odo.corrected(56_000.0, now).currentKm, 0.001)
        assertEquals(odo, OdometerEstimate.decode(odo.encode()))
        assertNull(OdometerEstimate.decode(null))
    }

    private fun trip(startedAt: Long, km: Double, cold: Boolean, idleSec: Int = 60, driveSec: Int = 900) = TripSummary(
        startedAt, startedAt + 900_000, km, driveSec, driveSec + idleSec, idleSec, 90.0, 40.0, null,
        emptyMap(), coldStart = cold,
    )

    @Test fun oilLifeBaselineAndSeverity() {
        val oil = Maintenance.Item(Maintenance.ItemId.OIL, 10_000, 12, now - 90 * day, 50_000.0)
        // Half the km used, gentle recorded use: about 50% left.
        val gentle = OilLife.estimate(oil, now, 55_000.0, listOf(trip(now - day, 30.0, cold = false)))!!
        assertEquals(50, gentle.remainingPct)
        // Many cold short trips drain it faster and say why.
        val harshTrips = (1..20).map { trip(now - it * day, 4.0, cold = true) }
        val harsh = OilLife.estimate(oil, now, 55_000.0, harshTrips)!!
        assertTrue(harsh.remainingPct < gentle.remainingPct)
        assertTrue(harsh.reasonsAr.isNotEmpty())
        // No baseline: insufficient data, not a made-up number.
        assertNull(OilLife.estimate(Maintenance.Item(Maintenance.ItemId.OIL), now, 55_000.0, emptyList()))
        // Long overdue clamps at zero.
        assertEquals(0, OilLife.estimate(oil, now, 90_000.0, emptyList())!!.remainingPct)
    }

    @Test fun tripFuelFieldsRoundTrip() {
        val t = trip(now, 25.0, cold = true).copy(fuelLitres = 2.5, fuelIdleLitres = 0.3, highLoadSeconds = 45, hotSeconds = 10)
        val back = TripSummary.decode(t.encode())!!
        assertEquals(2.5, back.fuelLitres!!, 0.001)
        assertEquals(0.3, back.fuelIdleLitres!!, 0.001)
        assertTrue(back.coldStart)
        assertEquals(45, back.highLoadSeconds)
        assertEquals(10, back.hotSeconds)
    }
}
