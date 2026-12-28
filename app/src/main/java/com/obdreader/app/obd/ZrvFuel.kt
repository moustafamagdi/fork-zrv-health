package com.obdreader.app.obd

import java.util.Locale

/**
 * ZR-V Health v2: estimated fuel use for the petrol ZR-V.
 *
 * The car does not report the standard fuel-rate (5E) or fuel-level (2F) PIDs, so fuel flow is
 * calculated from the MAF sensor (PID 66, shown under the dashboard MAF slot "10") and lambda
 * (PID 24): fuel mass flow = air mass flow / (stoichiometric AFR x lambda). Everything here is an
 * estimate (تقديري) until the user calibrates it against full-tank fill-ups.
 */
object FuelMath {
    /** Stoichiometric air-fuel ratio for petrol, by mass. */
    const val STOICH_AFR = 14.7
    /** Petrol density, kg per litre (typical pump petrol; calibration absorbs the error). */
    const val DENSITY_KG_PER_L = 0.74
    /** Calibration factors outside this range are not believable and get clamped. */
    const val MIN_FACTOR = 0.7
    const val MAX_FACTOR = 1.4

    /**
     * Fuel flow in L/h from MAF [mafGps] (g/s) and [lambda], scaled by the calibration
     * [correction]. Null when MAF is missing/invalid (no estimate is better than a made-up one).
     * A missing or implausible lambda is treated as 1.0; callers flag the lower confidence.
     */
    fun flowLph(mafGps: Double?, lambda: Double?, correction: Double = 1.0): Double? {
        val maf = mafGps?.takeIf { it.isFinite() && it in 0.0..300.0 } ?: return null
        val lam = lambda?.takeIf { it.isFinite() && it in 0.5..1.5 } ?: 1.0
        val fuelGps = maf / (STOICH_AFR * lam)
        return fuelGps * 3600.0 / (DENSITY_KG_PER_L * 1000.0) * correction.coerceIn(MIN_FACTOR, MAX_FACTOR)
    }

    /** Instant consumption in L/100 km; null below 5 km/h, where the number explodes and means nothing. */
    fun instantL100(flowLph: Double?, speedKmh: Double?): Double? {
        val flow = flowLph ?: return null
        val v = speedKmh?.takeIf { it.isFinite() && it >= 5.0 } ?: return null
        return flow / v * 100.0
    }

    fun clampFactor(f: Double): Double = f.coerceIn(MIN_FACTOR, MAX_FACTOR)
}

/** What one trip's fuel/usage tracking added up to. Litres are raw (uncalibrated) estimates. */
data class TripFuel(
    val litresRaw: Double,
    val idleLitresRaw: Double,
    val distanceKm: Double,
    val engineSeconds: Int,
    val idleSeconds: Int,
    val highLoadSeconds: Int,
    val hotSeconds: Int,
    val cvtSeconds: Int = 0,
    val cvtHotSeconds: Int = 0,
    val cvtVeryHotSeconds: Int = 0,
    val coldStart: Boolean,
    /** Share of engine time with no lambda reading (0..1): higher means lower confidence. */
    val lambdaMissingShare: Double,
    /** Share of engine time with no MAF reading (0..1): fuel was not counted then. */
    val mafMissingShare: Double,
) {
    val shortTrip: Boolean get() = distanceKm < 8.0
    fun avgL100(correction: Double): Double? =
        if (distanceKm >= 1.0) litresRaw * FuelMath.clampFactor(correction) / distanceKm * 100.0 else null
}

/**
 * Integrates fuel flow over a trip from the live readings. Call [update] on the same clock as the
 * driving score (every speed reading). Gaps over 2 s (ignition off, lost link) are not counted.
 */
