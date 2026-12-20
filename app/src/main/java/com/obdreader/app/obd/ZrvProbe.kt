package com.obdreader.app.obd

import com.obdreader.app.session.AppLanguage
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
        val nameEn: String,
        val target: Int?,
        val request: String,
        /** What a good answer should look like, shown before/after the run. */
        val expectAr: String,
        val expectEn: String,
        /**
         * Minimum data bytes (after the reply header) the decoder needs for a full decode;
         * 0 = raw capture only, length unknown. A shorter reply is labelled truncated
         * (الرد اتقطع) instead of a generic shorter-than-expected note — see classify().
         */
        val minDataBytes: Int = 0,
        /** Confirmed NO DATA on this car (2026-12-18 run): one attempt only, never retried. */
        val knownNoResponse: Boolean = false,
        /** Decoded candidate value(s) from the data bytes after the reply header, or null if too short. */
        val decode: (IntArray) -> String?,
    ) {
        val name: String get() = AppLanguage.t(nameAr, nameEn)
        val expect: String get() = AppLanguage.t(expectAr, expectEn)
        /** The reply header the data follows: "222660" -> "622660", "06A2" -> "46A2". */
        val replyHeader: String
            get() = String.format(Locale.US, "%02X", request.substring(0, 2).toInt(16) + 0x40) + request.substring(2)

        /** "18DA10F1" style request address, or null for the functional address. */
        val requestAddress: String? get() = target?.let { String.format(Locale.US, "18DA%02XF1", it) }
        val replyAddress: String? get() = target?.let { String.format(Locale.US, "18DAF1%02X", it) }
    }

    enum class Status(val labelAr: String, val labelEn: String) {
        OK("ردّت", "Answered"),
        NO_DATA("لا رد (NO DATA)", "No reply (NO DATA)"),
        NEGATIVE("رفض من الوحدة", "Refused by module"),
        TIMEOUT("مهلة انتهت", "Timed out"),
        BUFFER_FULL("الـadapter امتلأ (BUFFER FULL)", "Adapter buffer full (BUFFER FULL)"),
        ADAPTER_REFUSED("الـadapter رفض الأمر", "Adapter refused the command"),
        MALFORMED("رد غير مفهوم", "Unrecognised reply"),
        SKIPPED("اتخطّت", "Skipped"),
        RUNNING("جارٍ الفحص…", "Running…"),
        PENDING("لسه", "Pending");
        val label: String get() = AppLanguage.t(labelAr, labelEn)
    }

    private fun t(ar: String, en: String) = AppLanguage.t(ar, en)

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
    private fun rawOnly(b: IntArray): String = t("رد وصل (${b.size} بايت خام — لسه مش مفكوك، محفوظ للمقارنة)", "Reply received (${b.size} raw bytes — not decoded yet, kept for comparison)")

    val PROBES: List<Probe> = listOf(
        Probe("odo_ecm", "العداد من كمبيوتر الموتور", "Odometer from engine computer", 0x10, "222660",
            "لازم يساوي عداد التابلوه بالكيلومتر بالضبط", "Must exactly match the dash odometer in km", minDataBytes = 43) { b ->
            // 2026-12-18: u16 at d19 read 28,340 then 28,378, but the dash shows
            // over 31,000 km — NOT the odometer; an unknown counter. No changing
            // 31-32k value exists in the received bytes, so the odometer bytes
            // are in the truncated tail (needs the full 43-byte reply).
            val cand = u(b, 19, 2)
            val km = u(b, 40, 3) ?: return@Probe cand?.let {
                t("عداد مجهول من الجزء اللي وصل (d19): ${fmt(it.toDouble(), 0)} — مش عداد الكيلومترات (التابلوه فوق 31,000)، وقيمة العداد الحقيقية في ذيل الرد المقطوع","Unknown counter from the part received (d19): ${fmt(it.toDouble(), 0)} — not the odometer (dash is over 31,000 km); the real odometer value is in the truncated tail")
            }
            val runS = u(b, 43, 2)
            t("${fmt(km.toDouble(), 0)} كم","${fmt(km.toDouble(), 0)} km") + (runS?.let { t(" · زمن تشغيل الموتور المسجل: $it ثانية"," · recorded engine run time: $it s") } ?: "")
        },
        Probe("odo_cluster", "العداد من لوحة العدادات (متقدم — لا رد على العربية دي)", "Odometer from instrument cluster (advanced — no reply on this car)", 0x60, "227022",
            "لا رد مؤكد على العربية دي 2026-12-18 — محاولة واحدة بس من غير إعادة", "Confirmed no reply on this car 2026-12-18 — one attempt only, no retry", minDataBytes = 6, knownNoResponse = true) { b ->
            u(b, 3, 3)?.let { t("${fmt(it.toDouble(), 0)} (وحدة العداد — قارن بالتابلوه)","${fmt(it.toDouble(), 0)} (odometer units — compare with the dash)") }
        },
        Probe("fuel_level", "مستوى البنزين باللتر (متقدم — لا رد على العربية دي)", "Fuel level in litres (advanced — no reply on this car)", 0x60, "227029",
            "لا رد مؤكد على العربية دي 2026-12-18 — محاولة واحدة بس من غير إعادة", "Confirmed no reply on this car 2026-12-18 — one attempt only, no retry", minDataBytes = 11, knownNoResponse = true) { b ->
            val raw = u(b, 9, 2) ?: return@Probe null
            val litres = raw / 100.0
            t("${fmt(litres, 1)} لتر","${fmt(litres, 1)} L") + if (litres > 57.5) t(" — أكبر من سعة التنك، يبقى الفك مش مضبوط"," — larger than tank capacity, decoding is off") else ""
        },
        Probe("cvt_temp", "حرارة زيت الـCVT", "CVT fluid temperature", 0x1E, "222301",
            "وهي باردة قريبة من حرارة الجو، وتطلع أبطأ من حرارة المية", "Near ambient when cold, rising slower than coolant", minDataBytes = 27) { b ->
            // OBDb places the temperature at response byte 26 (data byte 23) but notes it was
            // placed by position/range, not confirmed; UltraGauge publishes the same DID with a
            // different byte position, and this app's existing Honda reading uses data byte 26.
            // Show every candidate plus the sensor-voltage byte (response byte 25 = data 22,
            // which falls as temperature rises) so the raw reply settles the offset.
            // Naming is unified everywhere (probe + telemetry): r = response byte
            // (incl. 62xxxx header), d = data byte after header, r = d + 3.
            // Confirmed 2026-12-18: r29/d26 gave 33 C at coolant 51 C and 71 C at
            // coolant 88 C (score 1); r26/d23 gave -40 C both times (rejected).
            val primary = u(b, 26, 1)?.minus(40)
            val rejected = u(b, 23, 1)?.minus(40)
            val sensor = u(b, 22, 1)
            val shaft = u(b, 6, 2)
            if (primary == null && rejected == null) return@Probe null
            listOfNotNull(
                primary?.let { t("حرارة CVT (مؤكدة r29/d26): $it °C","CVT temperature (confirmed r29/d26): $it °C") },
                rejected?.let { t("مرشح مرفوض (r26/d23): $it °C — ثقة منخفضة","Rejected candidate (r26/d23): $it °C — low confidence") },
                sensor?.let { t("بايت حساس الحرارة الخام (r25/d22): $it (بيقل كل ما الحرارة تعلى)","Raw temperature sensor byte (r25/d22): $it (falls as temperature rises)") },
                shaft?.let { t("سرعة عمود الدخول: ${fmt(it.toDouble(), 0)} rpm","Input shaft speed: ${fmt(it.toDouble(), 0)} rpm") },
            ).joinToString(" · ")
        },
        Probe("misfire", "عدادات الـmisfire (سلندر 1-4)", "Misfire counters (cylinders 1-4)", 0x10, "222663",
            "المفروض صفر على موتور سليم", "Should be zero on a healthy engine", minDataBytes = 39) { b ->
            val counts = (0..3).map { u(b, 31 + it * 2, 2) ?: return@Probe null }
            counts.mapIndexed { i, c -> t("سلندر ${i + 1}: $c","Cylinder ${i + 1}: $c") }.joinToString(" · ")
        },
        Probe("knock", "Knock control", "Knock control", 0x10, "222662",
            "قيمة حوالين 0.5 اتسجلت على ZR-V 2025", "A value around 0.5 was recorded on a 2025 ZR-V", minDataBytes = 11) { b ->
            // 2026-12-18 raw: data[7]=0 decoded 0.000; data[10]=0x3F gives 0.494,
            // matching the recorded ~0.5 — candidate offset, still unconfirmed.
            u(b, 10, 1)?.let { t("مرشح (d10): ${fmt(it * 2.0 / 255.0, 3)} — غير مؤكد","Candidate (d10): ${fmt(it * 2.0 / 255.0, 3)} — unconfirmed") }
        },
        Probe("outside_temp", "حرارة الجو الخارجية (متقدم — لا رد على العربية دي)", "Outside air temperature (advanced — no reply on this car)", 0x60, "227028",
            "لا رد مؤكد على العربية دي 2026-12-18 — محاولة واحدة بس من غير إعادة", "Confirmed no reply on this car 2026-12-18 — one attempt only, no retry", knownNoResponse = true) { b -> rawOnly(b) },
        Probe("range", "المدى المتوقع (متقدم — لا رد على العربية دي)", "Estimated range (advanced — no reply on this car)", 0x60, "22702A",
            "لا رد مؤكد على العربية دي 2026-12-18 — محاولة واحدة بس من غير إعادة", "Confirmed no reply on this car 2026-12-18 — one attempt only, no retry", knownNoResponse = true) { b -> rawOnly(b) },
        Probe("ac_clutch", "كلتش التكييف", "A/C clutch", 0x10, "222610",
            "الرد الخام يتغير مع زرار التكييف", "Raw reply changes with the A/C button") { b -> rawOnly(b) },
        Probe("brake_pressure", "ضغط الفرامل", "Brake pressure", 0x28, "224005",
            "وانت واقف ومن غير فرامل المفروض قريب من صفر (الرد خام)", "Stationary with no brake, should be near zero (raw reply)") { b -> rawOnly(b) },
        Probe("battery_block", "حساس البطارية (فولت)", "Battery sensor (voltage)", 0x10, "222681",
            "قريب من فولت PID 42 ناقص حوالي 0.1 فولت (مكان البايت غير مؤكد)", "Near PID 42 voltage minus about 0.1 V (byte position unconfirmed)", minDataBytes = 8) { b ->
            // 2026-12-18 raw: u16 at data[6]=0x3870 -> 14.45 V vs PID42 14.34 V
            // (the expected ~0.1 V difference); old data[3] offset decoded 0.00.
            u(b, 6, 2)?.let { t("${fmt(it / 1000.0, 2)} فولت (مرشح d6، غير مؤكد)","${fmt(it / 1000.0, 2)} V (candidate d6, unconfirmed)") }
        },
        Probe("di_fuel_pressure", "ضغط بنزين الحقن المباشر", "Direct-injection fuel pressure", 0x10, "22268E",
            "اتسجل على Civic من 2.5 لـ18 ميجا باسكال، غير مجرب على ZR-V", "Recorded on Civic from 2.5 to 18 MPa, untested on ZR-V", minDataBytes = 7) { b ->
            // 2026-12-18 raw gave 0 and 573,470 kPa — both implausible at idle
            // (expected roughly 2,500-18,000 kPa). Show candidates only inside a
            // plausible window; otherwise raw-only with uncertainty, never a
            // confident wrong number.
            val cands = listOf(3, 5, 6, 7, 8).mapNotNull { off ->
                u(b, off, 2)?.let { off to it * 10.0 }
            }.filter { it.second in 500.0..25000.0 }
            if (cands.isEmpty()) t("رد وصل بس مفيش مرشح ضغط معقول في الجزء اللي وصل — الخام محفوظ للمقارنة","Reply received but no plausible pressure candidate in the part received — raw kept for comparison")
            else cands.joinToString(" · ") { t("مرشح d${it.first}: ${fmt(it.second, 0)} kPa (غير مؤكد)","Candidate d${it.first}: ${fmt(it.second, 0)} kPa (unconfirmed)") }
        },
        // Standard service 06 misfire monitors, functional address — no header change needed.
        Probe("mode06_a2", "Misfire سلندر 1 (خدمة 06)", "Misfire cylinder 1 (service 06)", null, "06A2", "المفروض صفر/صغير", "Should be zero/small", minDataBytes = 7) { b -> mode06(b) },
        Probe("mode06_a3", "Misfire سلندر 2 (خدمة 06)", "Misfire cylinder 2 (service 06)", null, "06A3", "المفروض صفر/صغير", "Should be zero/small", minDataBytes = 7) { b -> mode06(b) },
        Probe("mode06_a4", "Misfire سلندر 3 (خدمة 06)", "Misfire cylinder 3 (service 06)", null, "06A4", "المفروض صفر/صغير", "Should be zero/small", minDataBytes = 7) { b -> mode06(b) },
        Probe("mode06_a5", "Misfire سلندر 4 (خدمة 06)", "Misfire cylinder 4 (service 06)", null, "06A5", "المفروض صفر/صغير", "Should be zero/small", minDataBytes = 7) { b -> mode06(b) },
        // Recorded unsupported on the 2025 petrol ZR-V; one cheap confirmation each.
        Probe("oil_temp_absent", "حرارة الزيت (متوقع غير مدعومة)", "Oil temperature (expected unsupported)", 0x10, "222666",
            "البحث بيقول غير مدعومة على ZR-V البنزين — الرفض هنا نتيجة متوقعة", "Research says unsupported on petrol ZR-V — refusal here is expected", minDataBytes = 12) { b ->
            listOfNotNull(u(b, 8, 1)?.minus(40)?.let { t("مرشح أ: $it °C","Candidate A: $it °C") }, u(b, 11, 1)?.minus(40)?.let { t("مرشح ب: $it °C","Candidate B: $it °C") })
                .joinToString(" · ").ifEmpty { null }
        },
        Probe("maint_absent", "بيانات الصيانة Maintenance Minder (متقدم — لا رد على العربية دي)", "Maintenance Minder data (advanced — no reply on this car)", 0x60, "227060",
            "لا رد مؤكد على العربية دي 2026-12-18 — محاولة واحدة بس من غير إعادة", "Confirmed no reply on this car 2026-12-18 — one attempt only, no retry", knownNoResponse = true) { b -> rawOnly(b) },
    )

    private fun mode06(b: IntArray): String {
        // CAN service-06 layout after "46<mid>": records of TID, UASID, value u16,
        // min u16, max u16 (8 bytes), with the MID repeated before later records.
        // 2026-12-18 raw 46A2 0B24 0000 0000 FFFF A2 0C24 0000 0000 FFFF decodes
        // to TID 0B value 0 and TID 0C value 0 (healthy), not the old misaligned
        // 9216 values. Anything that does not fit this shape stays raw-only.
        if (b.size < 8) return rawOnly(b)
        val parts = mutableListOf<String>()
        var i = 0
        while (i < b.size) {
            if (i > 0 && b[i] in 0xA2..0xA5) i++ // repeated MID before next record
            if (i + 8 > b.size) return rawOnly(b)
            val tid = b[i]; val uasid = b[i + 1]
            val value = u(b, i + 2, 2); val min = u(b, i + 4, 2); val max = u(b, i + 6, 2)
            parts += String.format(Locale.US, t("TID %02X (UASID %02X): قيمة %d (حدود %d–%d)","TID %02X (UASID %02X): value %d (limits %d–%d)"), tid, uasid, value, min, max)
            i += 8
        }
        return parts.joinToString(" · ").ifEmpty { rawOnly(b) }
    }

    /**
     * The AT commands that point the adapter at [target] (29-bit Honda addressing):
     * priority byte, header, receive filter, and ISO-TP flow control to the module.
     */
    fun setupCommands(target: Int, attempt: Int = 1): List<String> = listOf(
        "ATCP 18",
        String.format(Locale.US, "ATSH DA%02XF1", target),
        String.format(Locale.US, "ATCRA 18DAF1%02X", target),
        String.format(Locale.US, "ATFCSH 18DA%02XF1", target),
        // Flow-control pacing: BS=1 frame per block, STmin=10 ms (0x0A). The user's
        // generic ELM327 v2.1 clone truncated every long ECM/TCM reply in the
        // 2026-12-18 20:55 in-car run at exactly frames 0-4 (34 bytes incl. the
        // 62xxxx header = 31 data bytes) with the old ATFCSD 300000 (BS=0 unlimited,
        // STmin=0) — short of the odometer km at data bytes 40-42 and the misfire
        // counts at data bytes 31-38. Pacing the module one frame at a time gives
        // the clone time to hand each frame over instead of dropping the tail.
        // Alternate pacing per attempt for long replies: BS=1/ST=10ms, then
        // BS=2/ST=10ms, then BS=1/ST=50ms. ATAT0+ATST FF stop adaptive timing
        // ending the reply early (clone truncated at frames 0-4 in both runs).
        "ATAT0",
        "ATST FF",
        when (attempt) { 2 -> "ATFCSD 30020A"; 3 -> "ATFCSD 300132"; else -> "ATFCSD 30010A" },
        "ATFCSM 1",
    )

    /** Puts the adapter back to ordinary live-data addressing ([defaultHeader] for the car's protocol). */
    fun restoreCommands(defaultHeader: String?): List<String> =
        listOfNotNull("ATFCSM 0", "ATAT1", "ATST 32", "ATCRA", defaultHeader?.let { "ATSH $it" })

    /** Negative-response codes that mean stop everything (security/session related). */
    val SECURITY_NRCS = setOf(0x33, 0x35, 0x36, 0x37)

    fun nrcName(nrc: Int): String = when (nrc) {
        0x10 -> t("رفض عام","General refusal")
        0x11 -> t("الخدمة غير مدعومة","Service not supported")
        0x12 -> t("وظيفة فرعية غير مدعومة","Sub-function not supported")
        0x13 -> t("طول/صيغة غير صحيحة","Incorrect length/format")
        0x22 -> t("الظروف مش مناسبة دلوقتي","Conditions not correct right now")
        0x31 -> t("الطلب خارج النطاق (القراءة دي مش موجودة في الوحدة)","Request out of range (this reading does not exist in the module)")
        0x33 -> t("أمان: الوحدة طالبة صلاحية — وقفنا الفحص","Security: module requires access — probe stopped")
        0x35 -> t("أمان: مفتاح غير صحيح — وقفنا الفحص","Security: invalid key — probe stopped")
        0x36 -> t("أمان: محاولات كتير — وقفنا الفحص","Security: too many attempts — probe stopped")
        0x37 -> t("أمان: لازم انتظار — وقفنا الفحص","Security: required delay — probe stopped")
        0x78 -> t("الوحدة لسه بتجهز الرد","Module is still preparing the reply")
        else -> t("رفض بكود غير معروف","Refusal with unknown code")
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
                ElmParser.errorIn(lines)?.let { t("الـadapter قال: $it","Adapter said: $it") } ?: t("مفيش رد ${probe.replyHeader} في اللي وصل","No ${probe.replyHeader} reply in what arrived"))
        val decoded = try { probe.decode(data) } catch (e: Exception) { null }
        if (probe.minDataBytes > 0 && data.size < probe.minDataBytes) {
            // The reply arrived but stops before the bytes the decoder needs: on this
            // adapter that is the multi-frame tail being dropped, not a short answer
            // from the car. Say so plainly, with both byte counts, in row and log.
            val frames = lines.count { it.contains(":") }
            val note = t("الرد اتقطع (ناقص): وصل ${data.size} بايت بيانات في $frames فريم، والفك محتاج ${probe.minDataBytes} بايت على الأقل","Reply truncated: received ${data.size} data bytes in $frames frames, decoding needs at least ${probe.minDataBytes} bytes")
            return Result(probe.id, Status.OK,
                note + (decoded?.let { t(" · اللي اتفك من الجزء اللي وصل: $it"," · decoded from the part received: $it") } ?: ""), raw, 1, note)
        }
        return Result(probe.id, Status.OK, decoded ?: t("رد وصل بس أقصر من المتوقع (${data.size} بايت)","Reply received but shorter than expected (${data.size} bytes)"), raw, 1)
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

    /** Known-no-response probes (cluster ECU on this car) get exactly one attempt. */
    fun worthRetry(probe: Probe, result: Result): Boolean =
        !probe.knownNoResponse && (worthRetry(result) ||
            (probe.minDataBytes >= 39 && (result.detail?.contains("اتقطع") == true || result.detail?.contains("truncated") == true)))

    /** The full shareable log: context, every probe with raw hex, and the OBDb credit. */
    fun logText(contextAr: String, results: List<Result>, atMs: Long): String {
        val when_ = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(atMs))
        val sb = StringBuilder()
        sb.appendLine(t("ZR-V Health — فحص Honda PIDs (تجريبي) — $when_","ZR-V Health — Honda PID probe (experimental) — $when_"))
        sb.appendLine(contextAr)
        sb.appendLine(t("كل الطلبات قراءة فقط (خدمة 22/06). القيم المفكوكة مرشحة لحد ما تتقارن بالتابلوه.","All requests are read-only (service 22/06). Decoded values are candidates until compared with the dash."))
        for (probe in PROBES) {
            val r = results.firstOrNull { it.probeId == probe.id } ?: continue
            sb.appendLine()
            sb.appendLine("• ${probe.name} [${probe.requestAddress ?: "functional"} ${probe.request}] — ${r.status.label}" +
                if (r.attempts > 1) t(" (محاولات: ${r.attempts})"," (attempts: ${r.attempts})") else "")
            r.decoded?.let { sb.appendLine(t("  القيمة: $it","  Value: $it")) }
            r.detail?.let { sb.appendLine(t("  ملاحظة: $it","  Note: $it")) }
            sb.appendLine(t("  المتوقع: ${probe.expect}","  Expected: ${probe.expect}"))
            sb.appendLine(t("  الخام: ${r.raw.ifEmpty { "(لا رد)" }}","  Raw: ${r.raw.ifEmpty { "(no reply)" }}"))
        }
        sb.appendLine()
        sb.appendLine("Vehicle data from the OBDb (obdb.clutch.engineering), licensed CC BY-SA 4.0.")
        return sb.toString()
    }
}
