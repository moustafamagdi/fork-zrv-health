package com.obdreader.app.obd

/** One raw fuel counter per drive. Checkpoints replace the absolute total, never add it twice. */
class DriveFuel(val vehicle: String?, val demo: Boolean, private val initial: Double, private val startKm: Double = 0.0) {
    @Volatile var pairedKm = startKm
        private set
    @Volatile var total = initial
        private set
    private var finished = false
    fun update(raw: Double, km: Double = 0.0) {
        if (!demo && !finished && km.isFinite() && km >= 0) pairedKm = maxOf(pairedKm,startKm+km)
        if (!demo && !finished && raw.isFinite() && raw >= 0) total = maxOf(total, initial + raw)
    }
    fun finish(raw: Double): Double? {
        if (finished || demo) return null
        update(raw)
        finished = true
        return total
    }
}

data class FuelSnapshot(
    val level: FuelLevel.Estimate,
    val ranges: FuelReserve.Ranges,
    val fallback: Boolean,
) {
    companion object {
        fun of(level: FuelLevel.Estimate?, average: Double?, bars: Int): FuelSnapshot? {
            if (level == null) return null
            val avg = average?.takeIf { it.isFinite() && it > 0 }
            val ranges = FuelReserve.ranges(level.litres, avg ?: 8.0, bars) ?: return null
            return FuelSnapshot(level, ranges, avg == null)
        }
    }
}
