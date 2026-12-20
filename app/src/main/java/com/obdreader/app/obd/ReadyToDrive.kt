package com.obdreader.app.obd

/**
 * "Ready to drive" guidance from live readings. Modern engines do not need a long
 * idle warm-up: once fast idle settles and coolant is rising, moving gently warms
 * the engine and CVT faster and more evenly than sitting still. High load should
 * wait until coolant is around 70 °C and the CVT is warming up.
 */
object ReadyToDrive {
    enum class State { ENGINE_OFF, WAIT, READY_GENTLE, FULLY_WARM, CAUTION }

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
    ): Result {
        if (rpm == null || rpm < 300.0) return Result(
            State.ENGINE_OFF,
            "شغّل المحرك ووصّل الأدابتر عشان أقولك إمتى تتحرك.",
            "Start the engine and connect the adapter and I'll tell you when to move.",
        )
        // Charging / mixture problems first: moving is fine, but the driver should know.
        if (voltage != null && voltage < 12.8) return Result(
            State.CAUTION,
            "فولت الشحن واطي (${fmt(voltage)}V) — اتحرك بهدوء وشيك على البطارية والدينامو.",
            "Charging voltage is low (${fmt(voltage)} V) — drive gently and check battery/alternator.",
        )
        val trim = listOfNotNull(shortTrimPct, longTrimPct).maxByOrNull { kotlin.math.abs(it) }
        if ((trim != null && kotlin.math.abs(trim) > 20.0) ||
            (lambda != null && (lambda < 0.85 || lambda > 1.15))) return Result(
            State.CAUTION,
            "خليط البنزين مش مظبوط دلوقتي — اتحرك بهدوء ولو استمرت شيك على أكواد الأعطال.",
            "Fuel mixture looks off right now — drive gently; if it persists, check trouble codes.",
        )
        val coolant = coolantC
        val fullyWarm = coolant != null && coolant >= 75.0 && (cvtC == null || cvtC >= 45.0)
        if (fullyWarm) return Result(
            State.FULLY_WARM,
            "المحرك سخن${cvtC?.let { " والفتيس ${fmt0(it)}°" } ?: ""} — اتحرك عادي.",
            "Engine is warm${cvtC?.let { ", CVT ${fmt0(it)}°C" } ?: ""} — drive normally.",
        )
        // Fast idle still high / not settled: a short wait, not a long warm-up.
        if (rpm > 1250.0 || rpmStable == false && rpm > 1100.0) return Result(
            State.WAIT,
            "استنى لحظة لحد ما الـRPM يهدى من التسخين السريع، وبعدين اتحرك بهدوء.",
            "Wait a moment for fast idle to settle, then move off gently.",
        )
        val warmEnoughForLoad = coolant != null && coolant >= 70.0
        return Result(
            State.READY_GENTLE,
            if (warmEnoughForLoad)
                "اتحرك بهدوء — المية ${fmt0(coolant!!)}° والفتيس لسه بيسخن، بلاش حمل عالي لحد ما يكمل تسخين."
            else
                "ابدأ اتحرك بهدوء — مفيش داعي تستنى تسخين طويل، وبلاش تسارع جامد لحد ما المية توصل حوالي 70°.",
            if (warmEnoughForLoad)
                "Move off gently — coolant ${fmt0(coolant!!)}°C, CVT still warming; avoid high load until fully warm."
            else
                "Move off gently — no need for a long idle warm-up; avoid hard acceleration until coolant reaches about 70°C.",
        )
    }

    private fun fmt(v: Double) = String.format(java.util.Locale.US, "%.1f", v)
    private fun fmt0(v: Double) = String.format(java.util.Locale.US, "%.0f", v)
}
