package com.obdreader.app.obd

import java.util.Locale

/**
 * ZR-V Health experimental Honda enhanced-PID probe (تجريبي).
 *
 * One parked-car, read-only pass over the Honda manufacturer readings that research
 * (HONDA_PIDS_RESEARCH.md, from the OBDb Honda-ZR-V signal set) recorded on a 2025 ZR-V
 * or same-platform petrol Hondas, to learn which ones this car + this adapter actually
 * answer. Every request is a service-22 read (or standard service 06); nothing writes,
 * no security access, no session control. Results are raw-first: the decoded value is a
 * candidate until cross-checked against the dash, and the raw hex is always kept.
 *
 * Byte offsets in the research are into the reassembled response including the
 * "62 <DID>" header; the decoders here receive the data after that header, so every
 * offset below is the research offset minus 3.
 *
 * Vehicle data definitions from the OBDb (obdb.clutch.engineering), licensed CC BY-SA 4.0.
 */
object ZrvProbe {

    /** One probe: [target] is the Honda module byte (0x10 ECM, 0x1E TCM, 0x60 cluster, 0x28 VSA), null = functional OBD2 address. */
    data class Probe(
        val id: String,
        val nameAr: String,
        val target: Int?,
        val request: String,
        /** What a good answer should look like, shown before/after the run. */
        val expectAr: String,
        /** Decoded candidate value(s) from the data bytes after the reply header, or null if too short. */
        val decode: (IntArray) -> String?,
    ) {
        /** The reply header the data follows: "222660" -> "622660", "06A2" -> "46A2". */
        val replyHeader: String
            get() = String.format(Locale.US, "%02X", request.substring(0, 2).toInt(16) + 0x40) + request.substring(2)

        /** "18DA10F1" style request address, or null for the functional address. */
        val requestAddress: String? get() = target?.let { String.format(Locale.US, "18DA%02XF1", it) }
        val replyAddress: String? get() = target?.let { String.format(Locale.US, "18DAF1%02X", it) }
    }

    enum class Status(val labelAr: String) {
        OK("ردّت"),
        NO_DATA("لا رد (NO DATA)"),
        NEGATIVE("رفض من الوحدة"),
        TIMEOUT("مهلة انتهت"),
        BUFFER_FULL("الـadapter امتلأ (BUFFER FULL)"),
        ADAPTER_REFUSED("الـadapter رفض الأمر"),
        MALFORMED("رد غير مفهوم"),
        SKIPPED("اتخطّت"),
        RUNNING("جارٍ الفحص…"),
        PENDING("لسه"),
    }

    data class Result(
        val probeId: String,
        val status: Status,
        val decoded: String?,
        val raw: String,
        val attempts: Int,
        val detail: String? = null,
    )

    private fun u(b: IntArray, i: Int, n: Int): Long? {
        if (i < 0 || i + n > b.size) return null
        var v = 0L
        for (k in 0 until n) v = (v shl 8) or (b[i + k].toLong() and 0xFF)
        return v
    }

    private fun fmt(v: Double, digits: Int): String = String.format(Locale.US, "%,.${digits}f", v)

    /** A reply we only capture raw for now (layout not yet decoded in research). */
    private fun rawOnly(b: IntArray): String = "رد وصل (${b.size} بايت خام — لسه مش مفكوك، محفوظ للمقارنة)"

