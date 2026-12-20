package com.obdreader.app.obd

/** Descriptive warm-up status. Existing active warnings take precedence. */
object ReadyToDrive {
    enum class State { UNKNOWN, WARNING, ENGINE_OFF, WAIT, READY_GENTLE, FULLY_WARM, CAUTION }

    data class Result(val state: State, val reasonAr: String, val reasonEn: String)

    fun evaluate(
        rpm: Double?,
        coolantC: Double?,
        cvtC: Double?,
        voltage: Double?,
        shortTrimPct: Double? = null,
        longTrimPct: Double? = null,
        lambda: Double? = null,
        rpmStable: Boolean? = null,
        oilC: Double? = null,
        warning: AlertRules.Kind? = null,
    ): Result {
        val active = when {
            coolantC != null && coolantC >= AlertRules.COOLANT_HOT -> AlertRules.Kind.COOLANT_HOT
            oilC != null && oilC >= AlertRules.OIL_HOT -> AlertRules.Kind.OIL_HOT
            else -> warning
        }
        if (active != null) return when (active) {
            AlertRules.Kind.COOLANT_HOT -> Result(State.WARNING, "حرارة سائل التبريد مرتفعة", "High coolant temperature")
            AlertRules.Kind.OIL_HOT -> Result(State.WARNING, "حرارة زيت المحرك مرتفعة", "High engine oil temperature")
            else -> Result(State.WARNING, "راجع تنبيه السيارة", "Check the active vehicle alert")
        }
        if (rpm == null || !rpm.isFinite()) return Result(State.UNKNOWN, "في انتظار قراءة المحرك", "Waiting for engine data")
        if (rpm < 300.0) return Result(State.ENGINE_OFF, "المحرك متوقف", "Engine stopped")
        if (voltage != null && (voltage < AlertRules.NOT_CHARGING || voltage > AlertRules.OVERCHARGING))
            return Result(State.CAUTION, "جهد الشحن خارج النطاق", "Charging voltage outside expected range")
        if (listOfNotNull(shortTrimPct, longTrimPct).any { kotlin.math.abs(it) > 20.0 } ||
            (lambda != null && lambda !in 0.85..1.15))
            return Result(State.CAUTION, "خليط الوقود خارج النطاق", "Fuel mixture outside expected range")
        if (coolantC == null || !coolantC.isFinite()) return Result(State.UNKNOWN, "قراءة التبريد غير متاحة", "Coolant reading unavailable")
        if (cvtC == null || !cvtC.isFinite()) return Result(State.UNKNOWN, "قراءة الفتيس غير متاحة", "CVT reading unavailable")
        if (coolantC >= 75.0 && cvtC >= 45.0)
            return Result(State.FULLY_WARM, "المحرك والفتيس دافئين", "Engine and CVT warmed up")
        if (rpm > 1250.0 || rpmStable == false && rpm > 1100.0)
            return Result(State.WAIT, "سرعة دوران المحرك مرتفعة أثناء التسخين", "Elevated RPM during warm-up")
        return Result(State.READY_GENTLE, "المحرك أو الفتيس لسه بيسخن", "Engine or CVT still warming up")
    }
}
