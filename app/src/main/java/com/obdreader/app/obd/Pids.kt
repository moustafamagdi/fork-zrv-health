package com.obdreader.app.obd

import com.obdreader.app.session.AppLanguage
import java.util.Locale

data class Pid(
    val number: Int,
    val label: String,
    val unit: String,
    val decimals: Int,
    val bytes: Int,
    /** Fast PIDs are polled every cycle; slow ones every few cycles. */
    val fast: Boolean,
    /** Display range for gauges and bars. */
    val min: Double,
    val max: Double,
    /** Values at or above this are highlighted as a warning (null = never). */
    val warnAbove: Double?,
    val decode: (IntArray) -> Double,
) {
    val hex: String get() = String.format(Locale.US, "%02X", number)

    /** Arabic name for this reading (see [Pids.labelArFor]); [label] stays English for logs, CSV and tests. */
    val labelAr: String get() = Pids.labelArFor(number, label)

    /** The name to show on screen, in the app's current language. Use this at every display site. */
    val displayLabel: String get() = AppLanguage.t(labelAr, label)
}

object Pids {
    const val RPM = 0x0C
    const val SPEED = 0x0D

    val dashboard: List<Pid> = listOf(
        Pid(RPM, "Engine RPM", "rpm", 0, 2, true, 0.0, 8000.0, 6500.0) { (it[0] * 256 + it[1]) / 4.0 },
        Pid(SPEED, "Speed", "km/h", 0, 1, true, 0.0, 200.0, null) { it[0].toDouble() },
        Pid(0x11, "Throttle body", "%", 0, 1, true, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x04, "Engine load", "%", 0, 1, true, 0.0, 100.0, 90.0) { it[0] * 100.0 / 255.0 },
        Pid(0x05, "Coolant", "°C", 0, 1, false, 40.0, 120.0, 108.0) { CoolantReading.decode(it[0]) },
        Pid(0x0F, "Intake air", "°C", 0, 1, false, -20.0, 80.0, 65.0) { it[0] - 40.0 },
        Pid(0x0B, "Manifold pressure", "kPa", 0, 1, true, 0.0, 250.0, null) { it[0].toDouble() },
        Pid(0x10, "MAF airflow", "g/s", 1, 2, true, 0.0, 100.0, null) { (it[0] * 256 + it[1]) / 100.0 },
        Pid(0x0E, "Timing advance", "°", 1, 1, true, -10.0, 50.0, null) { it[0] / 2.0 - 64.0 },
        Pid(0x2F, "Fuel level", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x46, "Ambient air", "°C", 0, 1, false, -10.0, 50.0, null) { it[0] - 40.0 },
        Pid(0x5C, "Oil temp", "°C", 0, 1, false, 40.0, 150.0, 130.0) { it[0] - 40.0 },
    )

