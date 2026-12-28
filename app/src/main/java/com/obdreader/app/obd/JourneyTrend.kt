package com.obdreader.app.obd

import kotlin.math.abs

/** Review prompts only. Compare eligible drives with similar endpoints and distance. */
internal data class JourneyTrend(val seconds:Double,val fuel:Double?,val coolant:Double?,val cvt:Double?) {
    data class Change(val fuel:Double?,val coolant:Double?,val cvt:Double?)
    fun changes(earlier:List<JourneyTrend>):Change {
        fun delta(read:(JourneyTrend)->Double?,percent:Boolean=false):Double? {
            val values=earlier.mapNotNull(read).sorted()
            if(values.size<3) return null
            val median=(values[values.size/2]+values[(values.size-1)/2])/2
            val difference=(read(this) ?: return null)-median
            if(percent) return if (median>0) (100*difference/median).takeIf { abs(it)>=20 } else null
            return difference.takeIf { abs(it)>=10 }
        }
        return Change(delta({ it.fuel },true),delta({ it.coolant }),delta({ it.cvt }))
    }
    companion object {
        fun from(trip:TripReplay):JourneyTrend {
            val q=TripQuality(trip)
            fun peak(sensor:Temperature)=if(q.coverage(sensor.read).fraction>=.9)
                trip.frames.asSequence().mapNotNull(sensor.read).maxOrNull() else null
            return JourneyTrend(trip.recorded,trip.consumption,peak(Temperature.COOLANT),peak(Temperature.CVT))
        }
    }
}
