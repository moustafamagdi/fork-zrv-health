package com.obdreader.app

import android.os.Process
import android.os.SystemClock

/**
 * Times the steps of building the main screen, and logs them once (tag OBD2Startup), with how long
 * the app's process had been starting before that. The test tour reads the line to see where a
 * start's time goes; it holds only step names and milliseconds.
 */
internal class StartSteps {
    private var last = 0L
    private var first = 0L
    private val steps = mutableListOf<Pair<String, Long>>()

    fun begin() {
        first = SystemClock.uptimeMillis(); last = first; steps.clear()
    }

    fun mark(step: String) {
        val now = SystemClock.uptimeMillis()
        steps += step to (now - last)
        last = now
    }

    fun log() {
        if (first == 0L) return
        val beforeScreen = first - Process.getStartUptimeMillis()
        android.util.Log.i(
            "OBD2Startup",
            "screen built in ${last - first} ms (process start to screen: $beforeScreen ms): " +
                steps.joinToString(", ") { "${it.first} ${it.second}" },
        )
        first = 0L
    }
}