    /**
     * More standard readings (SAE J1979, service 01), polled only when the car lists them in its
     * supported-readings answer. They aren't on the Dashboard by default: they can be graphed and
     * picked for the Dashboard's readouts. Engine oil pressure and oil life aren't here because the
     * standard has no service 01 reading for them (some makers offer them as their own readings).
     * Turbo speed, diesel particulate filter pressure and temperature, and the NOx sensor aren't
     * either: the standard lists them, but their layout and scaling aren't published openly, and
     * the app doesn't guess. (Boost pressure control and wastegate control were added by the
     * ZR-V Health fork, with layouts from the OBDb SAEJ1979 signal set.)
     *
     * Fuel system status (03) and fuel type (51) are codes, not amounts: they're read like the others
     * and shown as words (see [FuelInfo]), never graphed.
     */
    val extra: List<Pid> = listOf(
        Pid(0x03, "Fuel system status", "", 0, 2, false, 0.0, 16.0, null) { it[0].toDouble() },
        Pid(0x06, "Short-term fuel trim, bank 1", "%", 1, 1, false, -25.0, 25.0, null) { trim(it[0]) },
        Pid(0x07, "Long-term fuel trim, bank 1", "%", 1, 1, false, -25.0, 25.0, null) { trim(it[0]) },
        Pid(0x08, "Short-term fuel trim, bank 2", "%", 1, 1, false, -25.0, 25.0, null) { trim(it[0]) },
        Pid(0x09, "Long-term fuel trim, bank 2", "%", 1, 1, false, -25.0, 25.0, null) { trim(it[0]) },
        Pid(0x0A, "Fuel pressure", "kPa", 0, 1, false, 0.0, 765.0, null) { it[0] * 3.0 },
        Pid(0x1F, "Run time since start", "min", 1, 2, false, 0.0, 120.0, null) { (it[0] * 256 + it[1]) / 60.0 },
    ) + (0..7).map { i ->
        // Narrow-band oxygen sensors: A is the voltage; B (the sensor's own trim) isn't shown.
        Pid(0x14 + i, o2Name(i, false) + " voltage", "V", 2, 2, false, 0.0, 1.0, null) { it[0] / 200.0 }
    } + listOf(
        Pid(0x22, "Fuel rail pressure (relative)", "kPa", 0, 2, false, 0.0, 5177.0, null) { (it[0] * 256 + it[1]) * 0.079 },
        Pid(0x23, "Fuel rail pressure", "kPa", 0, 2, false, 0.0, 200_000.0, null) { (it[0] * 256 + it[1]) * 10.0 },
    ) + (0..7).map { i ->
        // Wide-band oxygen sensors: AB is lambda (the air-fuel equivalence ratio); CD, the voltage, isn't shown.
        Pid(0x24 + i, o2Name(i, false) + " lambda", "λ", 2, 4, false, 0.7, 1.3, null) { (it[0] * 256 + it[1]) * 2.0 / 65536.0 }
    } + (0..7).map { i ->
        // Wide-band oxygen sensors that report a current: AB is lambda (as 24 to 2B), CD the sensor's
        // pumping current in mA. The current is shown: about 0 at lambda 1.
        Pid(0x34 + i, o2Name(i, false) + " current", "mA", 2, 4, false, -5.0, 5.0, null) { (it[2] * 256 + it[3]) / 256.0 - 128.0 }
    } + listOf(
        Pid(0x2C, "Commanded EGR", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x2D, "EGR error", "%", 1, 1, false, -50.0, 50.0, null) { trim(it[0]) },
        Pid(0x32, "Evap vapour pressure", "Pa", 0, 2, false, -2000.0, 2000.0, null) { b ->
            // Two's complement: the top bit makes it negative.
            val raw = b[0] * 256 + b[1]
            (if (raw >= 0x8000) raw - 0x10000 else raw) / 4.0
        },
        Pid(0x3C, "Catalyst temp, bank 1 sensor 1", "°C", 0, 2, false, 0.0, 1000.0, null) { catalyst(it) },
        Pid(0x3D, "Catalyst temp, bank 2 sensor 1", "°C", 0, 2, false, 0.0, 1000.0, null) { catalyst(it) },
        Pid(0x3E, "Catalyst temp, bank 1 sensor 2", "°C", 0, 2, false, 0.0, 1000.0, null) { catalyst(it) },
        Pid(0x3F, "Catalyst temp, bank 2 sensor 2", "°C", 0, 2, false, 0.0, 1000.0, null) { catalyst(it) },
        Pid(0x42, "Module voltage", "V", 2, 2, true, 10.0, 16.0, null) { (it[0] * 256 + it[1]) / 1000.0 },
        Pid(0x43, "Absolute engine load", "%", 0, 2, false, 0.0, 200.0, null) { (it[0] * 256 + it[1]) * 100.0 / 255.0 },
        Pid(0x44, "Commanded lambda", "λ", 2, 2, false, 0.7, 1.3, null) { (it[0] * 256 + it[1]) * 2.0 / 65536.0 },
        Pid(0x45, "Relative throttle", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x47, "Throttle position B", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x48, "Throttle position C", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x49, "Accelerator pedal D", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x4A, "Accelerator pedal E", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x4B, "Accelerator pedal F", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x4C, "Commanded throttle", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x51, "Fuel type", "", 0, 1, false, 0.0, 23.0, null) { it[0].toDouble() },
        Pid(0x52, "Ethanol", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x59, "Fuel rail pressure (absolute)", "kPa", 0, 2, false, 0.0, 200_000.0, null) { (it[0] * 256 + it[1]) * 10.0 },
        Pid(0x5A, "Relative accelerator pedal", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        // Hybrids and electric cars: the high-voltage battery's remaining charge, as the car reports it.
        Pid(0x5B, "Hybrid/EV battery remaining", "%", 0, 1, false, 0.0, 100.0, null) { it[0] * 100.0 / 255.0 },
        Pid(0x5D, "Fuel injection timing", "°", 1, 2, false, -30.0, 30.0, null) { (it[0] * 256 + it[1]) / 128.0 - 210.0 },
        Pid(0x5E, "Fuel rate", "L/h", 1, 2, false, 0.0, 50.0, null) { (it[0] * 256 + it[1]) / 20.0 },
        Pid(0x61, "Driver demand torque", "%", 0, 1, false, -25.0, 100.0, null) { it[0] - 125.0 },
        Pid(0x62, "Actual torque", "%", 0, 1, false, -25.0, 100.0, null) { it[0] - 125.0 },
        Pid(0x63, "Reference torque", "Nm", 0, 2, false, 0.0, 1000.0, null) { (it[0] * 256 + it[1]).toDouble() },
        // ZR-V Health: boost and wastegate, verified as supported on the petrol ZR-V. Layouts and
        // scaling per SAE J1979 as listed in the OBDb SAEJ1979 signal set. One value per PID is
        // shown (the actual), as readings are keyed by PID hex.
        Pid(0x70, "Boost pressure (actual)", "kPa", 0, 10, true, 0.0, 300.0, null) { b ->
            // Byte A: bit 0 = commanded A, bit 1 = actual A, bit 2 = A status, bits 3-5 the same
            // for B. BC commanded A, DE actual A, FG commanded B, HI actual B, each
            // (256 * hi + lo) / 32 kPa; J holds the control statuses.
            if (b[0] and 2 == 0) Double.NaN else (b[3] * 256 + b[4]) / 32.0
        },
        Pid(0x72, "Wastegate position", "%", 0, 5, false, 0.0, 100.0, null) { b ->
            // Byte A: bit 0 = commanded A, bit 1 = actual A, bit 2 = commanded B, bit 3 = actual B.
            // B commanded A, C actual A, D commanded B, E actual B, each byte * 100 / 255 %.
            // 0% is fully closed (full boost), 100% fully open (boost dumped).
            if (b[0] and 2 == 0) Double.NaN else b[2] * 100.0 / 255.0
        },
        Pid(0x78, "Exhaust gas temp, bank 1", "°C", 0, 9, false, 0.0, 1000.0, null) { egt(it) },
        Pid(0x79, "Exhaust gas temp, bank 2", "°C", 0, 9, false, 0.0, 1000.0, null) { egt(it) },
        Pid(0x8E, "Engine friction torque", "%", 0, 1, false, -25.0, 25.0, null) { it[0] - 125.0 },
        Pid(0xA2, "Cylinder fuel rate", "mg/stroke", 1, 2, false, 0.0, 100.0, null) { (it[0] * 256 + it[1]) / 32.0 },
        Pid(0xA4, "Gear ratio", "", 2, 4, false, 0.0, 5.0, null) { b ->
            // A bit 1 says whether the ratio is given; CD is the ratio of the gear engaged, in thousandths.
            if (b[0] and 0x02 == 0) Double.NaN else (b[2] * 256 + b[3]) / 1000.0
        },
        Pid(0xA5, "AdBlue (DEF) dosing", "%", 1, 4, false, 0.0, 100.0, null) { b ->
            // A bit 0 says whether dosing is reported; B is the commanded dosing in half per cent.
            if (b[0] and 0x01 == 0) Double.NaN else b[1] / 2.0
        },
        Pid(0xA6, "Odometer", "km", 0, 4, false, 0.0, 500_000.0, null) { b ->
            ((b[0].toLong() shl 24) or (b[1].toLong() shl 16) or (b[2].toLong() shl 8) or b[3].toLong()) / 10.0
        },
        Pid(0x7F, "Total engine run time", "h", 1, 13, false, 0.0, 10_000.0, null) { b ->
            // B to E: total run time in seconds (A says which of the three totals are given).
            ((b[1].toLong() shl 24) or (b[2].toLong() shl 16) or (b[3].toLong() shl 8) or b[4].toLong()) / 3600.0
        },
    )

    /** Every reading the app polls: the Dashboard's, then [extra]. */
    val all: List<Pid> = dashboard + extra

    /** Readings that are codes shown as words, so they're never graphed or put in a readout. */
    val TEXT_ONLY: Set<String> = setOf("03", "51")

    /** The readings that can be graphed or put in a readout, beyond the Dashboard's. */
    val extraNumbers: List<Pid> = extra.filter { it.hex !in TEXT_ONLY }

    fun byHex(hex: String): Pid? = all.firstOrNull { it.hex == hex }

    /**
     * Arabic name for a reading, by PID number (so stand-in PIDs built elsewhere, e.g. the
     * 0x66/0x67/0x68 sensors in CarCoverage and barometric pressure in Boost, are covered too).
     * [englishLabel] breaks ties where one number is shown under two names (0x49).
     */
    fun labelArFor(number: Int, englishLabel: String): String {
        when (englishLabel) {
            "Accelerator pedal" -> return "دواسة البنزين"
            "Coolant (sensor)" -> return "سائل التبريد (حساس)"
            "Intake air (sensor)" -> return "هواء السحب (حساس)"
            "MAF airflow (sensor)" -> return "تدفق الهواء MAF (حساس)"
        }
        return when (number) {
            0x03 -> "حالة نظام البنزين"
            0x04 -> "حمل المحرك"
            0x05 -> "سائل التبريد"
            0x06 -> "تصحيح البنزين الفوري، صف 1"
            0x07 -> "تصحيح البنزين طويل المدى، صف 1"
            0x08 -> "تصحيح البنزين الفوري، صف 2"
            0x09 -> "تصحيح البنزين طويل المدى، صف 2"
            0x0A -> "ضغط البنزين"
            0x0B -> "ضغط المانيفولد"
            0x0C -> "سرعة المحرك"
            0x0D -> "السرعة"
            0x0E -> "تقديم الإشعال"
            0x0F -> "هواء السحب"
            0x10 -> "تدفق الهواء MAF"
            0x11 -> "بوابة الهواء"
            in 0x14..0x1B -> o2NameAr(number - 0x14, false) + " (فولت)"
            0x1F -> "وقت التشغيل من البدء"
            0x22 -> "ضغط مسطرة البنزين (نسبي)"
            0x23 -> "ضغط مسطرة البنزين"
            in 0x24..0x2B -> o2NameAr(number - 0x24, false) + " (لامدا)"
            0x2C -> "EGR المطلوب"
            0x2D -> "خطأ EGR"
            0x2F -> "مستوى البنزين"
            0x32 -> "ضغط بخار التبخير"
            0x33 -> "الضغط الجوي"
            in 0x34..0x3B -> o2NameAr(number - 0x34, false) + " (تيار)"
            0x3C -> "حرارة المحفز، صف 1 حساس 1"
            0x3D -> "حرارة المحفز، صف 2 حساس 1"
            0x3E -> "حرارة المحفز، صف 1 حساس 2"
            0x3F -> "حرارة المحفز، صف 2 حساس 2"
            0x42 -> "فولت وحدة التحكم"
            0x43 -> "حمل المحرك المطلق"
            0x44 -> "لامدا المطلوبة"
            0x45 -> "بوابة الهواء النسبية"
            0x46 -> "حرارة الجو"
            0x47 -> "وضع بوابة الهواء B"
            0x48 -> "وضع بوابة الهواء C"
            0x49 -> "دواسة البنزين D"
            0x4A -> "دواسة البنزين E"
            0x4B -> "دواسة البنزين F"
            0x4C -> "بوابة الهواء المطلوبة"
            0x51 -> "نوع البنزين"
            0x52 -> "الإيثانول"
            0x59 -> "ضغط مسطرة البنزين (مطلق)"
            0x5A -> "دواسة البنزين النسبية"
            0x5B -> "شحن بطارية الهايبرد/الكهرباء المتبقي"
            0x5C -> "حرارة زيت المحرك"
            0x5D -> "توقيت حقن البنزين"
            0x5E -> "معدل استهلاك البنزين"
            0x61 -> "العزم المطلوب من السائق"
            0x62 -> "العزم الفعلي"
            0x63 -> "العزم المرجعي"
            0x66 -> "تدفق الهواء MAF (حساس)"
            0x67 -> "سائل التبريد (حساس)"
            0x68 -> "هواء السحب (حساس)"
            0x70 -> "ضغط البوست (الفعلي)"
            0x72 -> "وضع الويستجيت"
            0x78 -> "حرارة غاز العادم، صف 1"
            0x79 -> "حرارة غاز العادم، صف 2"
            0x7F -> "إجمالي وقت تشغيل المحرك"
            0x8E -> "عزم احتكاك المحرك"
            0xA2 -> "بنزين الأسطوانة"
            0xA4 -> "نسبة الترس"
            0xA5 -> "جرعة AdBlue (DEF)"
            0xA6 -> "عداد المسافة"
            else -> englishLabel
        }
    }

    /** Arabic oxygen-sensor name, mirroring [o2Name]. */
    fun o2NameAr(index: Int, fourBanks: Boolean): String {
        val (bank, sensor) = if (fourBanks) (index / 2 + 1) to (index % 2 + 1) else (index / 4 + 1) to (index % 4 + 1)
        return "حساس أكسجين صف $bank حساس $sensor"
    }

    /**
     * Localizes a live-data label that was built as English elsewhere (a graph channel, a widget
     * cell, an oxygen-sensor relabel, a group heading): known reading names become Arabic in
     * Arabic mode, anything else (already Arabic, a maker reading, "RPM") passes through.
     * Idempotent, so it is safe on a label that is already localized.
     */
    fun localizeLabel(english: String): String {
        if (!AppLanguage.isArabic()) return english
        EXTRA_LABELS_AR[english]?.let { return it }
        O2_LABEL.matchEntire(english)?.let { m ->
            val kind = when (m.groupValues[3]) { "voltage" -> " (فولت)"; "lambda" -> " (لامدا)"; else -> " (تيار)" }
            return "حساس أكسجين صف ${m.groupValues[1]} حساس ${m.groupValues[2]}$kind"
        }
        return all.firstOrNull { it.label == english }?.labelAr ?: english
    }

    private val O2_LABEL = Regex("""O2 bank (\d) sensor (\d) (voltage|lambda|current)""")

    /** Non-PID live labels: the app's own readings, short tile names and reading-group headings. */
    private val EXTRA_LABELS_AR = mapOf(
        "Boost" to "البوست", "Boost (est.)" to "البوست (تقديري)", "Battery" to "البطارية",
        "Engine speed" to "سرعة المحرك", "Fuel" to "البنزين", "Manifold" to "المانيفولد",
        "Airflow" to "تدفق الهواء", "Timing" to "تقديم الإشعال", "Load" to "الحمل",
        "Trouble codes" to "أكواد الأعطال", "Last drive" to "آخر مشوار",
        "Engine" to "المحرك", "Fuel and mixture" to "البنزين والخليط", "Air and boost" to "الهواء والبوست",
        "Exhaust" to "العادم", "Electrical" to "الكهرباء", "Driving" to "القيادة",
        "Diagnostics" to "التشخيص", "Other" to "أخرى", "Air" to "الهواء",
        "Gearbox temp" to "حرارة الفتيس", "Transmission temp" to "حرارة الفتيس",
        "Transmission fluid temperature" to "حرارة زيت الفتيس",
        "Torque converter fluid temperature" to "حرارة زيت محول العزم",
        "Torque converter lock-up duty" to "تشغيل قفل محول العزم",
        "Torque converter turbine speed" to "سرعة توربين محول العزم",
        "CVT ratio" to "نسبة CVT", "CVT primary pulley speed" to "سرعة بكرة CVT الأساسية",
        "CVT secondary pulley speed" to "سرعة بكرة CVT الثانوية",
        "12-volt battery" to "بطارية 12 فولت", "12-volt battery charge" to "شحن بطارية 12 فولت",
        "12-volt battery temperature" to "حرارة بطارية 12 فولت",
        "Airflow (engine computer)" to "تدفق الهواء (كمبيوتر المحرك)",
        "All-wheel-drive clutch duty" to "تشغيل كلتش الدفع الرباعي",
        "Alternator duty" to "تشغيل الدينامو", "Battery capacity" to "سعة البطارية",
        "Battery charge (state of charge)" to "شحن البطارية", "Battery health" to "صحة البطارية",
        "Battery temperature" to "حرارة البطارية", "Battery voltage" to "فولت البطارية",
        "Cam timing advance, left bank" to "تقديم الكامة، الصف الأيسر",
        "Cam timing advance, right bank" to "تقديم الكامة، الصف الأيمن",
        "Engine oil temperature" to "حرارة زيت المحرك", "Fuel in the tank" to "البنزين في التنك",
        "Fuel pump duty" to "تشغيل طلمبة البنزين", "Gear engaged" to "الغيار الحالي",
        "Knock correction" to "تصحيح الطرق", "Odometer" to "عداد الكيلومترات",
        "Oil life remaining" to "عمر الزيت المتبقي", "Radiator fan duty" to "تشغيل مروحة الردياتير",
        "Range shown" to "المدى المعروض", "Turbo wastegate" to "ويستجيت التيربو",
        "Turbo wastegate duty" to "تشغيل ويستجيت التيربو",
        "Misfire (roughness), cylinder 1" to "اختلال الاحتراق، أسطوانة 1",
        "Misfire (roughness), cylinder 2" to "اختلال الاحتراق، أسطوانة 2",
        "Misfire (roughness), cylinder 3" to "اختلال الاحتراق، أسطوانة 3",
        "Misfire (roughness), cylinder 4" to "اختلال الاحتراق، أسطوانة 4",
        "Coolant (sensor)" to "سائل التبريد (حساس)", "Intake air (sensor)" to "هواء السحب (حساس)",
        "MAF airflow (sensor)" to "تدفق الهواء MAF (حساس)", "Speed" to "السرعة",
        // Freeze-frame fuel-trim names (parenthesised, unlike the PID labels).
        "Short-term fuel trim (bank 1)" to "تصحيح البنزين الفوري (صف 1)",
        "Long-term fuel trim (bank 1)" to "تصحيح البنزين طويل المدى (صف 1)",
        "Short-term fuel trim (bank 2)" to "تصحيح البنزين الفوري (صف 2)",
        "Long-term fuel trim (bank 2)" to "تصحيح البنزين طويل المدى (صف 2)",
    )

    /**
     * Oxygen sensor names by position in service 01 (14 to 1B, and 24 to 2B). Most cars list their
     * sensors with PID 13: bank 1 sensors 1 to 4, then bank 2 sensors 1 to 4. A few (large engines
     * with four banks) use PID 1D instead: bank 1 sensors 1 and 2, bank 2 sensors 1 and 2, and so on.
     */
    fun o2Name(index: Int, fourBanks: Boolean): String {
        val (bank, sensor) = if (fourBanks) (index / 2 + 1) to (index % 2 + 1) else (index / 4 + 1) to (index % 4 + 1)
        return "O2 bank $bank sensor $sensor"
    }

    /**
     * Names to use instead of the usual ones for a car whose oxygen sensors are laid out in four
     * banks (it lists PID 1D and not 13). Empty for every other car.
     */
    fun o2Relabels(supported: Set<Int>?): Map<String, String> {
        if (supported == null || 0x1D !in supported || 0x13 in supported) return emptyMap()
        return (0..7).flatMap { i ->
            listOf(
                hex(0x14 + i) to o2Name(i, true) + " voltage",
                hex(0x24 + i) to o2Name(i, true) + " lambda",
                hex(0x34 + i) to o2Name(i, true) + " current",
            )
        }.toMap()
    }

    /**
     * A short plain-English line on what a reading tells you, for the ones that need it: fuel trims
     * and oxygen sensors. Null for the rest.
     */
    fun about(hex: String): String? {
        val n = hex.toIntOrNull(16) ?: return null
        fun t(ar: String, en: String) = AppLanguage.t(ar, en)
        return when (n) {
            0x06, 0x08 -> t("اللي كمبيوتر المحرك بيزوّده (+) أو بينقّصه (−) دلوقتي عشان يظبط الخليط. في حدود ±10% طبيعي.",
                "What the engine computer is adding (+) or taking away (−) right now to keep the mixture right. Within about ±10% is normal.")
            0x07, 0x09 -> t("التصحيح المتعلَّم مع الوقت؛ في حدود ±10% طبيعي. أعلى بكتير: هواء زيادة (تسريب) أو إمداد بنزين ضعيف. أقل بكتير: بنزين زيادة.",
                "The correction learnt over time; within about ±10% is normal. Well above: extra air (a leak) or weak fuel supply. Well below: too much fuel.")
            in 0x14..0x1B -> if ((n - 0x14) % 4 == 0)
                t("وهو سخن، المفروض يتنقّل بين حوالي 0.1 فولت (خليط فقير) و0.9 فولت (غني) كذا مرة في الثانية. البطيء أو الثابت يستاهل فحص.",
                    "When warm, it should flick between about 0.1 V (lean) and 0.9 V (rich) several times a second. A slow or stuck one is worth checking.")
            else
                t("بعد المحفز (علبة البيئة)، المفروض يفضل ثابت تقريبًا. لو بيتنقّل زي الحساس الأول، المحفز ممكن يكون تعبان.",
                    "After the catalytic converter, it should stay fairly steady. If it flicks like the first sensor, the converter may be tired.")
            in 0x24..0x2B -> t("1.00 هو الخليط المثالي: أقل من 1 غني (بنزين زيادة)، وأعلى من 1 فقير (هواء زيادة). الديزل، وبعض محركات البنزين في السير الثابت، بيشتغلوا فقير قصدًا.",
                "1.00 is the ideal mixture: below 1 is rich (extra fuel), above 1 lean (extra air). Diesels, and some petrol engines cruising, run lean on purpose.")
            in 0x34..0x3B -> t("التيار اللي الحساس بيضخّه عشان يقرأ الخليط: حوالي 0 مللي أمبير عند الخليط المثالي، سالب لما يكون غني، وموجب لما يكون فقير.",
                "The current the sensor pumps to read the mixture: about 0 mA at the ideal mixture, negative when rich, positive when lean.")
            0x43 -> t("كمية الهواء اللي المحرك بياخدها بالنسبة لحجمه. ممكن تعدّي 100% في محرك تربو.",
                "How much air the engine takes in for its size. It can go past 100 % on a turbo engine.")
            0x44 -> t("الخليط اللي كمبيوتر المحرك بيستهدفه: 1.00 هو الخليط المثالي، أقل من 1 غني، وأعلى من 1 فقير.",
                "The mixture the engine computer is aiming for: 1.00 is the ideal mixture, below 1 rich, above 1 lean.")
            0x45 -> t("بوابة الهواء مقاسة من وضع راحتها لما تسيب الدواسة، فـ 0% يعني مقفولة.",
                "The throttle measured from where it rests when released, so 0 % is closed.")
            0x47, 0x48 -> t("حساس تاني على نفس بوابة الهواء، كمبيوتر المحرك بيقارنه بالأول.",
                "Another sensor on the same throttle, which the engine computer checks against the first.")
            0x49, 0x4A, 0x4B -> t("حساس تاني على نفس دواسة البنزين، كمبيوتر المحرك بيقارنه بالباقيين.",
                "Another sensor on the same accelerator pedal, which the engine computer checks against the others.")
            0x5A -> t("دواسة البنزين مقاسة من وضع راحتها، فـ 0% يعني مش مدوسة.",
                "The accelerator pedal measured from where it rests when released, so 0 % is not pressed.")
            0xA4 -> t("نسبة الترس اللي الفتيس عليه، زي ما السيارة بتبلّغ: أعلى في التروس الواطية، وأقل في العالية.",
                "The ratio of the gear the gearbox is in, as the car reports it: higher in low gears, lower in high gears.")
            0xA6 -> t("المسافة اللي السيارة مشيتها، زي ما كمبيوتر المحرك مخزّنها. كمبيوتر متغيّر ممكن يبيّن رقم مختلف عن التابلوه.",
                "The distance the car has covered, as the engine computer stores it. A replaced computer may show a different figure from the dashboard.")
            else -> null
        }
    }

    private fun hex(n: Int) = String.format(Locale.US, "%02X", n)

    /** Fuel trim and EGR error: 0 is 128, each step 100/128 %. */
    private fun trim(a: Int): Double = a * 100.0 / 128.0 - 100.0

    private fun catalyst(b: IntArray): Double = (b[0] * 256 + b[1]) / 10.0 - 40.0

    /**
     * Exhaust gas temperature: A says which of the bank's four sensors are fitted, then two bytes
     * per sensor. The first fitted sensor (the one nearest the engine) is used; NaN if none is.
     */
    private fun egt(b: IntArray): Double {
        val i = (0..3).firstOrNull { b[0] and (1 shl it) != 0 } ?: return Double.NaN
        return (b[1 + 2 * i] * 256 + b[2 + 2 * i]) / 10.0 - 40.0
    }
}

/** Fuel system status (service 01 PID 03) and fuel type (PID 51), in words. */
object FuelInfo {