    val PROBES: List<Probe> = listOf(
        Probe("odo_ecm", "العداد من كمبيوتر الموتور", 0x10, "222660",
            "لازم يساوي عداد التابلوه بالكيلومتر بالضبط") { b ->
            val km = u(b, 40, 3) ?: return@Probe null
            val runS = u(b, 43, 2)
            "${fmt(km.toDouble(), 0)} كم" + (runS?.let { " · زمن تشغيل الموتور المسجل: $it ثانية" } ?: "")
        },
        Probe("odo_cluster", "العداد من لوحة العدادات", 0x60, "227022",
            "قارنه بالتابلوه: المفروض كيلومتر في نسخة السعودية") { b ->
            u(b, 3, 3)?.let { "${fmt(it.toDouble(), 0)} (وحدة العداد — قارن بالتابلوه)" }
        },
        Probe("fuel_level", "مستوى البنزين باللتر", 0x60, "227029",
            "من 0 لحوالي 57 لتر، ويطابق مؤشر البنزين") { b ->
            val raw = u(b, 9, 2) ?: return@Probe null
            val litres = raw / 100.0
            "${fmt(litres, 1)} لتر" + if (litres > 57.5) " — أكبر من سعة التنك، يبقى الفك مش مضبوط" else ""
        },
        Probe("cvt_temp", "حرارة زيت الـCVT", 0x1E, "222301",
            "وهي باردة قريبة من حرارة الجو، وتطلع أبطأ من حرارة المية") { b ->
            // OBDb places the temperature at response byte 26 (data byte 23) but notes it was
            // placed by position/range, not confirmed; UltraGauge publishes the same DID with a
            // different byte position, and this app's existing Honda reading uses data byte 26.
            // Show every candidate plus the sensor-voltage byte (response byte 25 = data 22,
            // which falls as temperature rises) so the raw reply settles the offset.
            val obdb = u(b, 23, 1)?.minus(40)
            val app = u(b, 26, 1)?.minus(40)
            val sensor = u(b, 22, 1)
            val shaft = u(b, 6, 2)
            if (obdb == null && app == null) return@Probe null
            listOfNotNull(
                obdb?.let { "مرشح OBDb (بايت 26): $it °C" },
                app?.let { "مرشح تاني (بايت 29): $it °C" },
                sensor?.let { "بايت حساس الحرارة الخام: $it (بيقل كل ما الحرارة تعلى)" },
                shaft?.let { "سرعة عمود الدخول: ${fmt(it.toDouble(), 0)} rpm" },
            ).joinToString(" · ")
        },
        Probe("misfire", "عدادات الـmisfire (سلندر 1-4)", 0x10, "222663",
            "المفروض صفر على موتور سليم") { b ->
            val counts = (0..3).map { u(b, 31 + it * 2, 2) ?: return@Probe null }
            counts.mapIndexed { i, c -> "سلندر ${i + 1}: $c" }.joinToString(" · ")
        },
        Probe("knock", "Knock control", 0x10, "222662",
            "قيمة حوالين 0.5 اتسجلت على ZR-V 2025") { b ->
            u(b, 7, 1)?.let { fmt(it * 2.0 / 255.0, 3) }
        },
        Probe("outside_temp", "حرارة الجو الخارجية", 0x60, "227028",
            "تقارن بحرارة الجو في التابلوه (الرد خام لحد ما يتفك)") { b -> rawOnly(b) },
        Probe("range", "المدى المتوقع", 0x60, "22702A",
            "يقارن بالمدى في التابلوه (الرد خام لحد ما يتفك)") { b -> rawOnly(b) },
        Probe("ac_clutch", "كلتش التكييف", 0x10, "222610",
            "الرد الخام يتغير مع زرار التكييف") { b -> rawOnly(b) },
        Probe("brake_pressure", "ضغط الفرامل", 0x28, "224005",
            "وانت واقف ومن غير فرامل المفروض قريب من صفر (الرد خام)") { b -> rawOnly(b) },
        Probe("battery_block", "حساس البطارية (فولت)", 0x10, "222681",
            "قريب من فولت PID 42 ناقص حوالي 0.1 فولت (مكان البايت غير مؤكد)") { b ->
            u(b, 3, 2)?.let { "${fmt(it / 1000.0, 2)} فولت (مرشح، غير مؤكد)" }
        },
        Probe("di_fuel_pressure", "ضغط بنزين الحقن المباشر", 0x10, "22268E",
            "اتسجل على Civic من 2.5 لـ18 ميجا باسكال، غير مجرب على ZR-V") { b ->
            val a = u(b, 3, 2); val c = u(b, 5, 2)
            if (a == null && c == null) return@Probe null
            listOfNotNull(
                a?.let { "مرشح أ: ${fmt(it * 10.0, 0)} kPa" },
                c?.let { "مرشح ب: ${fmt(it * 10.0, 0)} kPa" },
            ).joinToString(" · ")
        },
        // Standard service 06 misfire monitors, functional address — no header change needed.
        Probe("mode06_a2", "Misfire سلندر 1 (خدمة 06)", null, "06A2", "المفروض صفر/صغير") { b -> mode06(b) },
        Probe("mode06_a3", "Misfire سلندر 2 (خدمة 06)", null, "06A3", "المفروض صفر/صغير") { b -> mode06(b) },
        Probe("mode06_a4", "Misfire سلندر 3 (خدمة 06)", null, "06A4", "المفروض صفر/صغير") { b -> mode06(b) },
        Probe("mode06_a5", "Misfire سلندر 4 (خدمة 06)", null, "06A5", "المفروض صفر/صغير") { b -> mode06(b) },
        // Recorded unsupported on the 2025 petrol ZR-V; one cheap confirmation each.
        Probe("oil_temp_absent", "حرارة الزيت (متوقع غير مدعومة)", 0x10, "222666",
            "البحث بيقول غير مدعومة على ZR-V البنزين — الرفض هنا نتيجة متوقعة") { b ->
            listOfNotNull(u(b, 8, 1)?.minus(40)?.let { "مرشح أ: $it °C" }, u(b, 11, 1)?.minus(40)?.let { "مرشح ب: $it °C" })
                .joinToString(" · ").ifEmpty { null }
        },
        Probe("maint_absent", "بيانات الصيانة Maintenance Minder (متوقع غير مدعومة)", 0x60, "227060",
            "البحث بيقول غير مدعومة على ZR-V البنزين — الرفض هنا نتيجة متوقعة") { b -> rawOnly(b) },
    )

