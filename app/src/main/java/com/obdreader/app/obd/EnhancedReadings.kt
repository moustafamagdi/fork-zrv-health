package com.obdreader.app.obd

import java.util.Locale

/**
 * Enhanced diagnostics: readings the car's makers put beyond standard OBD2, read with the two
 * "read data" services (22 ReadDataByIdentifier, 21 ReadDataByLocalIdentifier), and GM's 1A on
 * GM-family cars. All of them only read.
 *
 * Makers don't publish these, so each reading here comes from owners testing them on their own
 * cars (community vehicle profiles); a car only shows the ones it answers, and the app says that
 * they're community-sourced. Each is tied to the makes, and where it's known only on some, the
 * models, it was found on, so a request is never sent to a car whose maker uses that number for
 * something else.
 */
object EnhancedReadings {

    data class Reading(
        val id: String,
        val name: String,
        /** The module that answers, as the user sees it ("Engine computer", "Body module"). */
        val module: String,
        /** Its address (null: the car's default OBD2 address) and the address it answers from. */
        val header: String?,
        val reply: String?,
        /** The request, e.g. "221E1C". */
        val request: String,
        val unit: String,
        val decimals: Int,
        /** The value from the answer's data bytes (after the reply's service and identifier). */
        val decode: (IntArray) -> Double?,
        /** False for a reading seen in only one owner-made list, not yet checked on a second car: marked "unconfirmed". */
        val confirmed: Boolean = true,
    ) {
        /** The answer starts with the service + 0x40 and the identifier: "221E1C" → "621E1C". */
        val replyHeader: String get() = String.format(Locale.US, "%02X", request.substring(0, 2).toInt(16) + 0x40) + request.substring(2)

        fun format(v: Double): String =
            String.format(Locale.US, "%,.${decimals}f", v) + if (unit.isEmpty()) "" else if (unit == "%") "%" else " $unit"
    }

    // Byte helpers: big-endian unsigned and signed values from the answer's data bytes.
    private fun u(b: IntArray, i: Int, n: Int): Double? {
        if (i < 0 || i + n > b.size) return null
        var v = 0L
        for (k in 0 until n) v = (v shl 8) or (b[i + k].toLong() and 0xFF)
        return v.toDouble()
    }
    private fun s(b: IntArray, i: Int, n: Int): Double? = u(b, i, n)?.let { v ->
        val full = Math.pow(2.0, 8.0 * n); if (v >= full / 2) v - full else v
    }

    private fun r(id: String, name: String, module: String, header: String?, request: String, unit: String, decimals: Int, decode: (IntArray) -> Double?) =
        Reading(id, name, module, header, header?.let { replyFor(it) }, request, unit, decimals, decode)

    /**
     * A transmission temperature only when it's one a gearbox can have (-40 to 200 °C): some cars
     * answer "no reading yet" with the highest number the request can carry.
     */
    private fun gearbox(c: Double?): Double? = c?.takeIf { it in -40.0..200.0 }

    /** The usual answer address: + 8 for 11-bit addresses; for 29-bit ones ("18DA1EF1"), the two addresses swapped ("18DAF11E"). */
    internal fun replyFor(h: String): String =
        if (h.length == 8) h.substring(0, 4) + h.substring(6, 8) + h.substring(4, 6)
        else String.format(Locale.US, "%03X", h.toInt(16) + 8)

    private const val PCM = "Engine computer"
    private const val TCM = "Transmission"