class FuelTripTracker {
    private var lastMs = -1L
    private var lastFlow: Double? = null
    private var lastSpeed: Double? = null
    private var litres = 0.0
    private var idleLitres = 0.0
    var incomplete = false
        private set
    private var lastPairEnd = -1L
    fun coveredUntil(elapsed: Long) = !incomplete && lastPairEnd >= 0 && elapsed-lastPairEnd <= DriveClock.MAX_MS
    fun observeCoverage(elapsed: Long, paired: Boolean) {
        if (elapsed - maxOf(0L,lastPairEnd) > DriveClock.MAX_MS) incomplete = true
        if (paired) lastPairEnd=elapsed
    }
    var pairedMs = 0L
        private set
    fun interruptSamples() { lastMs = -1L; lastFlow = null; lastSpeed = null }
    var pairedKm = 0.0
        private set
    private var distanceKm = 0.0
    private var engineMs = 0L
    private var idleMs = 0L
    private var highLoadMs = 0L
    private var hotMs = 0L
    private var cvtMs = 0L
    private var cvtHotMs = 0L
    private var cvtVeryHotMs = 0L
    private var lambdaMissingMs = 0L
    private var mafMissingMs = 0L
    private var firstCoolant: Double? = null

    fun reset() {
        lastMs = -1; lastFlow = null; lastSpeed = null
        incomplete=false; lastPairEnd=-1L
        litres = 0.0; idleLitres = 0.0; distanceKm = 0.0; pairedKm = 0.0; pairedMs = 0
        engineMs = 0; idleMs = 0; highLoadMs = 0; hotMs = 0; cvtMs = 0; cvtHotMs = 0; cvtVeryHotMs = 0
        lambdaMissingMs = 0; mafMissingMs = 0; firstCoolant = null
    }

    fun update(
        timeMs: Long, mafGps: Double?, lambda: Double?, speedKmh: Double?, rpm: Double?,
        loadPct: Double? = null, boostKpa: Double? = null, coolantC: Double? = null, cvtTempC: Double? = null, limitMs: Long = 2000L,
    ) {
        if (firstCoolant == null && coolantC != null && coolantC.isFinite()) firstCoolant = coolantC
        val running = SampleFreshness.running(rpm)
        val flow = if (running) FuelMath.flowLph(mafGps, lambda) else null
        if (lastMs < 0) { lastMs = timeMs; lastFlow = flow; lastSpeed = speedKmh; return }
        val dt = timeMs - lastMs
        if (dt <= 0) return
        lastMs = timeMs
        if (dt > limitMs) { incomplete = true; lastFlow = flow; lastSpeed = speedKmh; return }
        if (running) {
            engineMs += dt
            if (lambda == null || !lambda.isFinite() || lambda !in 0.5..1.5) lambdaMissingMs += dt
            if (flow == null || lastFlow == null) mafMissingMs += dt
            else {
                val used = (flow + lastFlow!!) / 2.0 * (dt / 3_600_000.0)
                if (speedKmh != null && lastSpeed != null) {
                    pairedMs += dt
                    pairedKm += (speedKmh+lastSpeed!!)/2.0 * (dt/3_600_000.0)
                }
                litres += used
                if (speedKmh != null && speedKmh < 3.0) idleLitres += used
            }
            if (speedKmh != null && speedKmh < 3.0) idleMs += dt
            if ((loadPct ?: 0.0) >= 70.0 || (boostKpa ?: 0.0) >= 130.0) highLoadMs += dt
            if ((coolantC ?: 0.0) >= 100.0) hotMs += dt
            if (cvtTempC != null && cvtTempC.isFinite() && cvtTempC in -40.0..160.0) {
                cvtMs += dt
                if (cvtTempC >= 100.0) cvtHotMs += dt
                if (cvtTempC >= 110.0) cvtVeryHotMs += dt
            }
        }
        if (speedKmh != null && lastSpeed != null) {
            distanceKm += (speedKmh + lastSpeed!!) / 2.0 * (dt / 3_600_000.0)
        }
        lastFlow = flow; lastSpeed = speedKmh
    }

