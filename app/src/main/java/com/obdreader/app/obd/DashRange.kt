package com.obdreader.app.obd

/** A dashboard distance reference and its own consumption basis. Independent
 * of gauge bars, tank capacity and the owner's low-fuel warning threshold. */
data class DashRange(val km: Int, val l100: Double, val raw: Double, val atMs: Long,
                     val distanceStart: Double = 0.0, val tripKm: Double? = null) {
    init {
        require(km in 0..3000 && l100 in 0.1..100.0 && raw in 0.0..1e8 && atMs > 0)
        require(distanceStart in 0.0..1e8 && (tripKm == null || tripKm in 0.1..999999.0))
    }
    data class Estimate(val km: Double, val l100: Double)
    // Use the corresponding trip distance when supplied. Otherwise give the
    // dashboard starting average the weight of 100 km, explicitly an estimate.
    fun estimate(total: Double, correction: Double, distanceTotal: Double): Estimate? {
        if (!distanceTotal.isFinite() || distanceTotal < distanceStart || !total.isFinite() ||
            total < raw || !correction.isFinite() || correction <= 0) return null
        val used = (total-raw)*FuelMath.clampFactor(correction)
        val base = tripKm ?: 100.0
        val average = (base*l100 + used*100)/(base + (distanceTotal-distanceStart))
        val left = (km*l100 - used*100).coerceAtLeast(0.0)
        return Estimate(left/average,average)
    }
    fun encode() = listOf(km,l100,raw,atMs,distanceStart,tripKm ?: "").joinToString("|")
    companion object {
        const val DISTANCE = "zrv_fuel_paired_km"
        const val KEY = "zrv_dashboard_range"
        fun parse(text: String?): DashRange? {
            val v = text?.split('|') ?: return null
            if (v.size != 6) return null
            return runCatching { DashRange(v[0].toInt(),v[1].toDouble(),v[2].toDouble(),v[3].toLong(),v[4].toDouble(),v[5].takeIf { it.isNotEmpty() }?.toDouble()) }.getOrNull()
        }
    }
}
