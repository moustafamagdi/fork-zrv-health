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
    private var distanceKm = 0.0
    private var engineMs = 0L
    private var idleMs = 0L
    private var highLoadMs = 0L
    private var hotMs = 0L
    private var lambdaMissingMs = 0L
    private var mafMissingMs = 0L
    private var firstCoolant: Double? = null

    fun reset() {
        lastMs = -1; lastFlow = null; lastSpeed = null
        litres = 0.0; idleLitres = 0.0; distanceKm = 0.0
        engineMs = 0; idleMs = 0; highLoadMs = 0; hotMs = 0
        lambdaMissingMs = 0; mafMissingMs = 0; firstCoolant = null
    }

    fun update(
        timeMs: Long, mafGps: Double?, lambda: Double?, speedKmh: Double?, rpm: Double?,
        loadPct: Double? = null, boostKpa: Double? = null, coolantC: Double? = null,
    ) {
        if (firstCoolant == null && coolantC != null && coolantC.isFinite()) firstCoolant = coolantC
        val flow = FuelMath.flowLph(mafGps, lambda)
        if (lastMs < 0) { lastMs = timeMs; lastFlow = flow; lastSpeed = speedKmh; return }
        val dt = timeMs - lastMs
        if (dt <= 0) return
        lastMs = timeMs
        if (dt > 2000) { lastFlow = flow; lastSpeed = speedKmh; return }
        val running = (rpm ?: 0.0) > 400.0
        if (running) {
            engineMs += dt
            if (lambda == null || !lambda.isFinite() || lambda !in 0.5..1.5) lambdaMissingMs += dt
            if (flow == null || lastFlow == null) mafMissingMs += dt
            else {
                val used = (flow + lastFlow!!) / 2.0 * (dt / 3_600_000.0)
                litres += used
                if ((speedKmh ?: 0.0) < 3.0) idleLitres += used
            }
            if ((speedKmh ?: 0.0) < 3.0) idleMs += dt
            if ((loadPct ?: 0.0) >= 70.0 || (boostKpa ?: 0.0) >= 130.0) highLoadMs += dt
            if ((coolantC ?: 0.0) >= 100.0) hotMs += dt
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
) {
    fun encode(): String = buildList {
        add("at=$atMs"); add("l=$litres"); odometerKm?.let { add("odo=$it") }
        add("full=${if (fullTank) 1 else 0}"); pricePerLitre?.let { add("price=$it") }; add("est=$estTotalRaw")
    }.joinToString(";")

    companion object {
        fun decode(text: String): FillUp? {
            val m = text.split(";").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return try {
                FillUp(
                    m.getValue("at").toLong(), m.getValue("l").toDouble(), m["odo"]?.toDoubleOrNull(),
                    m["full"] == "1", m["price"]?.toDoubleOrNull(), m.getValue("est").toDouble(),
                ).takeIf { it.litres > 0 && it.litres < 200 }
            } catch (e: Exception) { null }
        }
        fun parse(text: String?): List<FillUp> =
            text.orEmpty().lines().mapNotNull { decode(it) }.sortedBy { it.atMs }
        fun encodeAll(list: List<FillUp>): String = list.sortedBy { it.atMs }.takeLast(100).joinToString("\n") { it.encode() }
    }
}

object FuelCalibration {
    data class Result(val factor: Double, val rawFactor: Double, val actualLitres: Double, val estimatedLitres: Double)

    /**
     * Correction factor from the two most recent full-tank fill-ups: litres pumped between them
     * divided by litres estimated between them, clamped to a sane range. Null until there are two
     * full fill-ups with at least 5 estimated litres between them. Trips driven without the app
     * connected make the estimate low and the factor high, which the clamp only partly absorbs.
     */
    fun factor(fillUps: List<FillUp>): Result? {
        val fulls = fillUps.filter { it.fullTank }.sortedBy { it.atMs }
        if (fulls.size < 2) return null
        val prev = fulls[fulls.size - 2]; val last = fulls.last()
        val actual = fillUps.filter { it.atMs > prev.atMs && it.atMs <= last.atMs }.sumOf { it.litres }
        val estimated = last.estTotalRaw - prev.estTotalRaw
        if (actual <= 0 || estimated < 5.0) return null
        val raw = actual / estimated
        return Result(FuelMath.clampFactor(raw), raw, actual, estimated)
    }
}

object FuelAverages {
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