    /** Ford's (and the Ford-built Mazdas') engine computer and body module. */
    private val FORD = listOf(
        r("ford.trans_temp", "Transmission fluid temperature", PCM, "7E0", "221E1C", "°C", 1) { b -> s(b, 0, 2)?.div(16) },
        // The same temperature on cars that give it from the transmission computer, and under the number
        // older Fords (such as the 2002–2010 Explorer) use, which comes in eighths of a °F.
        r("ford.trans_temp", "Transmission fluid temperature", TCM, "7E1", "221E1C", "°C", 1) { b -> s(b, 0, 2)?.div(16) },
        r("ford.trans_temp", "Transmission fluid temperature", TCM, "7E1", "221674", "°C", 1) { b -> u(b, 0, 2)?.let { (it / 8 - 32) * 5 / 9 } },
        r("ford.trans_temp", "Transmission fluid temperature", PCM, "7E0", "221674", "°C", 1) { b -> u(b, 0, 2)?.let { (it / 8 - 32) * 5 / 9 } },
        // Hybrids and plug-ins (2020 on Escape/Kuga, Maverick, Mondeo and Fusion hybrids, C-Max) give it
        // from the hybrid transmission computer at 7E6, the same way.
        r("ford.trans_temp", "Transmission fluid temperature", TCM, "7E6", "221E1C", "°C", 1) { b -> gearbox(s(b, 0, 2)?.div(16)) },
        r("ford.gear", "Gear engaged", PCM, "7E0", "221E12", "", 0) { b -> u(b, 0, 1) },
        r("ford.oil_life", "Oil life remaining", PCM, "7E0", "22054B", "%", 0) { b -> u(b, 0, 1) },
        r("ford.fuel_pump", "Fuel pump duty", PCM, "7E0", "220307", "%", 0) { b -> u(b, 0, 1)?.times(100)?.div(255) },
        r("ford.wastegate", "Turbo wastegate", PCM, "7E0", "220462", "%", 0) { b -> u(b, 0, 1)?.times(100)?.div(128) },
        r("ford.odometer", "Odometer", "Body module", "726", "22DD01", "km", 0) { b -> u(b, 0, 3) },
        r("ford.batt_charge", "12-volt battery charge", "Body module", "726", "224028", "%", 0) { b -> u(b, 0, 1) },
        r("ford.batt_temp", "12-volt battery temperature", "Body module", "726", "224029", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
    )

    private val TOYOTA = listOf(
        r("toyota.odometer", "Odometer", PCM, "7E0", "2128", "km", 0) { b -> u(b, 0, 3) },
        r("toyota.oil_temp", "Engine oil temperature", PCM, "7E0", "2151", "°C", 0) { b -> u(b, 11, 1)?.minus(40) },
        r("toyota.fuel_litres", "Fuel in the tank", "Instrument cluster", "7C0", "2129", "L", 1) { b -> u(b, 0, 1)?.div(2) },
        // Automatic transmission fluid in the pan (first two bytes) and at the torque converter (next two),
        // in 1/256 °C above -40: from the transmission computer, or the engine computer on some cars.
        r("toyota.trans_temp", "Transmission fluid temperature", TCM, "7E1", "2182", "°C", 0) { b -> u(b, 0, 2)?.let { it / 256 - 40 } },
        r("toyota.trans_temp", "Transmission fluid temperature", PCM, "7E0", "2182", "°C", 0) { b -> u(b, 0, 2)?.let { it / 256 - 40 } },
        // 2018 on (8- and 10-speed automatics and the Direct Shift CVT): the same 1/256 °C above -40, under a
        // newer number, from the transmission computer at 701 or the engine computer at 700.
        r("toyota.trans_temp", "Transmission fluid temperature", TCM, "701", "221627", "°C", 0) { b -> gearbox(u(b, 0, 2)?.let { it / 256 - 40 }) },
        r("toyota.trans_temp", "Transmission fluid temperature", PCM, "700", "221627", "°C", 0) { b -> gearbox(u(b, 0, 2)?.let { it / 256 - 40 }) },
        // Hybrids: the transaxle's oil temperature, from the hybrid control computer at 7D2 (third byte).
        r("toyota.trans_temp", "Transmission fluid temperature", "Hybrid system", "7D2", "221040", "°C", 0) { b -> gearbox(u(b, 2, 1)?.minus(40)) },
        // The GR Yaris and GR Corolla (manual gearbox), from the engine computer at 700.
        r("toyota.trans_temp", "Transmission fluid temperature", PCM, "700", "221638", "°C", 0) { b -> gearbox(u(b, 0, 1)?.minus(40)) },
        r("toyota.converter_temp", "Torque converter fluid temperature", TCM, "7E1", "2182", "°C", 0) { b -> u(b, 2, 2)?.let { it / 256 - 40 } },
        r("toyota.converter_temp", "Torque converter fluid temperature", PCM, "7E0", "2182", "°C", 0) { b -> u(b, 2, 2)?.let { it / 256 - 40 } },
    )


    /**
     * Subaru's CVT (Lineartronic) and all-wheel-drive readings. Owners have found them under different
     * numbers on different cars, so each is listed under every number it's been found under, best
     * known first: the transmission computer at 7E1 on 2013–2022 CVT cars, then at 7A3 on newer ones.
     * They share an id, and only the first that answers is shown (see [shown]).
     */
    private val SUBARU = listOf(
        r("subaru.trans_temp", "Transmission fluid temperature", TCM, "7E1", "2210D2", "°C", 0) { b -> u(b, 0, 1)?.minus(50) },
        r("subaru.trans_temp", "Transmission fluid temperature", TCM, "7E1", "221017", "°C", 0) { b -> u(b, 0, 1)?.minus(50) },
        r("subaru.trans_temp", "Transmission fluid temperature", TCM, "7A3", "2210D2", "°C", 0) { b -> u(b, 0, 1)?.minus(50) },
        r("subaru.trans_temp", "Transmission fluid temperature", TCM, "7A3", "221017", "°C", 0) { b -> u(b, 0, 1)?.minus(50) },
        r("subaru.cvt_ratio", "CVT ratio", TCM, "7E1", "22113E", "", 2) { b -> u(b, 0, 2)?.div(256) },
        r("subaru.cvt_ratio", "CVT ratio", TCM, "7E1", "2230DA", "", 2) { b -> u(b, 0, 2)?.div(255) },
        r("subaru.cvt_ratio", "CVT ratio", TCM, "7A3", "2230DA", "", 2) { b -> u(b, 0, 2)?.div(255) },
        r("subaru.primary_pulley", "CVT primary pulley speed", TCM, "7E1", "221146", "rpm", 0) { b -> u(b, 0, 2) },
        r("subaru.primary_pulley", "CVT primary pulley speed", TCM, "7E1", "22300E", "rpm", 0) { b -> u(b, 0, 2) },
        r("subaru.primary_pulley", "CVT primary pulley speed", TCM, "7A3", "22300E", "rpm", 0) { b -> u(b, 0, 2) },
        r("subaru.secondary_pulley", "CVT secondary pulley speed", TCM, "7E1", "221138", "rpm", 0) { b -> u(b, 0, 2) },
        r("subaru.secondary_pulley", "CVT secondary pulley speed", TCM, "7E1", "2230D0", "rpm", 0) { b -> u(b, 0, 2) },
        r("subaru.secondary_pulley", "CVT secondary pulley speed", TCM, "7A3", "2230D0", "rpm", 0) { b -> u(b, 0, 2) },
        r("subaru.turbine", "Torque converter turbine speed", TCM, "7E1", "2210CB", "rpm", 0) { b -> u(b, 0, 1)?.times(32) },
        r("subaru.turbine", "Torque converter turbine speed", TCM, "7E1", "221067", "rpm", 0) { b -> u(b, 0, 1)?.times(32) },
        r("subaru.turbine", "Torque converter turbine speed", TCM, "7A3", "221067", "rpm", 0) { b -> u(b, 0, 1)?.times(32) },
        r("subaru.lockup", "Torque converter lock-up duty", TCM, "7E1", "2210C8", "%", 0) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.lockup", "Torque converter lock-up duty", TCM, "7E1", "221045", "%", 0) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.lockup", "Torque converter lock-up duty", TCM, "7A3", "221045", "%", 0) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.awd_duty", "All-wheel-drive clutch duty", TCM, "7E1", "2210C9", "%", 0) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.awd_duty", "All-wheel-drive clutch duty", TCM, "7E1", "221065", "%", 0) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.awd_duty", "All-wheel-drive clutch duty", TCM, "7A3", "221065", "%", 0) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.maf", "Airflow (engine computer)", PCM, "7A2", "2212ED", "g/s", 2) { b -> u(b, 0, 2)?.div(100) },
    )

    /** Nissan Leaf, 2011–2017 (24 and 30 kWh): the battery controller at 79B. */
    private val LEAF = listOf(
        r("leaf.soc", "Battery charge (state of charge)", "Battery controller", "79B", "2101", "%", 1) { b -> u(b, 34, 3)?.div(10000) },
        r("leaf.capacity", "Battery capacity", "Battery controller", "79B", "2101", "Ah", 1) { b -> u(b, 39, 3)?.div(10000) },
        r("leaf.hv_volts", "Battery voltage", "Battery controller", "79B", "2101", "V", 1) { b -> u(b, 22, 2)?.div(100) },
        r("leaf.lv_volts", "12-volt battery", "Battery controller", "79B", "2101", "V", 2) { b -> u(b, 24, 2)?.div(1000) },
        r("leaf.temp1", "Battery temperature", "Battery controller", "79B", "2104", "°C", 0) { b -> s(b, 3, 1) },
    ).map { it.copy(reply = "7BB") }

    /** Renault Zoe R90 and R110 (2013–2019), on the car's own OBD2 address. */
    private val ZOE = listOf(
        r("zoe.soc", "Battery charge (state of charge)", "Electric vehicle controller", null, "222002", "%", 1) { b -> u(b, 0, 2)?.times(0.02) },
        r("zoe.soh", "Battery health", "Electric vehicle controller", null, "223206", "%", 0) { b -> u(b, 0, 1) },
        r("zoe.range", "Range shown", "Electric vehicle controller", null, "223451", "km", 0) { b -> u(b, 0, 2) },
        r("zoe.odometer", "Odometer", "Electric vehicle controller", null, "222006", "km", 0) { b -> u(b, 0, 3) },
        r("zoe.batt_temp", "Battery temperature", "Electric vehicle controller", null, "222001", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
    )

    /**
     * Subaru's engine computer on the 2014 and later Forester and WRX and the Ascent. These have been
     * seen in only one owner-made list so far, so they're marked unconfirmed. Oil temperature is under
     * one number on the Forester and WRX and another on the Ascent; the first that answers is shown.
     */
    private val SUBARU_ENGINE = listOf(
        r("subaru.oil_temp", "Engine oil temperature", PCM, "7E0", "2210AF", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
        r("subaru.oil_temp", "Engine oil temperature", PCM, "7E0", "229D5C", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
        r("subaru.roughness1", "Misfire (roughness), cylinder 1", PCM, "7E0", "223062", "", 0) { b -> u(b, 0, 1) },
        r("subaru.roughness2", "Misfire (roughness), cylinder 2", PCM, "7E0", "223048", "", 0) { b -> u(b, 0, 1) },
        r("subaru.roughness3", "Misfire (roughness), cylinder 3", PCM, "7E0", "223068", "", 0) { b -> u(b, 0, 1) },
        r("subaru.roughness4", "Misfire (roughness), cylinder 4", PCM, "7E0", "22304A", "", 0) { b -> u(b, 0, 1) },
        r("subaru.knock", "Knock correction", PCM, "7E0", "223018", "°", 2) { b -> u(b, 0, 1)?.let { it / 4 - 32 } },
        r("subaru.cam_right", "Cam timing advance, right bank", PCM, "7E0", "221099", "°", 1) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.cam_left", "Cam timing advance, left bank", PCM, "7E0", "2210B9", "°", 1) { b -> u(b, 0, 1)?.div(2) },
        r("subaru.wastegate", "Turbo wastegate duty", PCM, "7E0", "2210C9", "%", 0) { b -> u(b, 0, 1) },
        r("subaru.fuel_pump", "Fuel pump duty", PCM, "7E0", "2210B3", "%", 0) { b -> u(b, 0, 1)?.times(100)?.div(255) },
        r("subaru.alternator", "Alternator duty", PCM, "7E0", "221093", "%", 0) { b -> u(b, 0, 1) },
        r("subaru.battery_temp", "12-volt battery temperature", PCM, "7E0", "22309A", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
        r("subaru.fan", "Radiator fan duty", PCM, "7E0", "2210E3", "%", 0) { b -> u(b, 0, 1) },
    ).map { it.copy(confirmed = false) }

    /**
     * GM's own makes, Holden included, on CAN (about 2008 on): transmission fluid temperature,
     * which GM keeps under the same number on its older cars. Some cars give it from the
     * transmission computer (7E2, Allison gearboxes among them), others from the engine computer.
     */
    private val GM = listOf(
        r("gm.trans_temp", "Transmission fluid temperature", TCM, "7E2", "221940", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
        r("gm.trans_temp", "Transmission fluid temperature", PCM, "7E0", "221940", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
        // 2022 on (Silverado, Colorado, Tahoe and their GMC twins): the same number, but the transmission
        // computer sits on a 29-bit address with GM's own priority (14) and answers from 142AF1xx;
        // heavy-duty Silverados and the CT4 at xx = 11.
        r("gm.trans_temp", "Transmission fluid temperature", TCM, "14DA18F1", "221940", "°C", 0) { b -> gearbox(u(b, 0, 1)?.minus(40)) }.copy(reply = "142AF118"),
        r("gm.trans_temp", "Transmission fluid temperature", TCM, "14DA11F1", "221940", "°C", 0) { b -> gearbox(u(b, 0, 1)?.minus(40)) }.copy(reply = "142AF111"),
    )

    /**
     * Nissan and Infiniti: transmission (CVT and automatic) fluid temperature, from the transmission
     * computer at 7E1 on most cars up to about 2020, and on the 29-bit address 18DA18F1 on newer ones
     * such as the 2021-on Rogue/X-Trail, where it's the 30th byte of a longer answer.
     */
    private val NISSAN = listOf(
        r("nissan.trans_temp", "Transmission fluid temperature", TCM, "7E1", "22110C", "°C", 0) { b -> u(b, 0, 1)?.minus(40) },
        r("nissan.trans_temp", "Transmission fluid temperature", TCM, "18DA18F1", "222170", "°C", 0) { b -> u(b, 29, 1)?.minus(40) },
    )

    /**
     * Hyundai, Kia and Genesis: transmission fluid temperature from the transmission computer (UDS 22
     * on newer cars, KWP 21 on older ones; the 14th byte either way), and engine oil temperature from
     * the engine computer (the 35th byte, in steps of 0.75 °C from -48 °C).
     */
    private val HYUNDAI_KIA = listOf(
        r("hk.trans_temp", "Transmission fluid temperature", TCM, "7E1", "2201A0", "°C", 0) { b -> u(b, 13, 1)?.minus(40) },
        r("hk.trans_temp", "Transmission fluid temperature", TCM, "7E1", "21A0", "°C", 0) { b -> u(b, 13, 1)?.minus(40) },
        r("hk.oil_temp", "Engine oil temperature", PCM, "7E0", "22E001", "°C", 0) { b -> u(b, 34, 1)?.let { it * 0.75 - 48 } },
        r("hk.oil_temp", "Engine oil temperature", PCM, "7E0", "2101", "°C", 0) { b -> u(b, 34, 1)?.let { it * 0.75 - 48 } },
    )

    /**
     * Honda and Acura: transmission (CVT and automatic) fluid temperature. Honda's transmission
     * computer answers on 29-bit addresses even on cars that talk OBD2 on 11-bit ones, so the
     * adapter switches for it (see ObdSession.readEnhanced): 18DA1EF1 on newer cars, 18DA1DF1 on older.
     */
    private val HONDA = listOf(
        r("honda.trans_temp", "Transmission fluid temperature", TCM, "18DA1EF1", "223083", "°C", 0) { b -> u(b, 14, 1)?.minus(40) },
        r("honda.trans_temp", "Transmission fluid temperature", TCM, "18DA1EF1", "222201", "°C", 0) { b -> u(b, 26, 1)?.minus(40) },
        r("honda.trans_temp", "Transmission fluid temperature", TCM, "18DA1DF1", "222201", "°C", 0) { b -> u(b, 26, 1)?.minus(40) },
        // The 2016 on Civic's CVT, under its own number (same byte).
        r("honda.trans_temp", "Transmission fluid temperature", TCM, "18DA1EF1", "222301", "°C", 0) { b -> gearbox(u(b, 26, 1)?.minus(40)) },
    )

    /** Mazda's own cars (the Ford-built ones get Ford's list): transmission fluid temperature, under the number Ford uses too. */
    private val MAZDA = listOf(
        r("mazda.trans_temp", "Transmission fluid temperature", TCM, "7E1", "221E1C", "°C", 1) { b -> s(b, 0, 2)?.div(16) },
        r("mazda.trans_temp", "Transmission fluid temperature", PCM, "7E0", "221E1C", "°C", 1) { b -> s(b, 0, 2)?.div(16) },
    )

    /**
     * Jeep, Ram, Chrysler and Dodge from about 2012, and the Alfa Romeo Giulia and Maserati Ghibli (8- and
     * 9-speed automatics): transmission fluid temperature from the transmission computer, at 7E1 or, on
     * newer cars (2014 on Cherokee, Compass, Renegade, 2021 on Grand Cherokee, 2025 on Ram), at 18DA18F1.
     */
    private val FCA = listOf(
        r("fca.trans_temp", "Transmission fluid temperature", TCM, "7E1", "2204FE", "°C", 0) { b -> gearbox(u(b, 0, 1)?.minus(40)) },
        r("fca.trans_temp", "Transmission fluid temperature", TCM, "18DA18F1", "2204FE", "°C", 0) { b -> gearbox(u(b, 0, 1)?.minus(40)) },
    )

    /**
     * The Mercedes-built 5-speed automatic in the 2012–2018 Wrangler (JK) and the older Challenger and
     * Charger: A - 50 °C, the 5th byte of one request or the 12th of another (as on Mercedes' own 7-speed).
     */
    private val FCA_W5A580 = listOf(
        r("fca.trans_temp", "Transmission fluid temperature", TCM, "7E1", "215C", "°C", 0) { b -> gearbox(u(b, 4, 1)?.minus(50)) },
        r("fca.trans_temp", "Transmission fluid temperature", TCM, "7E1", "2130", "°C", 0) { b -> gearbox(u(b, 11, 1)?.minus(50)) },
    )

    /**
     * The 6-speed automatic in the Journey, Grand Caravan (Grand Voyager) and older Rams, from the engine
     * computer, in 1/64 °F.
     */
    private val FCA_62TE = listOf(
        r("fca.trans_temp", "Transmission fluid temperature", PCM, "7E0", "22B010", "°C", 0) { b -> gearbox(u(b, 0, 2)?.let { (it / 64 - 32) * 5 / 9 }) },
        r("fca.trans_temp", "Transmission fluid temperature", PCM, "7E0", "2118", "°C", 0) { b -> gearbox(u(b, 0, 2)?.let { (it / 64 - 32) * 5 / 9 }) },
    )

    /** Mercedes-Benz 7G-Tronic and 9G-Tronic: A - 50 °C, the 12th byte, under the newer request then the older. */
    private val MERCEDES = listOf(
        r("mercedes.trans_temp", "Transmission fluid temperature", TCM, "7E1", "220230", "°C", 0) { b -> gearbox(u(b, 11, 1)?.minus(50)) },
        r("mercedes.trans_temp", "Transmission fluid temperature", TCM, "7E1", "2130", "°C", 0) { b -> gearbox(u(b, 11, 1)?.minus(50)) },
    )

    /** Peugeot's EAT6 and EAT8 automatics: the gearbox computer at 6A9, which answers from 689. */
    private val PEUGEOT = listOf(
        r("peugeot.trans_temp", "Transmission fluid temperature", TCM, "6A9", "22D550", "°C", 0) { b -> gearbox(u(b, 0, 1)?.minus(40)) }.copy(reply = "689"),
    )

    /**
     * Citroën, DS and the 2019 and later Opels and Vauxhalls: the same EAT6 and EAT8 gearboxes and gearbox
     * computer as Peugeot's, so the same number. No answers recorded from these makes yet, so unconfirmed
     * (George's choice, 2.5.36).
     */
    private val PEUGEOT_SIBLINGS = PEUGEOT.map { it.copy(confirmed = false) }

    /**
     * The 2013 and later Range Rover (ZF 8-speed): transmission fluid temperature from the transmission
     * computer, A - 40 °C. Answers recorded from one model only, so unconfirmed (George's choice, 2.5.36).
     */
    private val RANGE_ROVER = listOf(
        r("landrover.trans_temp", "Transmission fluid temperature", TCM, "7E1", "221E69", "°C", 0) { b -> gearbox(u(b, 0, 1)?.minus(40)) },
    ).map { it.copy(confirmed = false) }

    /** The 2022 on Mitsubishi Outlander, built with the 2021 on Nissan X-Trail: the same request as Nissan's newer cars. */
    private val MITSUBISHI = listOf(
        r("mitsubishi.trans_temp", "Transmission fluid temperature", TCM, "18DA18F1", "222170", "°C", 0) { b -> gearbox(u(b, 29, 1)?.minus(40)) },
    )

    /** Opel and Vauxhall: GM's own read service, 1A, on the engine computer. */
    private val OPEL = listOf(
        r("opel.oil_life", "Oil life remaining", PCM, "7E0", "1A6D", "%", 0) { b -> u(b, 0, 1)?.div(2.55) },
    )

    private fun mk(make: String?) = make?.substringBefore(" (")?.trim()?.lowercase(Locale.US).orEmpty()
    private fun md(model: String?) = model?.trim()?.lowercase(Locale.US).orEmpty()

    /** The readings to try on this car: those found on its make (and model, where they're model-specific). */
    fun forCar(make: String?, model: String?, year: Int?): List<Reading> {
        val m = mk(make); val mo = md(model)
        val list = mutableListOf<Reading>()
        // The 2011 to 2020 BT-50 is built on Ford's Ranger; the 2021 and later one on Isuzu's D-Max,
        // so it gets neither Ford's readings nor Mazda's own.
        val isuzuBuiltMazda = m == "mazda" && mo == "bt-50" && (year ?: 0) >= 2021
        val fordBuiltMazda = m == "mazda" && (mo == "tribute" || (mo == "bt-50" && (year ?: 0) in 2011..2020))
        if (m in setOf("ford", "lincoln", "mercury") || fordBuiltMazda) list += FORD
        if (m in setOf("toyota", "lexus", "scion")) list += TOYOTA
        if (m == "subaru") list += SUBARU
        if (m == "subaru" && (mo == "ascent" || ((mo == "forester" || mo == "wrx / sti") && (year == null || year >= 2014)))) list += SUBARU_ENGINE
        if (m in setOf("chevrolet", "gmc", "holden", "buick", "cadillac", "pontiac", "saturn", "hummer")) list += GM
        if (m in setOf("nissan", "infiniti") && mo != "leaf") list += NISSAN
        if (m in setOf("hyundai", "kia", "genesis")) list += HYUNDAI_KIA
        if (m in setOf("honda", "acura")) list += HONDA
        if (m == "mazda" && !fordBuiltMazda && !isuzuBuiltMazda) list += MAZDA
        if (m == "nissan" && mo == "leaf" && (year == null || year <= 2017)) list += LEAF
        if (m == "renault" && mo == "zoe" && (year == null || year <= 2019)) list += ZOE
        if (m == "opel / vauxhall" || m == "opel" || m == "vauxhall") list += OPEL
        val fca = m in setOf("jeep", "ram", "chrysler", "dodge") || (m == "alfa romeo" && mo == "giulia") || (m == "maserati" && mo == "ghibli")
        if (fca) list += FCA
        if ((m == "jeep" && mo == "wrangler" && (year == null || year <= 2018)) ||
            (m == "dodge" && (mo == "challenger" || mo == "charger") && (year == null || year <= 2014))) list += FCA_W5A580
        if ((m == "dodge" && (mo == "journey" || mo == "grand caravan")) || (m == "chrysler" && mo == "voyager / town & country") ||
            (m == "ram" && (year == null || year <= 2016) && (mo == "1500" || mo == "2500 / 3500"))) list += FCA_62TE
        if (m == "mercedes-benz") list += MERCEDES
        if (m == "peugeot") list += PEUGEOT
        if (m == "citroën" || m == "citroen" || m == "ds" ||
            ((m == "opel / vauxhall" || m == "opel" || m == "vauxhall") && (year == null || year >= 2019))) list += PEUGEOT_SIBLINGS
        if (m == "land rover" && mo == "range rover" && (year == null || year >= 2013)) list += RANGE_ROVER
        if (m == "mitsubishi" && mo == "outlander" && (year == null || year >= 2022)) list += MITSUBISHI
        return list
    }

    /**
     * The readings to show, from [values] read for [tried]: those that answered, and for a reading
     * listed under several numbers, only the first that answered.
     */
    fun shown(tried: List<Reading>, values: Map<Reading, Double?>): List<Reading> =
        tried.filter { values[it] != null }.distinctBy { it.id }

    /** How many different readings [tried] holds: one listed under several numbers counts once. */
    fun known(tried: List<Reading>): Int = tried.distinctBy { it.id }.size

    /** Every reading, for tests. */
    val ALL: List<Reading> get() = FORD + TOYOTA + SUBARU + SUBARU_ENGINE + GM + NISSAN + HYUNDAI_KIA + HONDA + MAZDA + LEAF + ZOE + OPEL +
        FCA + FCA_W5A580 + FCA_62TE + MERCEDES + PEUGEOT + RANGE_ROVER + MITSUBISHI

    /**
     * Module information: the identifiers every UDS module is meant to answer (ISO 14229), so it
     * works whatever the make. Part numbers and software versions are what a parts counter or a
     * dealer asks for, and the VIN each module holds shows which modules were swapped or
     * programmed with another car's VIN.
     */
    data class Identifier(val did: String, val name: String)

    val IDENTIFIERS = listOf(
        Identifier("F197", "System"),
        Identifier("F187", "Part number"),
        Identifier("F18A", "Supplier"),
        Identifier("F191", "Hardware number"),
        Identifier("F189", "Software version"),
        Identifier("F18C", "Serial number"),
        Identifier("F190", "VIN stored in the module"),
    )

    /** An identifier's text from the answer bytes, printable characters only; null when it's empty. */
    fun identifierText(bytes: IntArray?): String? {
        if (bytes == null) return null
        val printable = bytes.filter { it in 0x20..0x7E }
        // Some modules answer with raw numbers rather than text: show those as hex.
        val text = if (printable.size >= bytes.size / 2 && printable.isNotEmpty()) printable.map { Char(it) }.joinToString("").trim()
        else bytes.joinToString("") { String.format(Locale.US, "%02X", it) }
        return text.ifEmpty { null }
    }
}
