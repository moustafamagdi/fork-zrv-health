package com.obdreader.app.obd

enum class Temperature(val read: (TripReplay.Frame) -> Double?) {
    COOLANT({ it.coolant }), CVT({ it.cvt }), OIL({ it.oil })
}

/** Ranges reference the original frames so scrubbing never depends on pixel rounding. */
class TripHeat(val trip: TripReplay) {
    data class Stats(val low: Int, val high: Int, val mean: Double, val count: Int, val runs: List<IntRange>)
    val data = Temperature.entries.associateWith { stats(it.read) }
    fun stats(read: (TripReplay.Frame) -> Double?): Stats? {
        var sum = 0.0
        var count = 0
        var low = -1
        var high = -1
        var begin = -1
        val runs = mutableListOf<IntRange>()
        for ((i, f) in trip.frames.withIndex()) {
            val value = read(f)?.takeIf { it.isFinite() }
            if (begin >= 0 && (value == null || trip.frames[i-1].part != f.part ||
                    f.time - trip.frames[i-1].time > 2)) {
                runs.add(begin until i)
                begin = -1
            }
            if (value == null) continue
            if (begin < 0) begin = i
            if (low < 0 || value < read(trip.frames[low])!!) low = i
            if (high < 0 || value > read(trip.frames[high])!!) high = i
            sum += value
            count++
        }
        if (begin >= 0) runs.add(begin..trip.frames.lastIndex)
        return if (count == 0) null else Stats(low,high,sum/count,count,runs)
    }
}
