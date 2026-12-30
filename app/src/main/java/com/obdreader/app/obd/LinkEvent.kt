package com.obdreader.app.obd

/** Stable numeric archive vocabulary, never adapter bytes or arbitrary messages. */
internal enum class LinkEvent(val code:Int,val ar:String,val en:String) {
    LATE(1,"تأخر بيانات المحرك","Engine data delayed"),
    RESET(2,"إعادة تهيئة الاتصال","Reinitializing adapter"),
    LOST(3,"انتظار إعادة الاتصال","Waiting for reconnect"),
    BLUETOOTH(4,"البلوتوث غير متاح","Bluetooth unavailable"),
    IGNITION(5,"انتظار رد السيارة","Waiting for vehicle"),
    RESUMED(6,"رجعت بيانات المحرك","Engine data restored"),
    CVT_PAUSED(7,"تعليق قراءة الفتيس مؤقتًا","CVT polling paused"),
    STOP(8,"فصل يدوي","Manual disconnect"),
    ERROR(9,"انتهت محاولات الاتصال","Connection ended"),
    START(10,"بدء الاتصال","Connecting"),
    CVT_SLOW(11,"قراءة فتيس بطيئة","Slow CVT response"),
    MOTION_RETRY(12,"حركة مستمرة بلا رد المحرك · إعادة الاتصال","Motion without engine replies · reconnecting"),
    MOTION_LIMIT(13,"استمرت الحركة بلا رد · راجع الاتصال عند الوقوف","No engine replies · check connection when parked"),
    ARRIVED(14,"إنهاء تلقائي بعد الوقوف وفقد الرد","Auto-ended after stop and lost replies");
    companion object {
        fun parse(value:String?)=entries.firstOrNull { it.code==value?.toIntOrNull() }
    }
}
