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
        speedKmh: Double? = null,
    ): Result {
        val active = when {
            coolantC != null && coolantC >= AlertRules.COOLANT_HOT -> AlertRules.Kind.COOLANT_HOT
            oilC != null && oilC >= AlertRules.OIL_HOT -> AlertRules.Kind.OIL_HOT
            else -> warning
        }
        if (active != null) return when (active) {
            AlertRules.Kind.COOLANT_HOT -> Result(State.WARNING, "حرارة سائل التبريد مرتفعة", "High coolant temperature")
            AlertRules.Kind.OIL_HOT -> Result(State.WARNING, "حرارة زيت المحرك مرتفعة", "High engine oil temperature")
            AlertRules.Kind.NOT_CHARGING -> Result(State.WARNING, "جهد البطارية منخفض لفترة أثناء التشغيل", "Sustained low system voltage while running")
            AlertRules.Kind.BATTERY_LOW -> Result(State.WARNING, "جهد البطارية منخفض", "Low battery voltage")
            AlertRules.Kind.OVERCHARGING -> Result(State.WARNING, "جهد الشحن مرتفع لفترة", "Sustained high charging voltage")
            else -> Result(State.WARNING, "راجع تنبيه السيارة", "Check the active vehicle alert")
        }
        if (rpm == null || !rpm.isFinite()) return Result(State.UNKNOWN, "في انتظار قراءة المحرك", "Waiting for engine data")
        if (rpm in 0.0..100.0) return Result(State.ENGINE_OFF, "المحرك متوقف", "Engine stopped")
        if (rpm <= 500.0) return Result(State.UNKNOWN, "في انتظار قراءة مستقرة للمحرك", "Waiting for stable engine data")
        // Instant trims, equivalence ratio and voltage are not warm-up gates. They vary with
        // load and control mode; sustained faults are evaluated separately via Alerts/DTCs.
        if (coolantC == null || !coolantC.isFinite()) return Result(State.UNKNOWN, "قراءة التبريد غير متاحة", "Coolant reading unavailable")
        if (cvtC == null || !cvtC.isFinite()) return Result(State.UNKNOWN, "قراءة الفتيس غير متاحة", "CVT reading unavailable")
        if (coolantC >= 75.0 && cvtC >= 45.0)
            return Result(State.FULLY_WARM, "حرارة التبريد والفتيس ضمن النطاق الدافئ (تقديري)", "Coolant and CVT in warm range (est.)")
        if (speedKmh != null && speedKmh in 0.0..1.0 && coolantC < 75.0 && (rpm > 1250.0 || rpmStable == false && rpm > 1100.0))
            return Result(State.READY_GENTLE, "المحرك بارد وسرعة الخمول مرتفعة؛ تحرك بهدوء عندما يكون ذلك آمناً", "Cold fast idle; drive gently when safe")
        return Result(State.READY_GENTLE, "المحرك أو الفتيس لسه بيسخن", "Engine or CVT still warming up")
    }
}