    private fun mode06(b: IntArray): String {
        // Data after "46A2": records of TID, value u16, min u16, max u16 (CAN layout).
        if (b.size < 7) return rawOnly(b)
        val parts = mutableListOf<String>()
        var i = 0
        while (i + 7 <= b.size) {
            val tid = b[i]; val value = u(b, i + 1, 2); val min = u(b, i + 3, 2); val max = u(b, i + 5, 2)
            parts += String.format(Locale.US, "TID %02X: قيمة %d (حدود %d–%d)", tid, value, min, max)
            i += 7
        }
        return parts.joinToString(" · ").ifEmpty { rawOnly(b) }
    }

    /**
     * The AT commands that point the adapter at [target] (29-bit Honda addressing):
     * priority byte, header, receive filter, and ISO-TP flow control to the module.
     */
    fun setupCommands(target: Int): List<String> = listOf(
        "ATCP 18",
        String.format(Locale.US, "ATSH DA%02XF1", target),
        String.format(Locale.US, "ATCRA 18DAF1%02X", target),
        String.format(Locale.US, "ATFCSH 18DA%02XF1", target),
        "ATFCSD 300000",
        "ATFCSM 1",
    )

    /** Puts the adapter back to ordinary live-data addressing ([defaultHeader] for the car's protocol). */
    fun restoreCommands(defaultHeader: String?): List<String> =
        listOfNotNull("ATFCSM 0", "ATCRA", defaultHeader?.let { "ATSH $it" })

    /** Negative-response codes that mean stop everything (security/session related). */
    val SECURITY_NRCS = setOf(0x33, 0x35, 0x36, 0x37)

    fun nrcName(nrc: Int): String = when (nrc) {
        0x10 -> "رفض عام"
        0x11 -> "الخدمة غير مدعومة"
        0x12 -> "وظيفة فرعية غير مدعومة"
        0x13 -> "طول/صيغة غير صحيحة"
        0x22 -> "الظروف مش مناسبة دلوقتي"
        0x31 -> "الطلب خارج النطاق (القراءة دي مش موجودة في الوحدة)"
        0x33 -> "أمان: الوحدة طالبة صلاحية — وقفنا الفحص"
        0x35 -> "أمان: مفتاح غير صحيح — وقفنا الفحص"
        0x36 -> "أمان: محاولات كتير — وقفنا الفحص"
        0x37 -> "أمان: لازم انتظار — وقفنا الفحص"
        0x78 -> "الوحدة لسه بتجهز الرد"
        else -> "رفض بكود غير معروف"
    }

