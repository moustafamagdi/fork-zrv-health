package com.obdreader.app.obd

/** Track only signals that have actually reported in this recording. */
class SignalWatch {
    private val seen = mutableMapOf<String,Long>()
    private val warned = mutableSetOf<String>()
    fun check(now: Long, available: Set<String>): Set<String> {
        for (key in available) {
            seen[key] = now
            warned.remove(key)
        }
        return seen.filter { (key,last) -> now-last >= 15000L && warned.add(key) }.keys
    }
}

data class VehicleSnapshot(val time: Long, val coolant: Double?, val cvt: Double?, val oil: Double?,
                           val volts: Double?, val speed: Double?, val rpm: Double?) {
    fun encode() = listOf(time,coolant,cvt,oil,volts,speed,rpm).joinToString("|") { it?.toString().orEmpty() }
    companion object {
        const val KEY = "zrv_last_vehicle_readings"
        fun parse(text: String?): VehicleSnapshot? = runCatching {
            val v = requireNotNull(text).split('|')
            require(v.size == 7 && v[0].toLong() > 0)
            fun read(i: Int) = v[i].takeIf { it.isNotEmpty() }?.toDouble()?.also { require(it.isFinite()) }
            VehicleSnapshot(v[0].toLong(),read(1),read(2),read(3),read(4),read(5),read(6))
        }.getOrNull()
    }
}

class DriveWeek(trips: List<TripSummary>, start: Long, end: Long) {
    private val rows = trips.filter { it.endedAt in start until end }
    val count = rows.size
    val km = rows.sumOf { it.distanceKm }
    val minutes = rows.sumOf { it.drivingSeconds } / 60
    val idle = rows.sumOf { it.idleSeconds } / 60
    private val measured = rows.filter { it.fuelLitres != null && it.fuelLitres >= 0 }
    val fuel = measured.takeIf { it.isNotEmpty() }?.sumOf { it.fuelLitres!! }
    val measuredKm = measured.sumOf { it.distanceKm }
    val average = if (fuel != null && measuredKm > 0) fuel*100/measuredKm else null
    val coolantHot = rows.sumOf { it.hotSeconds }
    val cvtSeconds = rows.sumOf { it.cvtSeconds }
    val cvtHot = rows.sumOf { it.cvtHotSeconds }
    val cold = rows.count { it.coldStart }
}
