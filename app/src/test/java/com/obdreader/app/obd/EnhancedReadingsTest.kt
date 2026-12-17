package com.obdreader.app.obd

import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnhancedReadingsTest {

    private fun reading(id: String) = EnhancedReadings.ALL.first { it.id == id }

    @Test
    fun readingsOnlyGoToTheMakesTheyWereFoundOn() {
        assertTrue(EnhancedReadings.forCar("Ford", "Focus", 2012).any { it.id == "ford.trans_temp" })
        // The Tribute is Ford-built, so it gets Ford's readings; a Mazda3 gets Mazda's own.
        assertTrue(EnhancedReadings.forCar("Mazda", "Tribute", 2006).any { it.id == "ford.trans_temp" })
        assertTrue(EnhancedReadings.forCar("Mazda", "Tribute", 2006).none { it.id.startsWith("mazda.") })
        // The 2011-2020 BT-50 is a Ford Ranger underneath; the 2021 and later one is an Isuzu D-Max.
        assertTrue(EnhancedReadings.forCar("Mazda", "BT-50", 2015).any { it.id == "ford.trans_temp" })
        assertTrue(EnhancedReadings.forCar("Mazda", "BT-50", 2015).none { it.id.startsWith("mazda.") })
        assertTrue(EnhancedReadings.forCar("Mazda", "BT-50", 2022).none { it.id.startsWith("ford.") || it.id.startsWith("mazda.") })
        assertEquals(setOf("mazda.trans_temp"), EnhancedReadings.forCar("Mazda", "Mazda3", 2015).map { it.id }.toSet())
        assertTrue(EnhancedReadings.forCar("Nissan", "Leaf", 2015).any { it.id == "leaf.soc" })
        assertTrue(EnhancedReadings.forCar("Nissan", "Leaf", 2020).none { it.id.startsWith("leaf") })
        // Peugeot: only its gearbox's temperature (2.5.36); Citroën gets the same, marked unconfirmed.
        assertEquals(setOf("peugeot.trans_temp"), EnhancedReadings.forCar("Peugeot", "308", 2018).map { it.id }.toSet())
        assertTrue(EnhancedReadings.forCar("Citroën", "C5 Aircross", 2020).all { it.id == "peugeot.trans_temp" && !it.confirmed })
        // Every request is a read the guard lets through, and no reading is listed twice under the same number.
        EnhancedReadings.ALL.forEach { assertTrue(it.request, ReadOnlyGuard.isAllowed(it.request)) }
        assertEquals(EnhancedReadings.ALL.size, EnhancedReadings.ALL.map { Triple(it.id, it.header, it.request) }.toSet().size)
        // A reading listed under several numbers is the same reading each time: same name and unit (the module can differ).
        EnhancedReadings.ALL.groupBy { it.id }.values.forEach { v -> assertEquals(v.first().id, 1, v.map { it.name to it.unit }.toSet().size) }
        EnhancedReadings.IDENTIFIERS.forEach { assertTrue(ReadOnlyGuard.isAllowed("22" + it.did)) }
        assertTrue(ReadOnlyGuard.isAllowed("1A6D"))
    }

    @Test
    fun decodesValues() {
        assertEquals(78.0, reading("ford.trans_temp").decode(intArrayOf(0x04, 0xE0))!!, 0.01)
        assertEquals(-10.0, reading("ford.trans_temp").decode(intArrayOf(0xFF, 0x60))!!, 0.01)   // signed: below zero
        assertEquals(123456.0, reading("ford.odometer").decode(intArrayOf(0x01, 0xE2, 0x40))!!, 0.01)
        assertEquals(25.0, reading("ford.batt_temp").decode(intArrayOf(0x41))!!, 0.01)
        assertEquals(51.0, reading("opel.oil_life").decode(intArrayOf(0x82))!!, 0.2)
        assertNull(reading("ford.odometer").decode(intArrayOf(0x01)))   // too short: no value, not a guess
        assertEquals("78.0 °C", reading("ford.trans_temp").format(78.0))
        assertEquals("65%", reading("ford.oil_life").format(65.0))
        assertEquals("621E1C", reading("ford.trans_temp").replyHeader)
        assertEquals("5A6D", reading("opel.oil_life").replyHeader)
        assertEquals("7BB", reading("leaf.soc").reply)
        assertEquals("72E", reading("ford.odometer").reply)
    }

    @Test
    fun subaruTransmissionReadings() {
        val tried = EnhancedReadings.forCar("Subaru", "Outback", 2016)
        val cvt = tried.filter { it.module == "Transmission" }
        assertEquals(listOf("subaru.trans_temp", "subaru.cvt_ratio", "subaru.primary_pulley", "subaru.secondary_pulley", "subaru.turbine", "subaru.lockup", "subaru.awd_duty"), cvt.map { it.id }.distinct())
        // Each is tried at 7E1 (2013–2022 cars) before 7A3 (newer ones); the earlier 7A3 temperature is still tried.
        cvt.groupBy { it.id }.values.forEach { v -> assertEquals(v.first().id, "7E1", v.first().header); assertEquals("7A3", v.last().header) }
        assertTrue(tried.any { it.id == "subaru.trans_temp" && it.header == "7A3" && it.request == "2210D2" })
        assertTrue(cvt.all { it.reply == "7E9" || it.reply == "7AB" })
        // Not tried on other makes.
        assertTrue(EnhancedReadings.forCar("Toyota", "Camry", 2016).none { it.id.startsWith("subaru") })

        fun at(id: String, request: String) = cvt.first { it.id == id && it.request == request }
        assertEquals(40.0, at("subaru.trans_temp", "221017").decode(intArrayOf(90))!!, 1e-9)
        assertEquals(2.5, at("subaru.cvt_ratio", "22113E").decode(intArrayOf(0x02, 0x80))!!, 1e-9)
        assertEquals(1.0, at("subaru.cvt_ratio", "2230DA").decode(intArrayOf(0x00, 0xFF))!!, 1e-9)
        assertEquals(2000.0, at("subaru.primary_pulley", "221146").decode(intArrayOf(0x07, 0xD0))!!, 1e-9)
        assertEquals(1600.0, at("subaru.turbine", "221067").decode(intArrayOf(50))!!, 1e-9)
        assertEquals(50.0, at("subaru.lockup", "2210C8").decode(intArrayOf(100))!!, 1e-9)
        assertEquals(12.5, at("subaru.awd_duty", "221065").decode(intArrayOf(25))!!, 1e-9)
        assertEquals("2.50", at("subaru.cvt_ratio", "22113E").format(2.5))
        assertEquals("2,000 rpm", at("subaru.primary_pulley", "221146").format(2000.0))
    }

    @Test
    fun subaruEngineReadingsAreUnconfirmedAndOnlyOnTheirModels() {
        fun engine(model: String, year: Int?) = EnhancedReadings.forCar("Subaru", model, year).filter { it.header == "7E0" }
        assertEquals(14, engine("Forester", 2016).size)
        assertEquals(14, engine("WRX / STI", 2018).size)
        assertEquals(14, engine("Ascent", 2020).size)
        assertTrue(engine("Forester", 2012).isEmpty())
        assertTrue(engine("Outback", 2016).isEmpty())
        assertTrue(engine("Crosstrek / XV", 2016).isEmpty())
        assertTrue(engine("Forester", 2016).none { it.confirmed })
        // Everything else stays confirmed, but for the Range Rover's gearbox temperature (one model's answers only).
        assertTrue(EnhancedReadings.ALL.filter { (!it.id.startsWith("subaru.") || it.header != "7E0") && it.id != "landrover.trans_temp" }.all { it.confirmed })
        // Oil temperature: the Forester/WRX number first, then the Ascent's; it counts once.
        val tried = EnhancedReadings.forCar("Subaru", "Ascent", 2020)
        assertEquals(listOf("2210AF", "229D5C"), tried.filter { it.id == "subaru.oil_temp" }.map { it.request })
        assertEquals(21, EnhancedReadings.known(tried))
        fun at(id: String) = tried.first { it.id == id }
        assertEquals(90.0, at("subaru.oil_temp").decode(intArrayOf(130))!!, 1e-9)
        assertEquals(-2.5, at("subaru.knock").decode(intArrayOf(118))!!, 1e-9)
        assertEquals(17.5, at("subaru.cam_right").decode(intArrayOf(35))!!, 1e-9)
        assertEquals(40.0, at("subaru.fuel_pump").decode(intArrayOf(102))!!, 1e-9)
        assertEquals(3.0, at("subaru.roughness2").decode(intArrayOf(3))!!, 1e-9)
        assertEquals("-2.50 °", at("subaru.knock").format(-2.5))
    }

    @Test
    fun gmTransmissionTemperature() {
        listOf("Chevrolet" to "Silverado 1500", "Holden" to "Commodore", "GMC" to "Sierra 1500", "Cadillac" to "Escalade").forEach { (make, model) ->
            val gm = EnhancedReadings.forCar(make, model, 2015).filter { it.id == "gm.trans_temp" }
            // The transmission computer first, then the engine computer.
            assertEquals(make, listOf("7E2", "7E0", "14DA18F1", "14DA11F1"), gm.map { it.header })
            assertEquals(listOf("7EA", "7E8", "142AF118", "142AF111"), gm.map { it.reply })
        }
        assertTrue(EnhancedReadings.forCar("Ford", "F-150", 2015).none { it.id.startsWith("gm.") })
        assertTrue(EnhancedReadings.forCar("Opel / Vauxhall", "Astra", 2015).none { it.id.startsWith("gm.") })
        val r = reading("gm.trans_temp")
        assertEquals(85.0, r.decode(intArrayOf(125))!!, 1e-9)
        assertEquals(-40.0, r.decode(intArrayOf(0))!!, 1e-9)
        assertEquals("621940", r.replyHeader)
        assertEquals("85 °C", r.format(85.0))
    }

    @Test
    fun toyotaAndOlderFordTransmissionTemperatures() {
        val toyota = EnhancedReadings.forCar("Lexus", "ES", 2015)
        val pan = toyota.first { it.id == "toyota.trans_temp" }
        val converter = toyota.first { it.id == "toyota.converter_temp" }
        assertEquals("7E1", pan.header); assertEquals("6182", pan.replyHeader)
        // 0x7D00 is 125 × 256: 85 °C in the pan; the converter's two bytes follow.
        assertEquals(85.0, pan.decode(intArrayOf(0x7D, 0x00, 0x82, 0x80))!!, 1e-9)
        assertEquals(90.5, converter.decode(intArrayOf(0x7D, 0x00, 0x82, 0x80))!!, 1e-9)
        assertNull(converter.decode(intArrayOf(0x7D, 0x00)))   // a car that only gives the pan
        // Ford: the newer number first (the demo car answers it), then the older one, in eighths of a °F.
        val ford = EnhancedReadings.forCar("Ford", "Explorer", 2007).filter { it.id == "ford.trans_temp" }
        assertEquals(listOf("7E0" to "221E1C", "7E1" to "221E1C", "7E1" to "221674", "7E0" to "221674", "7E6" to "221E1C"), ford.map { it.header to it.request })
        assertEquals(80.0, ford[2].decode(intArrayOf(0x05, 0x80))!!, 1e-9)   // 1408 / 8 = 176 °F
        assertEquals("80.0 °C", ford[2].format(80.0))
    }

    @Test
    fun nissanHyundaiKiaHondaAndMazdaReadings() {
        fun ids(make: String, model: String) = EnhancedReadings.forCar(make, model, 2018).map { it.id }.toSet()
        assertEquals(setOf("nissan.trans_temp"), ids("Nissan", "Rogue"))
        assertEquals(setOf("nissan.trans_temp"), ids("Infiniti", "QX60"))
        assertTrue(ids("Nissan", "Leaf").none { it == "nissan.trans_temp" })
        listOf("Hyundai" to "Tucson", "Kia" to "Sorento", "Genesis" to "G70").forEach { (make, model) ->
            assertEquals(make, setOf("hk.trans_temp", "hk.oil_temp"), ids(make, model))
        }
        assertEquals(setOf("honda.trans_temp"), ids("Honda", "CR-V"))
        assertEquals(setOf("honda.trans_temp"), ids("Acura", "MDX"))

        fun at(id: String, header: String, request: String) = EnhancedReadings.ALL.first { it.id == id && it.header == header && it.request == request }
        fun bytes(n: Int, at: Int, v: Int) = IntArray(n).also { it[at] = v }
        // Nissan: the first byte at 7E1; the 30th of a longer answer on the 29-bit address, which answers from 18DAF118.
        assertEquals(59.0, at("nissan.trans_temp", "7E1", "22110C").decode(intArrayOf(0x63))!!, 1e-9)
        val wide = at("nissan.trans_temp", "18DA18F1", "222170")
        assertEquals("18DAF118", wide.reply)
        assertEquals(67.0, wide.decode(bytes(31, 29, 0x6B))!!, 1e-9)
        assertNull(wide.decode(IntArray(20)))
        // Hyundai and Kia: the 14th byte, newer and older requests; oil in 0.75 °C steps from -48 °C.
        assertEquals(73.0, at("hk.trans_temp", "7E1", "21A0").decode(bytes(20, 13, 0x71))!!, 1e-9)
        assertEquals(49.0, at("hk.trans_temp", "7E1", "2201A0").decode(bytes(20, 13, 0x59))!!, 1e-9)
        assertEquals(93.0, at("hk.oil_temp", "7E0", "2101").decode(bytes(40, 34, 188))!!, 1e-9)
        assertEquals(72.75, at("hk.oil_temp", "7E0", "22E001").decode(bytes(40, 34, 161))!!, 1e-9)
        // Honda: 29-bit transmission computer, newer address first.
        val honda = EnhancedReadings.forCar("Honda", "Pilot", 2017).filter { it.id == "honda.trans_temp" }
        assertEquals(listOf("18DA1EF1", "18DA1EF1", "18DA1DF1", "18DA1EF1"), honda.map { it.header })
        assertEquals(listOf("18DAF11E", "18DAF11E", "18DAF11D", "18DAF11E"), honda.map { it.reply })
        assertEquals(15.0, honda[0].decode(bytes(20, 14, 0x37))!!, 1e-9)
        assertEquals(45.0, honda[2].decode(bytes(30, 26, 0x55))!!, 1e-9)
        // Mazda: signed sixteenths of a degree, as on Fords.
        val mazda = at("mazda.trans_temp", "7E1", "221E1C")
        assertEquals(32.0, mazda.decode(intArrayOf(0x02, 0x00))!!, 1e-9)
        assertEquals(-0.3125, mazda.decode(intArrayOf(0xFF, 0xFB))!!, 1e-9)
        assertEquals("621E1C", mazda.replyHeader)
    }

    @Test
    fun aReadingUnderSeveralNumbersShowsOnce() {
        val tried = EnhancedReadings.forCar("Subaru", "Outback", 2018)
        assertEquals(8, EnhancedReadings.known(tried))
        // The car answers the temperature under two numbers and the ratio under one: two readings, the first number's value.
        val first = tried.first { it.id == "subaru.trans_temp" }
        val second = tried.filter { it.id == "subaru.trans_temp" }[1]
        val ratio = tried.last { it.id == "subaru.cvt_ratio" }
        val values = tried.associateWith { r -> when (r) { first -> 40.0; second -> 41.0; ratio -> 2.1; else -> null } }
        val shown = EnhancedReadings.shown(tried, values)
        assertEquals(listOf("subaru.trans_temp", "subaru.cvt_ratio"), shown.map { it.id })
        assertEquals(40.0, values[shown[0]]!!, 1e-9)
        assertTrue(EnhancedReadings.shown(tried, emptyMap()).isEmpty())
        // Readings listed once count as before; Ford's transmission temperature counts once.
        val leaf = EnhancedReadings.forCar("Nissan", "Leaf", 2015)
        assertEquals(leaf.size, EnhancedReadings.known(leaf))
        assertEquals(8, EnhancedReadings.known(EnhancedReadings.forCar("Ford", "Focus", 2012)))
    }

    @Test
    fun moduleIdentifiers() {
        assertEquals("1L8T-2C219-AB", EnhancedReadings.identifierText("1L8T-2C219-AB".map { it.code }.toIntArray()))
        assertEquals("0102A0FF", EnhancedReadings.identifierText(intArrayOf(1, 2, 0xA0, 0xFF)))
        assertNull(EnhancedReadings.identifierText(intArrayOf()))
        assertEquals(listOf("ECM-EngineControl"), ElmParser.parseEcuNames(listOf("490A01" + "ECM-EngineControl".padEnd(20, '\u0000').map { String.format("%02X", it.code) }.joinToString(""))))
    }

    @Test
    fun theDemoCarAnswersFordReadings() = runBlocking {
        val c = ElmClient(DemoTransport().apply { open() })
        val r = reading("ford.odometer")
        val lines = c.sequence(listOf("ATSH 726" to 1000L, "ATCRA 72E" to 1000L, r.request to 2000L), listOf("ATCRA", "ATSH 7DF")).last()
        assertEquals(123456.0, r.decode(ElmParser.extractData(lines, r.replyHeader)!!)!!, 0.01)
        val abs = c.sequence(listOf("ATSH 760" to 1000L, "22F187" to 2000L), listOf("ATSH 7DF")).last()
        assertEquals("1L8T-2C219-AB", EnhancedReadings.identifierText(ElmParser.extractData(abs, "62F187")))
        assertTrue(ElmParser.errorIn(c.sequence(listOf("ATSH 7E0" to 1000L, "220462" to 2000L), listOf("ATSH 7DF")).last()) != null)
    }

    @Test
    fun theAdapterIsPutBackEvenWhenAReadIsCancelled() = runBlocking {
        val sent = java.util.Collections.synchronizedList(mutableListOf<String>())
        val started = kotlinx.coroutines.CompletableDeferred<Unit>()
        val transport = object : ObdTransport {
            override val name = "test"
            override fun open() {}
            override fun close() {}
            override fun exchange(command: String, timeoutMs: Long): String {
                sent += command
                if (command == "222201") { started.complete(Unit); Thread.sleep(300) }
                return "OK\r\r>"
            }
        }
        val c = ElmClient(transport)
        val job = launch(kotlinx.coroutines.Dispatchers.Default) { c.sequence(listOf("ATSP7" to 1000L, "222201" to 2000L, "222202" to 2000L), listOf("ATSH 7DF", "ATSP6")) }
        started.await(); job.cancel(); job.join()
        assertTrue(sent.toString(), sent.containsAll(listOf("ATSH 7DF", "ATSP6")))
        assertTrue(sent.toString(), "222202" !in sent)
    }
    @Test
    fun noReadingIsEverAskedOfAnAirbagModule() {
        // Every make and model the app lists, in every year it was sold: none of the enhanced readings it
        // would ask for (Enhanced diagnostics, Gearbox temp) points at one of that make's airbag addresses.
        VehicleCatalog.MAKES.forEach { make ->
            val airbag = ModuleScan.airbagAddresses(make.name)
            make.models.forEach { model ->
                (model.from..model.to).forEach { year ->
                    EnhancedReadings.forCar(make.name, model.name, year).forEach { r ->
                        val h = r.header ?: return@forEach
                        assertTrue("${make.name} ${model.name} $year: ${r.id} at $h", h !in airbag)
                    }
                }
            }
        }
    }
}
