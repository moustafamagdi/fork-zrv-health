package com.obdreader.app.obd
import org.junit.Assert.assertEquals
import org.junit.Test
class FuelLevelTest {
    @Test fun fullThenUse() {
        val e = FuelLevel.estimate(57.0, 100.0, 110.0, 1.0, 8.0)
        assertEquals(47.0, e.litres, 0.001); assertEquals(587.5, e.rangeKm!!, 0.1)
    }
    @Test fun bars() { assertEquals(14.25, FuelLevel.litresForBars(2), 0.001) }
    @Test fun predictionValidation() {
        assertEquals(17.5, FuelPrediction.litresToFull(39.5), 0.001)
        val f = FillUp(1000L, 20.0, 32067.0, true, null, 50.0, 18.0)
        val back = FillUp.decode(f.encode())!!
        assertEquals(18.0, back.predictedLitres!!, 0.001)
        val h = FuelPrediction.history(listOf(f, f.copy(atMs = 2000L, litres = 18.0, predictedLitres = 18.0), f.copy(atMs = 3000L, fullTank = false)))
        assertEquals(2, h.size)
        assertEquals(10.0, h[0].errorPct, 0.001); assertEquals(90.0, h[0].accuracyPct, 0.001)
        assertEquals(95.0, FuelPrediction.meanAccuracyPct(listOf(f, f.copy(atMs = 2000L, litres = 18.0, predictedLitres = 18.0)))!!, 0.001)
        // Old records without pred still decode.
        assertEquals(null, FillUp.decode("at=1;l=10;full=1;est=5")!!.predictedLitres)
    }
    @Test fun reserveRanges() {
        // Observed: app 707 km full-tank at 56.6 L, car showed 615 km.
        val r = FuelReserve.ranges(56.6, 8.0, 2)!!
        assertEquals(707.5, r.fullRangeKm, 0.5)
        assertEquals(14.25, r.reserveLitres, 0.001)
        assertEquals(529.4, r.usableRangeKm, 0.5)
        assertEquals(FuelReserve.State.OK, r.state)
        // The 92 km gap implies the car holds back ~7.4 L, about 1 bar.
        assertEquals(7.36, FuelReserve.impliedReserveLitres(707.0, 615.0, 8.0), 0.01)
        assertEquals(FuelReserve.State.APPROACHING, FuelReserve.ranges(20.0, 8.0, 2)!!.state)
        assertEquals(FuelReserve.State.IN_RESERVE, FuelReserve.ranges(14.0, 8.0, 2)!!.state)
        assertEquals(0.0, FuelReserve.ranges(10.0, 8.0, 2)!!.usableRangeKm, 0.001)
        assertEquals(FuelReserve.State.OK, FuelReserve.ranges(10.0, 8.0, 0)!!.state)
    }
    @Test fun fillUpReset() {
        assertEquals(57.0, FuelLevel.afterFillUp(39.5, 17.5, true), 0.001)
        assertEquals(47.0, FuelLevel.afterFillUp(39.5, 7.5, false), 0.001)
    }
}
