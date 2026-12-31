package com.obdreader.app.obd

// A saturated byte at ECU wake-up is not a confirmed 215 C measurement.
// Never clamp it to a normal temperature or change the raw archive.
internal object CoolantReading {
    fun decode(raw:Int)=if(raw==0xff) Double.NaN else raw-40.0
    fun usable(celsius:Double)=celsius!=215.0 && celsius.isFinite()
}
