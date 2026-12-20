package com.obdreader.app.obd

/** Session-scoped. A link interruption or a new Activity does not undo Stop. */
class RecordingPolicy {
    private var paused = false
    private var disconnectedAt: Long? = null

    fun stop() { paused = true }
    fun resume() { paused = false }
    fun disconnected(now: Long) { if (disconnectedAt == null) disconnectedAt = now }

    fun mayStart(now: Long, demo: Boolean, automatic: Boolean): Boolean {
        if (demo) return false
        if (disconnectedAt?.let { TripRules.endedByIgnitionOff(it, now) } == true) resume()
        disconnectedAt = null
        return automatic && !paused
    }

    fun saveRoute(chosen: Boolean, finePermission: Boolean) = chosen && finePermission
}