    /**
     * Classifies one probe attempt from the adapter's reply [lines] (already cleaned).
     * An empty list is how a timeout surfaces from the client sequence.
     */
    fun classify(probe: Probe, lines: List<String>): Result {
        val raw = lines.joinToString(" | ")
        if (lines.isEmpty()) return Result(probe.id, Status.TIMEOUT, null, raw, 1)
        val upper = lines.map { it.uppercase(Locale.US) }
        if (upper.any { it.contains("BUFFER FULL") }) return Result(probe.id, Status.BUFFER_FULL, null, raw, 1)
        if (upper.any { it.trim() == "?" }) return Result(probe.id, Status.ADAPTER_REFUSED, null, raw, 1)
        // Negative response: 7F <service> <NRC>, possibly after a length/frame prefix.
        val nrc = negativeResponse(probe, lines)
        if (nrc != null) {
            return Result(probe.id, Status.NEGATIVE, null, raw, 1,
                String.format(Locale.US, "7F %s %02X — %s", probe.request.substring(0, 2), nrc, nrcName(nrc)))
        }
        if (upper.any { it.contains("NO DATA") }) return Result(probe.id, Status.NO_DATA, null, raw, 1)
        val data = ElmParser.extractData(lines, probe.replyHeader)
            ?: return Result(probe.id, Status.MALFORMED, null, raw, 1,
                ElmParser.errorIn(lines)?.let { "الـadapter قال: $it" } ?: "مفيش رد ${probe.replyHeader} في اللي وصل")
        val decoded = try { probe.decode(data) } catch (e: Exception) { null }
        return Result(probe.id, Status.OK, decoded ?: "رد وصل بس أقصر من المتوقع (${data.size} بايت)", raw, 1)
    }

    /** The NRC from a "7F <service> <nrc>" reply, or null. Tolerates frame/length prefixes. */
    fun negativeResponse(probe: Probe, lines: List<String>): Int? {
        val service = probe.request.substring(0, 2).uppercase(Locale.US)
        for (line in lines) {
            val hex = line.replace(" ", "").uppercase(Locale.US).removePrefix("0:")
            var idx = hex.indexOf("7F$service")
            while (idx >= 0 && idx % 2 != 0) idx = hex.indexOf("7F$service", idx + 1)
            if (idx >= 0 && idx + 6 <= hex.length) {
                return hex.substring(idx + 4, idx + 6).toIntOrNull(16)
            }
        }
        return null
    }

    fun isSecurityRefusal(result: Result): Boolean =
        result.status == Status.NEGATIVE && result.detail?.let { d ->
            SECURITY_NRCS.any { d.contains(String.format(Locale.US, " %02X ", it)) }
        } == true

    /** Only timeouts and NO DATA are worth one more try; refusals and data are answers. */
    fun worthRetry(result: Result): Boolean =
        result.status == Status.TIMEOUT || result.status == Status.NO_DATA

    /** The full shareable log: context, every probe with raw hex, and the OBDb credit. */
    fun logText(contextAr: String, results: List<Result>, atMs: Long): String {
        val when_ = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(atMs))
        val sb = StringBuilder()
        sb.appendLine("ZR-V Health — فحص Honda PIDs (تجريبي) — $when_")
        sb.appendLine(contextAr)
        sb.appendLine("كل الطلبات قراءة فقط (خدمة 22/06). القيم المفكوكة مرشحة لحد ما تتقارن بالتابلوه.")
        for (probe in PROBES) {
            val r = results.firstOrNull { it.probeId == probe.id } ?: continue
            sb.appendLine()
            sb.appendLine("• ${probe.nameAr} [${probe.requestAddress ?: "functional"} ${probe.request}] — ${r.status.labelAr}" +
                if (r.attempts > 1) " (محاولات: ${r.attempts})" else "")
            r.decoded?.let { sb.appendLine("  القيمة: $it") }
            r.detail?.let { sb.appendLine("  ملاحظة: $it") }
            sb.appendLine("  المتوقع: ${probe.expectAr}")
            sb.appendLine("  الخام: ${r.raw.ifEmpty { "(لا رد)" }}")
        }
        sb.appendLine()
        sb.appendLine("Vehicle data from the OBDb (obdb.clutch.engineering), licensed CC BY-SA 4.0.")
        return sb.toString()
    }
}
