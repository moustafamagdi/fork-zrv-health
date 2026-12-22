package com.obdreader.app.session

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * GPS speed only, to compare with the car's OBD speed. The location callback reads
 * [Location.getSpeed] and discards the fix itself: coordinates are never stored,
 * logged or uploaded by this feature. Only speed values (GPS, OBD, corrected) may
 * be recorded in trips/telemetry.
 */
object GpsSpeed {
    data class Reading(
        val gpsKmh: Double? = null,
        val obdKmh: Double? = null,
        val factor: Double? = null,
        val samples: Int = 0,
        val permitted: Boolean = false,
        val running: Boolean = false,
    ) {
        val correctedKmh: Double? get() = obdKmh?.let { o -> factor?.let { o * it } }
        val diffKmh: Double? get() = if (gpsKmh != null && obdKmh != null) gpsKmh - obdKmh else null
    }

    private val _reading = MutableStateFlow(Reading())
    val reading: StateFlow<Reading> = _reading

    private var manager: LocationManager? = null
    private var appContext: Context? = null
    private val ratios = ArrayDeque<Double>()
    private val recentObd = ArrayDeque<Pair<Long, Double>>()
    @Volatile private var lastGpsMs = 0L

    internal fun reliableSpeed(): Double? = _reading.value.takeIf {
        it.running && SystemClock.elapsedRealtime()-lastGpsMs in 0..2000L
    }?.gpsKmh?.takeIf { it in 0.0..300.0 }

    private val listener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            val measuredAt = l.elapsedRealtimeNanos / 1_000_000
            if (SystemClock.elapsedRealtime() - measuredAt > 5_000) return
            if (!l.hasSpeed()) return
            if (l.hasSpeedAccuracy() && l.speedAccuracyMetersPerSecond > 3f) return
            // Speed only; latitude/longitude are deliberately never read here.
            val kmh = l.speed * 3.6
            lastGpsMs = measuredAt
            val obd = _reading.value.obdKmh
            if (obd != null) maybeSample(obd, kmh)
            _reading.value = _reading.value.copy(gpsKmh = kmh, permitted = true, running = true)
        }
        @Deprecated("Needed on Android 9 and older") override fun onStatusChanged(p: String?, s: Int, e: Bundle?) {}
        override fun onProviderEnabled(p: String) {}
        override fun onProviderDisabled(p: String) {
            _reading.value = _reading.value.copy(gpsKmh = null)
        }
    }

    fun permitted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    /** Pure correction logic, unit-tested: median of steady-speed GPS/OBD ratios. */
    fun medianRatio(values: List<Double>): Double? {
        val clean = values.filter { it in 0.7..1.3 }.sorted()
        if (clean.size < 5) return null
        val mid = clean.size / 2
        return if (clean.size % 2 == 1) clean[mid] else (clean[mid - 1] + clean[mid]) / 2
    }

    /** Steady = OBD above 40 km/h and varying by under 3 km/h over the last ~5 s. */
    fun isSteady(recent: List<Double>): Boolean =
        recent.size >= 3 && recent.all { it > 40.0 } && (recent.max() - recent.min()) < 3.0

    private fun maybeSample(obd: Double, gps: Double) {
        val now = SystemClock.elapsedRealtime()
        while (recentObd.isNotEmpty() && now - recentObd.first().first > 5_000) recentObd.removeFirst()
        if (!isSteady(recentObd.map { it.second } + obd) || gps <= 40.0) return
        val ratio = gps / obd
        if (ratio !in 0.7..1.3) return
        ratios.addLast(ratio)
        while (ratios.size > 120) ratios.removeFirst()
        val factor = medianRatio(ratios.toList()) ?: return
        _reading.value = _reading.value.copy(factor = factor, samples = ratios.size)
        appContext?.let { ctx ->
            AppPrefs.of(ctx).edit().putFloat("zrv_gps_speed_factor", factor.toFloat())
                .putInt("zrv_gps_speed_samples", ratios.size).apply()
        }
    }

    /** Called from the render loop with the car's speed (km/h, raw OBD value). */
    fun observeObd(kmh: Double?) {
        if (kmh != null) {
            val now = SystemClock.elapsedRealtime()
            recentObd.addLast(now to kmh)
            while (recentObd.isNotEmpty() && now - recentObd.first().first > 5_000) recentObd.removeFirst()
            val gps = _reading.value.gpsKmh
            if (gps != null && now - lastGpsMs <= 3_000) maybeSample(kmh, gps)
        }
        if (_reading.value.obdKmh != kmh) _reading.value = _reading.value.copy(obdKmh = kmh)
    }

    @SuppressLint("MissingPermission") // checked just below
    fun start(context: Context): Boolean {
        val ctx = context.applicationContext
        appContext = ctx
        val savedFactor = AppPrefs.of(ctx).getFloat("zrv_gps_speed_factor", 0f).takeIf { it > 0f }?.toDouble()
        val savedSamples = AppPrefs.of(ctx).getInt("zrv_gps_speed_samples", 0)
        if (!permitted(ctx)) {
            _reading.value = _reading.value.copy(permitted = false, running = false, gpsKmh = null,
                factor = savedFactor ?: _reading.value.factor, samples = maxOf(savedSamples, _reading.value.samples))
            return false
        }
        if (manager != null) return true
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return false
        manager = lm
        _reading.value = _reading.value.copy(permitted = true, running = true,
            factor = savedFactor ?: _reading.value.factor, samples = maxOf(savedSamples, _reading.value.samples))
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.hasProvider(LocationManager.FUSED_PROVIDER) &&
                lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                val request = android.location.LocationRequest.Builder(1000L)
                    .setQuality(android.location.LocationRequest.QUALITY_HIGH_ACCURACY)
                    .setMinUpdateIntervalMillis(500L).build()
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, request, ContextCompat.getMainExecutor(ctx), listener)
            } else {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, listener, Looper.getMainLooper())
            }
            true
        } catch (e: Exception) {
            manager = null
            _reading.value = _reading.value.copy(running = false, gpsKmh = null)
            false
        }
    }

    fun stop() {
        try { manager?.removeUpdates(listener) } catch (ignored: Exception) {}
        manager = null
        _reading.value = _reading.value.copy(running = false, gpsKmh = null)
    }

    /** Snapshot for trip/telemetry rows: speed values only, never coordinates. */
    fun snapshotRows(): List<ZrvTelemetry.Row> {
        val s = ObdSession.state.value
        val freshObd = s.readings["0D"]?.takeIf { s.isConnected &&
            s.sampledAt["0D"]?.let { SystemClock.elapsedRealtime()-it in 0..5000L }==true }
        val r = _reading.value.copy(gpsKmh=reliableSpeed(),obdKmh=freshObd)
        val rows = mutableListOf<ZrvTelemetry.Row>()
        r.gpsKmh?.let { rows += ZrvTelemetry.Row("gps_speed", "gps_speed", "GPS speed", it, "km/h") }
        r.obdKmh?.let { rows += ZrvTelemetry.Row("obd_speed_cmp", "gps_speed", "OBD speed (comparison)", it, "km/h") }
        r.correctedKmh?.let { rows += ZrvTelemetry.Row("corrected_speed", "gps_speed", "Corrected speed", it, "km/h") }
        r.factor?.let { rows += ZrvTelemetry.Row("speed_factor", "gps_speed", "GPS/OBD correction factor", it, "ratio",
            null, "samples=${r.samples}") }
        r.diffKmh?.let { rows += ZrvTelemetry.Row("speed_diff", "gps_speed", "GPS minus OBD", it, "km/h") }
        return rows
    }
}
