package com.obdreader.app.obd

/** A dashboard distance reference and its own consumption basis. Independent
 * of gauge bars, tank capacity and the owner's low-fuel warning threshold. */
data class DashRange(val km: Int, val l100: Double, val raw: Double, val atMs: Long,
                     val distanceStart: Double = 0.0, val tripKm: Double? = null,
                     val gain: Double = 1.0, val observations: Int = 0, val blocked: Boolean = false) {
    init {
        require(gain in 0.8..1.2 && observations in 0..10000)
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
        val left = (km*l100 - used*gain*100).coerceAtLeast(0.0)
        return Estimate(left/average,average)
    }
    // Learn only from substantial, comparable intervals. Never change tank litres.
    fun learn(previous: DashRange?, correction: Double): DashRange {
        if (previous == null || atMs <= previous.atMs || raw < previous.raw ||
            distanceStart < previous.distanceStart) return this
        val keep = copy(gain=previous.gain, observations=previous.observations)
        if (previous.blocked) return keep
        val distance = distanceStart - previous.distanceStart
        val used = (raw-previous.raw)*FuelMath.clampFactor(correction)
        val observed = (previous.km*previous.l100 - km*l100)/100
        if (distance < 10 || used < 0.5 || km >= previous.km || !observed.isFinite()) return keep
        if (tripKm != null && previous.tripKm != null &&
            kotlin.math.abs(tripKm-previous.tripKm-distance) > maxOf(2.0,distance*0.15)) return keep
        val ratio = observed / used
        if (ratio !in 0.5..1.5) return keep
        val weight = minOf(previous.observations+2,6)
        return copy(gain=(previous.gain+(ratio-previous.gain)/weight).coerceIn(0.8,1.2),
            observations=(previous.observations+1).coerceAtMost(10000))
    }

    fun encode() = listOf(km,l100,raw,atMs,distanceStart,tripKm ?: "",gain,observations).joinToString("|") + if (blocked) "|1" else ""
    companion object {
        const val DISTANCE = "zrv_fuel_paired_km"
        const val KEY = "zrv_dashboard_range"
        fun parse(text: String?): DashRange? {
            val v = text?.split('|') ?: return null
            if (v.size != 6 && v.size != 8 && !(v.size == 9 && v.last()=="1")) return null
            return runCatching { DashRange(v[0].toInt(),v[1].toDouble(),v[2].toDouble(),v[3].toLong(),v[4].toDouble(),v[5].takeIf { it.isNotEmpty() }?.toDouble(),
                v.getOrNull(6)?.toDouble() ?: 1.0, v.getOrNull(7)?.toInt() ?: 0, v.size==9) }.getOrNull()
        }
    }
}