    fun snapshot(): TripFuel = TripFuel(
        litresRaw = litres, idleLitresRaw = idleLitres, distanceKm = distanceKm,
        engineSeconds = (engineMs / 1000).toInt(), idleSeconds = (idleMs / 1000).toInt(),
        highLoadSeconds = (highLoadMs / 1000).toInt(), hotSeconds = (hotMs / 1000).toInt(),
        cvtSeconds = (cvtMs / 1000).toInt(), cvtHotSeconds = (cvtHotMs / 1000).toInt(), cvtVeryHotSeconds = (cvtVeryHotMs / 1000).toInt(),
        coldStart = (firstCoolant ?: 99.0) < 40.0,
        lambdaMissingShare = if (engineMs > 0) lambdaMissingMs.toDouble() / engineMs else 0.0,
        mafMissingShare = if (engineMs > 0) mafMissingMs.toDouble() / engineMs else 0.0,
    )
}

/**
 * One recorded fill-up. [estTotalRaw] is the app's cumulative raw estimated litres at that moment,
 * which is what makes calibration possible: between two full tanks, the litres actually pumped
 * should equal the litres the app estimated in between.
 */
data class FillUp(
    val atMs: Long,
    val litres: Double,
    val odometerKm: Double?,
    val fullTank: Boolean,
    val pricePerLitre: Double?,
    val estTotalRaw: Double,
    /** Litres the app predicted would fill the tank, captured before this fill-up was saved. */
    val predictedLitres: Double? = null,
    /** Cumulative distance paired with valid fuel samples, captured only on new records. */
    val pairedKm: Double? = null,
    /** Persisted gap-generation. Old receipts without it cannot attest uninterrupted V3 tracking. */
    val coverageEpoch: String? = null,
    /** Actual payment if the user entered it; not a computed display value. */
    val paidSar: Double? = null,
    /** "pump" = entered pump litres; "amount" = computed from fuel-only payment. Legacy is null. */
    val litresSource: String? = null,
) {
    fun encode(): String = buildList {
        add("at=$atMs"); add("l=$litres"); odometerKm?.let { add("odo=$it") }
        add("full=${if (fullTank) 1 else 0}"); pricePerLitre?.let { add("price=$it") }; add("est=$estTotalRaw")
        predictedLitres?.let { add("pred=$it") }
        pairedKm?.let { add("paired=$it") }
        coverageEpoch?.let { add("epoch=$it") }
        paidSar?.let { add("paid=$it") }
        litresSource?.let { add("source=$it") }
    }.joinToString(";")

    companion object {
        fun decode(text: String): FillUp? {
            val m = text.split(";").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return try {
                FillUp(
                    m.getValue("at").toLong(), m.getValue("l").toDouble(), m["odo"]?.toDoubleOrNull(),
                    m["full"] == "1", m["price"]?.toDoubleOrNull(), m.getValue("est").toDouble(),
                    m["pred"]?.toDoubleOrNull()?.takeIf { it in 0.0..200.0 },
                    m["paired"]?.toDoubleOrNull()?.takeIf { it in 0.0..1e8 },
                    m["epoch"]?.takeIf { it.matches(Regex("[a-f0-9-]{36}")) },
                    m["paid"]?.toDoubleOrNull()?.takeIf { it in 0.01..99999.0 },
                    m["source"]?.takeIf { it in setOf("pump","amount") },
                ).takeIf { it.litres > 0 && it.litres < 200 }
            } catch (e: Exception) { null }
        }
        fun parse(text: String?): List<FillUp> =
            text.orEmpty().lines().mapNotNull { decode(it) }.sortedBy { it.atMs }
        fun encodeAll(list: List<FillUp>): String = list.sortedBy { it.atMs }.joinToString("\n") { it.encode() }
    }
}

object FuelReceipt {
    /** Input pump litres directly, or actual amount and the station's price per litre.
     * Pump litres are authoritative when explicitly provided. A conflicting amount is retained
     * separately and flagged for review; never replace or fabricate a measured receipt. */
    fun litres(pump: Double?, paid: Double?, unitPrice: Double?): Double? {
        val direct = pump?.takeIf { it.isFinite() && it in 0.01..199.99 }
        if (pump != null && direct == null) return null
        if (direct != null) return direct
        if (paid == null || paid !in 0.01..99999.0 || unitPrice == null || unitPrice !in 0.01..9999.0) return null
        return (paid / unitPrice).takeIf { it in 0.01..199.99 }
    }
    fun inconsistent(pump: Double?, paid: Double?, unitPrice: Double?): Boolean =
        pump != null && paid != null && unitPrice != null && unitPrice > 0 &&
            kotlin.math.abs(pump - paid / unitPrice) > 0.05
}

