package com.obdreader.app.obd

class DriveClock {
    private var since: Long? = null
    private var total = 0L
    fun transition(active: Boolean, now: Long) {
        if (active && since == null) since = now
        if (!active) {
            total += since?.let { (now-it).coerceAtLeast(0) } ?: 0L
            since = null
        }
    }
    fun elapsed(now: Long) = total + (since?.let { (now-it).coerceAtLeast(0) } ?: 0L)
    companion object {
        const val MAX_MS = 5000L
        fun usable(age: Long) = age in 0..MAX_MS
        fun reliable(connected: Long, speed: Long, paired: Long) =
            connected > 0 && minOf(speed, paired) >= connected * .90
    }
}
