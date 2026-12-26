package com.obdreader.app.obd

/**
 * Whether the battery looks like it's charging, estimated from the battery voltage and whether
 * the engine is running. Standard OBD2 has no battery-current reading, so this is an estimate,
 * and it's always labelled as one. The thresholds match [AlertRules], so the status and the
 * battery alerts never disagree.
 *
 * Cars with "smart" charging lower the charging voltage on purpose while cruising (to about
 * battery voltage), which is not proof of a charging fault.
 */
object ChargingStatus {

    enum class State(val shortAr: String, val shortEn: String) {
        CHARGING("بتشحن", "charging"),
        WEAK("جهد قريب من جهد البطارية", "voltage near battery level"),
        NOT_CHARGING("جهد منخفض أثناء التشغيل", "low voltage while running"),
        OVERCHARGING("شحن زايد", "overcharging"),
        ENGINE_OFF("الموتور مطفي", "engine off"),
        ENGINE_OFF_LOW("الموتور مطفي، منخفضة", "engine off, low");
        val short: String get() = if (com.obdreader.app.session.AppLanguage.isArabic()) shortAr else shortEn
    }

    /** Engine speed above which the engine counts as running (the same as the alerts). */
    const val RUNNING_RPM = 500.0
    const val CHARGING_V = 13.2
    const val NOT_CHARGING_V = AlertRules.NOT_CHARGING
    const val OVERCHARGING_V = AlertRules.OVERCHARGING
    /** Resting voltage below which a battery is about half charged or less. */
    const val LOW_RESTING_V = 12.2

    /** The status for one pair of readings, or null without both (no guessing). */
    fun of(volts: Double?, rpm: Double?): State? {
        if (volts == null || volts !in 8.0..16.0 || rpm == null || !rpm.isFinite() || rpm < 0 || rpm in 100.0..500.0) return null
        return if (rpm > RUNNING_RPM) when {
            volts > OVERCHARGING_V -> State.OVERCHARGING
            volts >= CHARGING_V -> State.CHARGING
            volts >= NOT_CHARGING_V -> State.WEAK
            else -> State.NOT_CHARGING
        } else if (volts >= LOW_RESTING_V) State.ENGINE_OFF else State.ENGINE_OFF_LOW
    }

    /** "Battery · charging (est.)", or without "(est.)" where there's little room. */
    fun label(state: State?, roomy: Boolean = true): String {
        val ar = com.obdreader.app.session.AppLanguage.isArabic()
        val base = if (ar) "البطارية" else "Battery"
        if (state == null) return base
        return "$base · ${if (ar) state.shortAr else state.shortEn}" + if (roomy) (if (ar) " (تقديري)" else " (est.)") else ""
    }

    /**
     * Holds the shown status steady: a new status only shows once it has lasted a few seconds,
     * and low running voltage only after 60 seconds, near-battery voltage after 20 seconds, so a
     * moment's dip with the fans or lights coming on doesn't flip it.
     */
    class Watch {
        var shown: State? = null
            private set
        private var candidate: State? = null
        private var since = 0L
        private var previousSample: Long? = null

        fun reset() { shown = null; candidate = null; since = 0L; previousSample = null }

        fun update(nowMs: Long, volts: Double?, rpm: Double?, sampleAt: Long? = nowMs): State? {
            if (volts == null || rpm == null || sampleAt == null || nowMs - sampleAt !in 0..15_000L) { reset(); return null }
            val previous = previousSample
            if (previous != null && sampleAt <= previous) return shown
            if (previous != null && sampleAt - previous > 15_000) reset()
            previousSample = sampleAt
            val now = of(volts, rpm)
            if (now == null) { reset(); return null }
            if (now == shown) { candidate = null; return shown }
            if (now != candidate) { candidate = now; since = sampleAt }
            if (sampleAt - since >= holdMs(now)) { shown = now; candidate = null }
            return shown
        }

        private fun holdMs(s: State) = when (s) {
            State.NOT_CHARGING -> 60_000L
            State.WEAK -> 20_000L
            State.OVERCHARGING -> 10_000L
            else -> 5_000L
        }
    }
}