object FuelCalibration {
    data class Result(val factor: Double, val rawFactor: Double, val actualLitres: Double, val estimatedLitres: Double)
    enum class State { NEED_FULLS, NEED_ACTUAL_ODOMETER, NEED_PUMP_LITRES, INSUFFICIENT_DATA, INCOMPLETE_COVERAGE, OUT_OF_RANGE, ACCEPTED }
    data class Assessment(val state: State, val result: Result? = null, val distanceCoverage: Double? = null)
    // Strict coverage gate, not a claim of measured accuracy. Missing idle fuel is still possible.
    fun assess(fillUps: List<FillUp>, requireEpoch: Boolean = false): Assessment {
        val fulls = fillUps.filter { it.fullTank }.sortedBy { it.atMs }
        if (fulls.size < 2) return Assessment(State.NEED_FULLS)
        val prev = fulls[fulls.size - 2]; val last = fulls.last()
        if ((requireEpoch || prev.coverageEpoch != null || last.coverageEpoch != null) &&
            (prev.coverageEpoch == null || prev.coverageEpoch != last.coverageEpoch))
            return Assessment(State.INCOMPLETE_COVERAGE)
        val startOdo = prev.odometerKm
        val endOdo = last.odometerKm
        val startPaired = prev.pairedKm
        val endPaired = last.pairedKm
        if (startOdo == null || endOdo == null || startPaired == null || endPaired == null ||
            !startOdo.isFinite() || !endOdo.isFinite() || !startPaired.isFinite() || !endPaired.isFinite())
            return Assessment(State.NEED_ACTUAL_ODOMETER)
        val drivenKm = endOdo - startOdo
        val paired = endPaired - startPaired
        val interval = fillUps.filter { it.atMs > prev.atMs && it.atMs <= last.atMs }
        if (requireEpoch && (prev.litresSource != "pump" || interval.any { it.litresSource != "pump" }))
            return Assessment(State.NEED_PUMP_LITRES)
        if (requireEpoch && (interval.any { it.coverageEpoch != prev.coverageEpoch } ||
            startOdo <= 0 || prev.atMs >= last.atMs || prev.litres !in 0.01..FuelLevel.TANK_LITRES ||
            fillUps.filter { it.atMs in prev.atMs..last.atMs }.groupBy { it.atMs }.any { it.value.size>1 }))
            return Assessment(State.INCOMPLETE_COVERAGE)
        val actual = interval.sumOf { it.litres }
        val estimated = last.estTotalRaw - prev.estTotalRaw
        if (drivenKm < 20.0 || !estimated.isFinite() || estimated < 5.0 ||
            !actual.isFinite() || actual <= 0 || interval.any { !it.litres.isFinite() || it.litres <= 0 || it.litres > FuelLevel.TANK_LITRES })
            return Assessment(State.INSUFFICIENT_DATA)
        val coverage = paired / drivenKm
        // Odometer rounding and speed integration can differ slightly, but missing trips must
        // not manifest as a large air/fuel correction.
        if (coverage !in 0.90..1.10) return Assessment(State.INCOMPLETE_COVERAGE, distanceCoverage = coverage)
        val raw = actual / estimated
        if (raw !in 0.7..1.4) return Assessment(State.OUT_OF_RANGE, distanceCoverage = coverage)
        return Assessment(State.ACCEPTED, Result(raw, raw, actual, estimated), coverage)
    }
    data class Evidence(val assessment: Assessment, val intervals: Int, val errors: List<Double>)
    // Walk forward: each prediction uses only preceding accepted intervals.
    fun evidence(rows: List<FillUp>, epoch: String?): Evidence {
        var last = Assessment(State.NEED_FULLS)
        var actual = 0.0
        var raw = 0.0
        var count = 0
        val errors = mutableListOf<Double>()
        val window = mutableListOf<FillUp>()
        val sorted = rows.sortedBy { it.atMs }
        if (sorted.zipWithNext().any { (a,b) -> a.atMs==b.atMs && a.coverageEpoch==epoch && b.coverageEpoch==epoch })
            return Evidence(Assessment(State.INCOMPLETE_COVERAGE),0,emptyList())
        for (row in sorted) {
            if (row.coverageEpoch != epoch || epoch == null) {
                window.clear(); last = Assessment(State.NEED_FULLS)
                actual=0.0; raw=0.0; count=0; errors.clear()
                continue
            }
            window.add(row)
            if (!row.fullTank) continue
            last = assess(window,true)
            val result = last.result
            if (result != null) {
                if (raw>0) errors += (result.estimatedLitres*actual/raw-result.actualLitres)*100/result.actualLitres
                actual += result.actualLitres
                raw += result.estimatedLitres
                count++
                last = last.copy(result=Result(actual/raw,actual/raw,actual,raw))
            }
            window.clear(); window.add(row)
        }
        return Evidence(last,count,errors)
    }
    fun factor(fillUps: List<FillUp>): Result? = assess(fillUps).result
}

