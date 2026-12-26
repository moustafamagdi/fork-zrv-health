package com.obdreader.app.obd

/**
 * Decides when to warn the driver: engine running hot, the battery not charging (or charging
 * too hard), and a new trouble code appearing during the drive.
 *
 * Each warning needs the problem to last a few seconds, so one odd reading doesn't set it off,
 * and it only goes off again after things have properly recovered (hysteresis), so a reading
 * hovering at the limit doesn't nag.
 */
class AlertRules {

    enum class Kind { COOLANT_HOT, OIL_HOT, NOT_CHARGING, BATTERY_LOW, OVERCHARGING, NEW_CODE, FUEL_RESERVE, SIGNAL_GAP }

    data class Alert(val kind: Kind, val title: String, val text: String, val code: String? = null)

    private class Watch(val holdMs: Long) {
        var since: Long? = null
        var fired = false
        private var lastSample: Long? = null
        fun missing() { since = null; lastSample = null }
        /** True the moment the problem has lasted [holdMs]. */
        fun check(now: Long, bad: Boolean, recovered: Boolean): Boolean {
            val previous = lastSample
            if (previous != null && now <= previous) return false
            if (previous != null && now - previous > 15_000) since = null
            lastSample = now
            if (fired) { if (recovered) { fired = false; since = null }; return false }
            if (!bad) { since = null; return false }
            val start = since ?: now.also { since = it }
            if (now - start >= holdMs) { fired = true; return true }
            return false
        }
    }

    private val coolant = Watch(5_000)
    private val oil = Watch(5_000)
    private val notCharging = Watch(60_000)
    private val low = Watch(20_000)
    private val high = Watch(10_000)
    private var knownCodes: Set<String>? = null

    // Keep the dashboard warning visible through the notification recovery band.
    val activeWarning: Kind?
        get() = when {
            coolant.fired -> Kind.COOLANT_HOT
            oil.fired -> Kind.OIL_HOT
            high.fired -> Kind.OVERCHARGING
            notCharging.fired -> Kind.NOT_CHARGING
            low.fired -> Kind.BATTERY_LOW
            else -> null
        }

    fun reset() {
        listOf(coolant, oil, notCharging, low, high).forEach { it.missing(); it.fired = false }
        knownCodes = null
    }

    /** Checks the latest readings at [nowMs]. Values the car doesn't report are null. */
    fun readings(nowMs: Long, rpm: Double?, coolantC: Double?, oilC: Double?, volts: Double?,
        rpmSample: Long? = nowMs, coolantSample: Long? = nowMs, oilSample: Long? = nowMs,
        voltageSample: Long? = nowMs,
    ): List<Alert> {
        val out = mutableListOf<Alert>()
        if (coolantC == null || coolantSample == null || nowMs - coolantSample !in 0..15_000L) coolant.missing()
        if (coolantC != null && coolantSample != null && nowMs - coolantSample in 0..15_000L && coolant.check(coolantSample, coolantC >= COOLANT_HOT, coolantC < COOLANT_HOT - 6)) {
            out += Alert(Kind.COOLANT_HOT, "Engine running hot", "Coolant is at ${Units.temperatureText(coolantC)}. Pull over safely, let the engine idle or switch it off, and check the coolant once it's cool.")
        }
        if (oilC == null || oilSample == null || nowMs - oilSample !in 0..15_000L) oil.missing()
        if (oilC != null && oilSample != null && nowMs - oilSample in 0..15_000L && oil.check(oilSample, oilC >= OIL_HOT, oilC < OIL_HOT - 8)) {
            out += Alert(Kind.OIL_HOT, "Oil running hot", "Oil is at ${Units.temperatureText(oilC)}. Ease off and let it cool down.")
        }
        val running = rpm?.takeIf { it.isFinite() }?.let { it > 500 }
        val stopped = rpm != null && rpm in 0.0..100.0
        // Voltage alone cannot establish alternator current. A smart system may rest near
        // battery voltage while driving. Warn only on sustained materially low voltage.
        val electricalSample = if (rpmSample != null && voltageSample != null)
            minOf(rpmSample, voltageSample) else null
        if (volts == null || volts !in 8.0..16.0 || electricalSample == null || nowMs - electricalSample !in 0..15_000L || running == null) {
            notCharging.missing(); low.missing(); high.missing()
        } else {
            if (notCharging.check(electricalSample, running && volts < NOT_CHARGING,
                    stopped || volts >= 12.2)) {
                out += Alert(Kind.NOT_CHARGING,
                    com.obdreader.app.session.AppLanguage.t("جهد البطارية منخفض أثناء التشغيل", "Low system voltage while running"),
                    com.obdreader.app.session.AppLanguage.t(
                        "الجهد مستمر عند ${fmt(volts)} فولت. افحص نظام الشحن، ولا تتجاهل لمبة البطارية في تابلوه السيارة.",
                        "Voltage remains at ${fmt(volts)} V. Have the charging system checked; do not ignore the vehicle's battery warning light."))
            }
            if (low.check(electricalSample, stopped && volts < BATTERY_LOW, running || volts >= BATTERY_LOW + 0.4)) {
                out += Alert(Kind.BATTERY_LOW,
                    com.obdreader.app.session.AppLanguage.t("جهد البطارية منخفض", "Battery voltage low"),
                    com.obdreader.app.session.AppLanguage.t(
                        "الجهد ${fmt(volts)} فولت والمحرك متوقف. افحص البطارية قبل الاعتماد عليها.",
                        "Only ${fmt(volts)} V with the engine stopped. Have the battery checked."))
            }
            if (high.check(electricalSample, running && volts > OVERCHARGING, stopped || volts < OVERCHARGING - 0.4)) {
                out += Alert(Kind.OVERCHARGING,
                    com.obdreader.app.session.AppLanguage.t("جهد الشحن مرتفع", "High charging voltage"),
                    com.obdreader.app.session.AppLanguage.t(
                        "الجهد مستمر عند ${fmt(volts)} فولت. افحص نظام الشحن.",
                        "Voltage remains at ${fmt(volts)} V. Have the charging system checked."))
            }
        }
        return out
    }

    /**
     * Checks the car's trouble codes. The first check of a drive is what the car already had;
     * after that, each code not seen before is a new alert. [describe] gives a code's title.
     */
    fun codes(codes: Collection<String>, describe: (String) -> String): List<Alert> {
        val known = knownCodes
        knownCodes = (known ?: emptySet()) + codes
        if (known == null) return emptyList()
        return codes.filter { it !in known }.distinct().map { Alert(Kind.NEW_CODE, "New trouble code $it", "${describe(it)}. Tap to see what it means and how soon to get it checked.", code = it) }
    }

    private fun fmt(v: Double) = String.format(java.util.Locale.US, "%.1f", v)

    companion object {
        const val COOLANT_HOT = 110.0
        const val OIL_HOT = 130.0
        // Provisional app screening threshold, not a Honda diagnostic specification.
        const val NOT_CHARGING = 11.8
        const val BATTERY_LOW = 11.8
        const val OVERCHARGING = 15.2
        const val IMPLAUSIBLE_VOLTS = 15.5
    }
}