    /** The fuel system status, from the first fuel system's code (byte A), in the freeze frame's words. */
    fun status(code: Int): String? = if (code == 0) AppLanguage.t("المحرك مطفي", "Engine off") else FreezeFrame.fuelSystem(intArrayOf(code))

    private val TYPES = listOf(
        null, "Petrol", "Methanol", "Ethanol", "Diesel", "LPG", "CNG", "Propane", "Electric",
        "Bi-fuel, running on petrol", "Bi-fuel, running on methanol", "Bi-fuel, running on ethanol",
        "Bi-fuel, running on LPG", "Bi-fuel, running on CNG", "Bi-fuel, running on propane",
        "Bi-fuel, running on electricity", "Bi-fuel, running on electricity and engine",
        "Hybrid petrol", "Hybrid ethanol", "Hybrid diesel", "Hybrid electric",
        "Hybrid, running on electricity and engine", "Hybrid, regenerating", "Bi-fuel, running on diesel",
    )
    private val TYPES_AR = listOf(
        null, "بنزين", "ميثانول", "إيثانول", "ديزل", "غاز مسال LPG", "غاز طبيعي CNG", "بروبان", "كهرباء",
        "وقود مزدوج، شغال بالبنزين", "وقود مزدوج، شغال بالميثانول", "وقود مزدوج، شغال بالإيثانول",
        "وقود مزدوج، شغال بالغاز المسال", "وقود مزدوج، شغال بالغاز الطبيعي", "وقود مزدوج، شغال بالبروبان",
        "وقود مزدوج، شغال بالكهرباء", "وقود مزدوج، شغال بالكهرباء والمحرك",
        "هايبرد بنزين", "هايبرد إيثانول", "هايبرد ديزل", "هايبرد كهرباء",
        "هايبرد، شغال بالكهرباء والمحرك", "هايبرد، بيسترجع طاقة", "وقود مزدوج، شغال بالديزل",
    )

    /** The fuel type, or null for "not available" (0) and codes the standard doesn't define here. */
    fun type(code: Int): String? = (if (AppLanguage.isArabic()) TYPES_AR else TYPES).getOrNull(code)

    /** Whether fuel trims mean much right now: only in closed loop does the engine computer adjust them from the sensors. */
    fun trimsActive(code: Int): Boolean = code == 2 || code == 16
}