object FuelAverages {
    /** V3 range estimates use only covered, non-dropped trips. Legacy estimates are retained
     * for the history display but are never presented as a new calibration baseline. */
    fun recentCoveredL100(trips: List<TripSummary>, correction: Double): Double? =
        recentL100(trips.mapNotNull { trip ->
            trip.takeIf { it.fuelEstimatorVersion == "v3-maf" && (it.fuelCoveragePct ?: 0) >= 90 &&
                it.fuelLitres != null && it.fuelObservedRawLitres?.let { raw -> raw > 0 && raw.isFinite() } == true }
                ?.let { it.copy(fuelLitres = requireNotNull(it.fuelObservedRawLitres) * correction) }
        })

    /** Average L/100 km over the most recent trips with fuel data, up to about [upToKm] of driving. */
    fun recentL100(trips: List<TripSummary>, upToKm: Double = 500.0): Double? {
        var litres = 0.0; var km = 0.0
        for (t in trips.sortedByDescending { it.startedAt }) {
            val l = t.fuelLitres ?: continue
            if (t.distanceKm < 1.0) continue
            litres += l; km += t.distanceKm
            if (km >= upToKm) break
        }
        return if (km >= 20.0) litres / km * 100.0 else null
    }

    fun fmt(value: Double, digits: Int = 1): String = String.format(Locale.US, "%.${digits}f", value)
}

/** Estimated fuel level: car reports no 2F, so anchor at fill-up and subtract integrated use. */
object FuelLevel {
    const val TANK_LITRES = 57.0
    const val BARS = 8
    data class Estimate(val litres: Double, val percent: Double, val rangeKm: Double?)
    fun estimate(baseLitres: Double, anchorEstRaw: Double, estTotalRaw: Double, correction: Double, avgL100: Double?): Estimate {
        val used = maxOf(0.0, estTotalRaw - anchorEstRaw) * FuelMath.clampFactor(correction)
        val litres = (baseLitres - used).coerceIn(0.0, TANK_LITRES)
        val range = avgL100?.takeIf { it > 0 }?.let { litres / it * 100.0 }
        return Estimate(litres, litres / TANK_LITRES * 100.0, range)
    }
    fun litresForBars(bars: Int): Double = bars.coerceIn(0, BARS).toDouble() / BARS * TANK_LITRES
    fun anchorAfterFill(current: Double?, pumped: Double, full: Boolean): Double? =
        if (current == null && !full) null else afterFillUp(current, pumped, full)

    fun afterFillUp(currentLitres: Double?, pumped: Double, fullTank: Boolean): Double =
        if (fullTank) TANK_LITRES else ((currentLitres ?: 0.0) + pumped).coerceIn(0.0, TANK_LITRES)
}


