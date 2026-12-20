package com.obdreader.app.obd

import com.obdreader.app.session.AppLanguage
import kotlin.math.abs

/** Pure logic for ZR-V Health telemetry: cold/warm tagging + CVT candidate scoring. No Android, no I/O. */
object ZrvTelemetryLogic {
    // New event types require review. Never infer permission from a non-empty payload.
    private val diagnostics = setOf(
        "live", "probe", "dtc_read", "cleared_check", "car_scan", "readiness",
        "self_tests", "module_dtcs", "address_scan", "address_scan_ms",
        "enhanced_readings", "battery_check", "android_auto",
    )

    fun permitted(kind: String, sharing: Boolean, ownership: Boolean): Boolean =
        sharing && (kind in diagnostics || (ownership && (kind == "trip" || kind == "user_data")))

    /** Cold start: coolant near ambient (within 8°C) or below 35°C when ambient unknown. */
    fun isColdStart(coolantC: Double?, ambientC: Double?): Boolean? {
        if (coolantC == null) return null
        if (ambientC != null) return coolantC <= ambientC + 8.0
        return coolantC < 35.0
    }

    data class CandidateScore(val name: String, val valueC: Double, val score: Double, val reasonAr: String)

    /**
     * Score CVT-temperature candidate bytes. Cold: true CVT temp ≈ ambient/coolant.
     * Warm: CVT temp rises slower than coolant, typically below coolant once warm.
     * Score 0..1, higher = more plausible.
     */
    fun scoreCvtCandidates(
        candidates: Map<String, Double>,
        coolantC: Double?,
        ambientC: Double?,
        coldStart: Boolean?,
    ): List<CandidateScore> = candidates.map { (name, v) ->
        var score = 0.5
        val reasons = mutableListOf<String>()
        // Prior from the 2026-12-18 in-car run: r29/d26 = 33 C at coolant 51 C
        // (plausible), r26/d23 = -40 C (impossible). Start from that evidence.
        when (name) {
            CVT_PRIMARY -> { score += 0.25; reasons += AppLanguage.t("المرشح الأساسي من تجربة 2026-12-18","Primary candidate from the 2026-12-18 test") }
            CVT_REJECTED -> { score -= 0.35; reasons += AppLanguage.t("مرشح مرفوض من تجربة 2026-12-18","Rejected candidate from the 2026-12-18 test") }
        }
        if (v < -20 || v > 160) { score -= 0.5; reasons += AppLanguage.t("خارج نطاق حرارة زيت معقول","Outside a plausible oil-temperature range") }
        when (coldStart) {
            true -> {
                val ref = ambientC ?: coolantC
                if (ref != null) {
                    val d = abs(v - ref)
                    score += when { d <= 5 -> 0.4; d <= 12 -> 0.2; d <= 25 -> 0.0; else -> -0.35 }
                    reasons += AppLanguage.t("باردة: الفرق عن المرجع ${"%.0f".format(d)}°","Cold: difference from reference ${"%.0f".format(d)}°")
                }
            }
            false -> {
                if (coolantC != null) {
                    score += when {
                        v in 40.0..110.0 && v <= coolantC + 5 -> 0.3
                        v > coolantC + 25 -> -0.3
                        v < 20 -> -0.25
                        else -> 0.05
                    }
                    reasons += AppLanguage.t("ساخنة: مقارنة بحرارة المية ${"%.0f".format(coolantC)}°","Warm: compared with coolant ${"%.0f".format(coolantC)}°")
                }
            }
            null -> reasons += AppLanguage.t("حالة البرودة غير معروفة","Cold state unknown")
        }
        CandidateScore(name, v, score.coerceIn(0.0, 1.0), reasons.joinToString(" · "))
    }.sortedByDescending { it.score }

    // Unified candidate naming (probe + telemetry): r = response byte incl.
    // 62xxxx header, d = data byte after header, r = d + 3. Names stay <=16
    // chars: the telemetry Worker rejects longer pid strings, which silently
    // dropped every readings batch in 2.8.0 (sessions arrived, readings = 0).
    const val CVT_PRIMARY = "cvt_r29_d26"
    const val CVT_REJECTED = "cvt_r26_d23"
    const val CVT_SENSOR = "cvt_sens_r25"

    /** CVT candidates from DID 2301 data bytes (after 622301 header), both -40. */
    fun cvtCandidates(data: IntArray): Map<String, Double> = buildMap {
        if (data.size > 26) put(CVT_PRIMARY, (data[26] - 40).toDouble())
        if (data.size > 23) put(CVT_REJECTED, (data[23] - 40).toDouble())
        if (data.size > 22) put(CVT_SENSOR, data[22].toDouble())
    }

    /** Worker contract: pid strings must be 1..16 chars or the batch is rejected. */
    fun telemetryPidValid(pid: String): Boolean = pid.isNotEmpty() && pid.length <= 16
}
