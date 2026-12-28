package com.obdreader.app.obd

/**
 * Advisory startup-idle status, not an OEM diagnostic or permission to drive.
 * Temperatures are display information; genuine overheating/electrical alerts retain precedence.
 * One tracker per dashboard session. Only a fresh stationary RPM/speed pair can confirm idle.
 */
class ReadyToDrive {
    enum class State { UNKNOWN, WARNING, ENGINE_OFF, FAST_IDLE, SETTLING, READY, IN_MOTION, RUNNING }
    data class Result(val state: State, val reasonAr: String, val reasonEn: String)

    var initialRpm:Double?=null
        private set
    var firstAt:Long?=null
        private set
    fun stableMs() = lowSince?.let { since ->
        (minOf(lastLowRpmAt ?: since,lastStationarySpeedAt ?: since)-since).coerceIn(0L,SETTLE_MS)
    } ?: 0L

    private var startupSettled = false
    private var driven = false
    private var lowSince: Long? = null
    private var lastLowRpmAt: Long? = null
    private var lastStationarySpeedAt: Long? = null
    private var lowSamples = 0

    private fun clearPending() {
        lowSince = null
        lastLowRpmAt = null
        lastStationarySpeedAt = null
        lowSamples = 0
    }

    private fun reset() {
        firstAt=null
        initialRpm=null
        startupSettled = false
        driven = false
        clearPending()
    }

    fun evaluate(
        connected: Boolean,
        nowMs: Long,
        rpm: Double?,
        rpmAt: Long?,
        speedKmh: Double?,
        speedAt: Long?,
        coolantC: Double? = null,
        oilC: Double? = null,
        warning: AlertRules.Kind? = null,
    ): Result {
        val startup = idleStatus(connected, nowMs, rpm, rpmAt, speedKmh, speedAt)
        if (!connected) return startup
        val active = when {
            coolantC != null && coolantC.isFinite() && coolantC >= AlertRules.COOLANT_HOT -> AlertRules.Kind.COOLANT_HOT
            oilC != null && oilC.isFinite() && oilC >= AlertRules.OIL_HOT -> AlertRules.Kind.OIL_HOT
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
        return startup
    }

    private fun idleStatus(
        connected: Boolean, now: Long, rpm: Double?, rpmAt: Long?, speed: Double?, speedAt: Long?,
    ): Result {
        fun fresh(value: Double?, at: Long?) =
            value != null && value.isFinite() && at != null && now - at in 0L..MAX_AGE_MS
        if (!connected) {
            reset()
            return Result(State.UNKNOWN, "في انتظار الاتصال", "Waiting for connection")
        }
        if (!fresh(rpm, rpmAt) || rpm == null || rpm < 0.0) {
            clearPending()
            return Result(State.UNKNOWN, "في انتظار قراءة المحرك", "Waiting for engine data")
        }
        if (rpm <= 100.0) {
            reset()
            return Result(State.ENGINE_OFF, "المحرك متوقف", "Engine stopped")
        }
        if (rpm <= 500.0) {
            clearPending()
            return Result(State.UNKNOWN, "في انتظار قراءة مستقرة للمحرك", "Waiting for stable engine data")
        }
        // Never infer stationary from missing/stale vehicle speed.
        if (!fresh(speed, speedAt) || speed == null || speed < 0.0) {
            clearPending()
            return Result(State.RUNNING, "المحرك يعمل · قراءة السرعة غير متاحة", "Engine running · Speed unavailable")
        }
        if (speed > 0.0) {
            driven = true
            clearPending()
            return Result(State.IN_MOTION, "السيارة تتحرك", "Vehicle moving")
        }
        // Do not resume startup alerts at a traffic light or after startup idle has already settled.
        if (driven) return Result(State.RUNNING, "المحرك يعمل", "Engine running")
        if (firstAt==null) {
            firstAt=now
            initialRpm=rpm
        }
        if (startupSettled) return ready()
        if (rpm > HIGH_IDLE_RPM) {
            clearPending()
            return Result(State.FAST_IDLE, "سرعة الخمول مرتفعة بعد التشغيل · متابعة RPM", "Elevated startup idle · Monitoring RPM")
        }
        if (rpm > SETTLED_RPM) {
            clearPending()
            return settling()
        }

        // Track the two observations independently. Refreshing only speed must not
        // turn one held RPM into two samples (and vice versa). Anchor the window at
        // the first qualifying observation, not a timestamp that predates it.
        val rpmTime = requireNotNull(rpmAt)
        val speedTime = requireNotNull(speedAt)
        val previousRpm = lastLowRpmAt
        val previousSpeed = lastStationarySpeedAt
        if (previousRpm == null || previousSpeed == null ||
            rpmTime < previousRpm || speedTime < previousSpeed ||
            rpmTime - previousRpm > MAX_AGE_MS || speedTime - previousSpeed > MAX_AGE_MS) {
            lowSince = now
            lowSamples = 1
            lastLowRpmAt = rpmTime
            lastStationarySpeedAt = speedTime
        } else if (rpmTime > previousRpm && speedTime > previousSpeed) {
            lastLowRpmAt = rpmTime
            lastStationarySpeedAt = speedTime
            lowSamples++
            // The second (or later) qualifying pair must contain actual readings
            // from both PIDs spanning the full interval after first observation.
            if (lowSamples >= 2 &&
                minOf(rpmTime, speedTime) - requireNotNull(lowSince) >= SETTLE_MS) {
                startupSettled = true
                return ready()
            }
        }
        return settling()
    }

    private fun ready() = Result(State.READY, "الخمول استقر · جاهزية التحرك (تقديرية)", "Idle settled · Ready to move (estimated)")
    private fun settling() = Result(State.SETTLING, "سرعة الخمول تستقر", "Startup idle settling")

    companion object {
        // Initial estimate from driver observation, not a factory Honda threshold.
        const val SETTLED_RPM = 1000.0
        const val HIGH_IDLE_RPM = 1050.0
        const val SETTLE_MS = 2000L
        const val MAX_AGE_MS = 5000L
    }
}
