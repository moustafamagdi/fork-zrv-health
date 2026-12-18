package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MakerLiveTest {

    @Test fun subaruGetsItsTransmissionTemperatureWithEveryNumberInOrder() {
        val live = MakerLive.forCar("Subaru", "Outback", 2016)
        assertEquals(listOf(MakerLive.SUBARU_TRANS_TEMP), live.map { it.first.key })
        val tries = live.single().second
        // Best known first: the transmission computer at 7E1 (2013-2022 CVT cars), then at 7A3 (newer ones).
        assertEquals(listOf("7E1 2210D2", "7E1 221017", "7A3 2210D2", "7A3 221017"), tries.map { "${it.header} ${it.request}" })
        // A - 50 °C, as Enhanced diagnostics reads it: 0x87 is 85 °C.
        tries.forEach { assertEquals(85.0, it.decode(intArrayOf(0x87))!!, 0.001) }
        tries.forEach { assertTrue(ReadOnlyGuard.isAllowed(it.request)) }
    }

    @Test fun anySubaruModelGetsItAndOtherMakesDont() {
        assertEquals(1, MakerLive.forCar("Subaru", null, null).size)
        assertEquals(1, MakerLive.forCar("Subaru", "Forester", 2018).size)
        listOf("Toyota" to "Corolla", "Mazda" to "Tribute", "Ford" to "Focus", "Nissan" to "X-Trail", "Holden" to "Commodore").forEach { (make, model) ->
            assertTrue("$make $model", MakerLive.forCar(make, model, 2018).isEmpty())
        }
        assertTrue(MakerLive.forCar(null, null, null).isEmpty())
    }

    @Test fun itIsATemperatureInTheEngineGroup() {
        val k = MakerLive.SUBARU_TRANS_TEMP
        assertTrue(Units.isTemperature(k))
        assertEquals(ReadingGroups.Group.ENGINE, ReadingGroups.of(k))
        // Every live maker reading's numbers are real Enhanced diagnostics readings.
        MakerLive.ALL.forEach { l -> assertTrue(l.key, EnhancedReadings.ALL.any { it.id == l.enhancedId }) }
        // Keys never clash with a standard reading's two-digit PID or the app's own keys.
        MakerLive.KEYS.forEach { assertTrue(it, it.length > 2 && Pids.byHex(it) == null && it != Boost.KEY && it != "VOLT") }
    }
}
