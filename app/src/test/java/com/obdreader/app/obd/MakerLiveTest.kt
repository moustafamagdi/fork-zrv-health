package com.obdreader.app.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MakerLiveTest {

    private fun tries(make: String, model: String?, year: Int?) =
        MakerLive.forCar(make, model, year).single().second.map { "${it.header} ${it.request}" }

    @Test fun subaruGetsItsTransmissionTemperatureWithEveryNumberInOrder() {
        val live = MakerLive.forCar("Subaru", "Outback", 2016)
        assertEquals(listOf(MakerLive.TRANS_TEMP), live.map { it.first.key })
        val tries = live.single().second
        // Best known first: the transmission computer at 7E1 (2013-2022 CVT cars), then at 7A3 (newer ones).
        assertEquals(listOf("7E1 2210D2", "7E1 221017", "7A3 2210D2", "7A3 221017"), tries.map { "${it.header} ${it.request}" })
        // A - 50 °C, as Enhanced diagnostics reads it: 0x87 is 85 °C.
        tries.forEach { assertEquals(85.0, it.decode(intArrayOf(0x87))!!, 0.001) }
        tries.forEach { assertTrue(ReadOnlyGuard.isAllowed(it.request)) }
    }

    @Test fun everyMakeWithATransmissionTemperatureGetsGearboxTemp() {
        listOf(
            Triple("Subaru", "Forester", 2018), Triple("Toyota", "Corolla", 2018), Triple("Lexus", "IS", 2020),
            Triple("Mazda", "Tribute", 2006), Triple("Mazda", "CX-5", 2020), Triple("Ford", "Ranger", 2020),
            Triple("Holden", "Commodore", 2018), Triple("Chevrolet", "Silverado", 2023), Triple("Nissan", "X-Trail", 2018),
            Triple("Infiniti", "QX50", 2022), Triple("Hyundai", "i30", 2020), Triple("Kia", "Cerato", 2020),
            Triple("Genesis", "G70", 2022), Triple("Honda", "Civic", 2019), Triple("Acura", "MDX", 2020),
            Triple("Jeep", "Wrangler", 2020), Triple("Ram", "1500", 2020), Triple("Chrysler", "300 / 300C", 2016),
            Triple("Dodge", "Journey", 2012), Triple("Alfa Romeo", "Giulia", 2018), Triple("Maserati", "Ghibli", 2018),
            Triple("Mercedes-Benz", "E-Class", 2016), Triple("Peugeot", "308", 2020), Triple("Mitsubishi", "Outlander", 2023),
            // Unconfirmed, by George's choice: no recorded answers (Citroën, DS, Opel) or one model's only (Range Rover).
            Triple("Citroën", "C5 Aircross", 2020), Triple("DS", "DS7", 2020), Triple("Opel / Vauxhall", "Mokka", 2021),
            Triple("Land Rover", "Range Rover", 2018),
        ).forEach { (make, model, year) ->
            val live = MakerLive.forCar(make, model, year)
            assertEquals("$make $model", listOf(MakerLive.TRANS_TEMP), live.map { it.first.key })
            // Only one make's transmission temperature, and only requests that read.
            assertEquals("$make $model", 1, live.single().second.map { it.id }.distinct().size)
            live.single().second.forEach { assertTrue("$make ${it.request}", ReadOnlyGuard.isAllowed(it.request)) }
        }
    }

    @Test fun makesAndModelsWithoutRealCarRecordingsDontGetIt() {
        listOf(
            Triple("Volkswagen", "Golf", 2018), Triple("Audi", "A3", 2018), Triple("BMW", "3 Series", 2018),
            Triple("Volvo", "XC60", 2020), Triple("Land Rover", "Range Rover Sport", 2020), Triple("Opel / Vauxhall", "Astra", 2015),
            Triple("Suzuki", "Swift", 2020), Triple("Isuzu", "D-Max", 2020), Triple("Mazda", "BT-50", 2022),
            Triple("Mitsubishi", "Outlander", 2019), Triple("Mitsubishi", "Triton", 2020), Triple("Alfa Romeo", "Giulietta", 2015),
            Triple("Fiat", "500X", 2018), Triple("Nissan", "Leaf", 2020),
        ).forEach { (make, model, year) -> assertTrue("$make $model", MakerLive.forCar(make, model, year).isEmpty()) }
        assertTrue(MakerLive.forCar(null, null, null).isEmpty())
    }

    @Test fun modelSpecificRequestsGoOnlyToThoseModels() {
        // The JK Wrangler's Mercedes-built 5-speed: only to 2018 and earlier Wranglers, after the newer requests.
        assertEquals(listOf("7E1 2204FE", "18DA18F1 2204FE", "7E1 215C", "7E1 2130"), tries("Jeep", "Wrangler", 2015))
        assertEquals(listOf("7E1 2204FE", "18DA18F1 2204FE"), tries("Jeep", "Wrangler", 2020))
        // The 6-speed in the Journey and older Rams: from the engine computer.
        assertEquals(listOf("7E1 2204FE", "18DA18F1 2204FE", "7E0 22B010", "7E0 2118"), tries("Dodge", "Journey", 2012))
        assertEquals(listOf("7E1 2204FE", "18DA18F1 2204FE"), tries("Ram", "1500", 2020))
        // Toyota: the older request first, then 2018 on, hybrids and the GR cars.
        assertEquals(listOf("7E1 2182", "7E0 2182", "701 221627", "700 221627", "7D2 221040", "700 221638"), tries("Toyota", "Camry", 2020))
        // GM's newer trucks answer on 29-bit addresses with priority 14.
        assertTrue(MakerLive.forCar("Chevrolet", "Silverado", 2023).single().second.any { it.header == "14DA18F1" && it.reply == "142AF118" })
        // Peugeot's gearbox computer answers from 689.
        assertEquals("689", MakerLive.forCar("Peugeot", "3008", 2020).single().second.single().reply)
    }

    @Test fun eachMakeReadsItsRecordedAnswersAsRealCarsGaveThem() {
        fun at(make: String, model: String, year: Int, header: String, request: String) =
            MakerLive.forCar(make, model, year).single().second.single { it.header == header && it.request == request }
        // Answers recorded from real cars (data bytes after the reply's service and number).
        assertEquals(97.0, at("Jeep", "Wrangler", 2020, "7E1", "2204FE").decode(intArrayOf(0x89))!!, 1e-9)
        assertEquals(2.0, at("Jeep", "Cherokee / Liberty", 2016, "18DA18F1", "2204FE").decode(intArrayOf(0x2A))!!, 1e-9)
        assertEquals(52.0, at("Jeep", "Wrangler", 2014, "7E1", "215C").decode(intArrayOf(0x00, 0x00, 0x02, 0x4E, 0x66))!!, 1e-9)
        assertEquals(30.0, at("Dodge", "Grand Caravan", 2017, "7E0", "22B010").decode(intArrayOf(0x15, 0x7F))!!, 0.05)
        assertEquals(27.5, at("Toyota", "Camry", 2018, "701", "221627").decode(intArrayOf(0x43, 0x80))!!, 1e-9)
        assertEquals(64.0, at("Toyota", "RAV4", 2019, "7D2", "221040").decode(intArrayOf(0x9A, 0xD0, 0x68))!!, 1e-9)
        assertEquals(13.0, at("Toyota", "Yaris", 2021, "700", "221638").decode(intArrayOf(0x35))!!, 1e-9)
        assertEquals(16.0, at("Ford", "Escape / Kuga", 2020, "7E6", "221E1C").decode(intArrayOf(0x01, 0x00))!!, 1e-9)
        assertEquals(-2.0, at("Chevrolet", "Silverado", 2022, "14DA18F1", "221940").decode(intArrayOf(0x26))!!, 1e-9)
        assertEquals(17.0, at("Peugeot", "308", 2019, "6A9", "22D550").decode(intArrayOf(0x39))!!, 1e-9)
        // A "no reading yet" answer at the top of the range isn't shown as a temperature.
        assertNull(at("Dodge", "Grand Caravan", 2017, "7E0", "22B010").decode(intArrayOf(0xFF, 0x40)))
    }

    @Test fun theUnconfirmedOnesAreMarkedSo() {
        val c5 = MakerLive.forCar("Citroën", "C5 Aircross", 2020).single().second.single()
        assertTrue(!c5.confirmed && c5.header == "6A9" && c5.reply == "689" && c5.request == "22D550")
        val rr = MakerLive.forCar("Land Rover", "Range Rover", 2018).single().second.single()
        assertTrue(!rr.confirmed && rr.header == "7E1" && rr.request == "221E69")
        // A recorded Range Rover answer: 0x88 is 96 °C.
        assertEquals(96.0, rr.decode(intArrayOf(0x88))!!, 1e-9)
        // Peugeot's own stays confirmed.
        assertTrue(MakerLive.forCar("Peugeot", "3008", 2020).single().second.single().confirmed)
    }

    @Test fun itIsATemperatureInTheEngineGroup() {
        val k = MakerLive.TRANS_TEMP
        assertEquals("SCVT", k)
        assertTrue(Units.isTemperature(k))
        assertEquals(ReadingGroups.Group.ENGINE, ReadingGroups.of(k))
        // Every live maker reading's numbers are real Enhanced diagnostics readings.
        MakerLive.ALL.forEach { l -> l.enhancedIds.forEach { id -> assertTrue(id, EnhancedReadings.ALL.any { it.id == id }) } }
        // Keys never clash with a standard reading's two-digit PID or the app's own keys.
        MakerLive.KEYS.forEach { assertTrue(it, it.length > 2 && Pids.byHex(it) == null && it != Boost.KEY && it != "VOLT") }
    }
}