/**
 * Fuel prediction validation: how many litres a full fill should take right now, and how close
 * past predictions were to what the pump actually delivered. Only full-tank fill-ups validate a
 * prediction (a partial fill proves nothing about the level estimate).
 */
object FuelPrediction {
    data class Check(val atMs: Long, val predicted: Double, val actual: Double) {
        /** Signed error %: positive means the pump took more than predicted (app under-estimated use). */
        val errorPct: Double get() = if (actual > 0) (actual - predicted) / actual * 100.0 else 0.0
        val accuracyPct: Double get() = (100.0 - kotlin.math.abs(errorPct)).coerceIn(0.0, 100.0)
    }
    /** Litres needed to fill the 57 L tank from the estimated level. */
    fun litresToFull(levelLitres: Double): Double =
        (FuelLevel.TANK_LITRES - levelLitres).coerceIn(0.0, FuelLevel.TANK_LITRES)
    fun history(fillUps: List<FillUp>): List<Check> = fillUps
        .filter { it.fullTank && it.predictedLitres != null && it.litres > 0 }
        .sortedBy { it.atMs }
        .map { Check(it.atMs, it.predictedLitres!!, it.litres) }
    fun meanAccuracyPct(fillUps: List<FillUp>): Double? =
        history(fillUps).takeIf { it.isNotEmpty() }?.map { it.accuracyPct }?.average()
    /**
     * Consumption correction implied by the latest validated prediction alone: actual/predicted
     * applied on top of [currentFactor]. The standing calibration (FuelCalibration.factor, from
     * estimated litres between full tanks) remains the factor actually applied; this is shown so
     * the prediction error and the calibration can be compared.
     */
    fun impliedFactor(check: Check, currentFactor: Double): Double? =
        if (check.predicted >= 5.0) FuelMath.clampFactor(currentFactor * check.actual / check.predicted) else null
}

/**
 * Fuel reserve: the car's own range display (615 km when the app showed 707 km full-tank)
 * excludes a reserve at the bottom of the tank. Show both ranges — full-tank and usable
 * before the reserve — and warn before the reserve is touched, so the driver refuels
 * while the reserve stays intact. Reserve size is configurable in dashboard bars
 * (default 2 of 8 bars = 14.25 L; the observed 92 km gap at ~8 L/100 km implies the car
 * itself holds back only ~7.4 L, about 1 bar, so 2 bars is the safer planning figure).
 */
object FuelReserve {
    const val DEFAULT_BARS = 2
    const val MAX_BARS = 4
    /** Warn when usable range before the reserve drops to this many km. */
    const val WARN_USABLE_KM = 80.0
    enum class State { OK, APPROACHING, IN_RESERVE }
    data class Ranges(
        val reserveBars: Int, val reserveLitres: Double,
        val fullRangeKm: Double, val usableRangeKm: Double, val reserveRangeKm: Double,
        val state: State,
    )
    fun ranges(levelLitres: Double, avgL100: Double?, reserveBars: Int = DEFAULT_BARS): Ranges? {
        val avg = avgL100?.takeIf { it > 0 && it.isFinite() } ?: return null
        val bars = reserveBars.coerceIn(0, MAX_BARS)
        val reserve = FuelLevel.litresForBars(bars)
        val level = levelLitres.coerceIn(0.0, FuelLevel.TANK_LITRES)
        val usable = maxOf(0.0, level - reserve) / avg * 100.0
        val state = when {
            bars > 0 && level <= reserve -> State.IN_RESERVE
            bars > 0 && usable <= WARN_USABLE_KM -> State.APPROACHING
            else -> State.OK
        }
        return Ranges(bars, reserve, level / avg * 100.0, usable, reserve / avg * 100.0, state)
    }
    /** Reserve litres implied by the gap between app full-tank range and the car's range. */
    fun impliedReserveLitres(appRangeKm: Double, carRangeKm: Double, avgL100: Double): Double =
        maxOf(0.0, appRangeKm - carRangeKm) * avgL100 / 100.0
}
