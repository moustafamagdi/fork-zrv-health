package com.obdreader.app.obd

import kotlin.math.abs

/** Pure logic for ZR-V Health telemetry: cold/warm tagging + CVT candidate scoring. No Android, no I/O. */
object ZrvTelemetryLogic {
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
        if (v < -20 || v > 160) { score -= 0.5; reasons += "خارج نطاق حرارة زيت معقول" }
        when (coldStart) {
            true -> {
                val ref = ambientC ?: coolantC
                if (ref != null) {
                    val d = abs(v - ref)
                    score += when { d <= 5 -> 0.4; d <= 12 -> 0.2; d <= 25 -> 0.0; else -> -0.35 }
                    reasons += "باردة: الفرق عن المرجع ${"%.0f".format(d)}°"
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
                    reasons += "ساخنة: مقارنة بحرارة المية ${"%.0f".format(coolantC)}°"
                }
            }
            null -> reasons += "حالة البرودة غير معروفة"
        }
        CandidateScore(name, v, score.coerceIn(0.0, 1.0), reasons.joinToString(" · "))
    }.sortedByDescending { it.score }

    /** CVT candidates from DID 2301 data bytes (after 622301 header): OBDb byte23, app byte26, both -40. */
    fun cvtCandidates(data: IntArray): Map<String, Double> = buildMap {
        if (data.size > 23) put("cvt_obdb_b23", (data[23] - 40).toDouble())
        if (data.size > 26) put("cvt_app_b26", (data[26] - 40).toDouble())
        if (data.size > 22) put("cvt_sensor_raw_b22", data[22].toDouble())
    }
}
