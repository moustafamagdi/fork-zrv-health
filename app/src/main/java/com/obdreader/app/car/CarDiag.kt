package com.obdreader.app.car

import android.content.Context
import com.obdreader.app.session.ZrvTelemetry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Android Auto diagnostics: every session/template event is kept on the phone
 * (shown under the "Fix Android Auto" button) and, when sharing is on,
 * uploaded with telemetry — so a car-screen failure is never a black box again.
 */
object CarDiag {
    private const val PREFS = "zrv_car_diag"
    private const val KEY = "log"
    private const val MAX_LINES = 40

    fun log(ctx: Context, event: String, error: Throwable? = null) {
        runCatching {
            val stamp = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())
            val line = "$stamp $event" + (error?.let { ": ${it.javaClass.simpleName}: ${it.message}" } ?: "")
            android.util.Log.w("OBD2Car", line)
            val prefs = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val lines = (prefs.getString(KEY, "") ?: "").lines().filter { it.isNotBlank() }
            prefs.edit().putString(KEY, (lines + line).takeLast(MAX_LINES).joinToString("\n")).apply()
            ZrvTelemetry.recordEvent(
                ctx.applicationContext, "android_auto",
                listOf(ZrvTelemetry.Row(
                    pid = "auto", kind = "android_auto", label = event,
                    raw = error?.let { "${it.javaClass.name}: ${it.message}" }?.take(500),
                    decoded = line.take(500),
                )),
            )
        }
    }

    fun read(ctx: Context): String = runCatching {
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "") ?: ""
    }.getOrDefault("")
}
