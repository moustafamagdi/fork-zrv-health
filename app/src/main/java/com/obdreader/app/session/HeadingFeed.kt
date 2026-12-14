package com.obdreader.app.session

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.obdreader.app.obd.Heading
import com.obdreader.app.obd.HeadingTracker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sin

/**
 * The heading for the compass strip on the Dashboard: GPS's direction of travel while the car moves,
 * the phone's compass when it's stopped (see [HeadingTracker]). Runs only while the Dashboard is on
 * screen with the strip showing; the activity starts and stops it.
 *
 * Location is used here only to know which way the car is travelling, and is never kept: each fix
 * replaces the last in memory and is dropped when the strip stops. Nothing is written to a file, and
 * nothing leaves the phone. Without the location permission the strip uses the phone's compass alone.
 */
object HeadingFeed {

    private val _reading = MutableStateFlow(HeadingTracker.Reading(null, HeadingTracker.Source.NONE))
    val reading: StateFlow<HeadingTracker.Reading> = _reading.asStateFlow()

    /** The screen's rotation (Surface.ROTATION_*), so "ahead" follows the phone turned sideways, either way round. */
    @Volatile private var rotation = 0
    private var displays: android.hardware.display.DisplayManager? = null
    private val displayListener = object : android.hardware.display.DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) {}
        override fun onDisplayRemoved(displayId: Int) {}
        override fun onDisplayChanged(displayId: Int) { readRotation() }
    }
    private fun readRotation() {
        rotation = displays?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation ?: 0
    }

    /** The screens that want the strip turning, by name, so a screen being replaced can't stop the new one's. */
    private val owners = HashSet<String>()

    /** [owner] wants the heading ([on]) or no longer does. It runs while any screen wants it. */
    fun want(context: Context, owner: String, on: Boolean) {
        if (on) owners += owner else owners -= owner
        if (owners.isEmpty()) stop() else start(context)
    }

    private val tracker = HeadingTracker()
    private var appContext: Context? = null
    private var sensorListener: SensorEventListener? = null
    private var locationManager: LocationManager? = null
    private var tick: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sensorThread by lazy { android.os.HandlerThread("OBD2Heading").apply { start() } }
    private val matrix = FloatArray(9)

    /** The demo car's speed in km/h while it's connected (it has no real place or direction), else null. */
    @Volatile private var demoKmh: Double? = null

    /** How often the strip is told what to show: often enough to look smooth, as the strip eases between. */
    private const val TICK_MS = 200L

    val running: Boolean get() = tick != null

    fun permitted(context: Context): Boolean = LocationFeed.permitted(context)

    /** Whether this phone has a compass the strip can use when the car is stopped. */
    fun hasCompass(context: Context): Boolean = compassSensor(context) != null

    private fun compassSensor(context: Context): Sensor? {
        val sm = context.getSystemService(SensorManager::class.java) ?: return null
        return sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    }

    /** Starts the compass, and GPS if the app may use location. Starting again picks up a new permission. */
    private fun start(context: Context) {
        val app = context.applicationContext
        appContext = app
        if (tick == null) {
            displays = app.getSystemService(android.hardware.display.DisplayManager::class.java)?.also {
                it.registerDisplayListener(displayListener, android.os.Handler(Looper.getMainLooper()))
            }
            readRotation()
            startCompass(app)
            // Magnetic north is a few degrees from true north (about 12° in south-east Australia): the
            // phone's last known place gives the difference, or the time zone's rough place without
            // location. GPS fixes refine it below.
            val place = com.obdreader.app.ui.StyleClock.place(app)
            synchronized(tracker) { tracker.declination = declination(place.latitude, place.longitude, 0.0) }
            tick = scope.launch {
                while (isActive) {
                    publish()
                    delay(TICK_MS)
                }
            }
            watchDemo()
        }
        if (locationManager == null) startGps(app)
    }

    private fun stop() {
        tick?.cancel(); tick = null
        displays?.unregisterDisplayListener(displayListener); displays = null
        demoWatch?.cancel(); demoWatch = null
        demoKmh = null
        sensorListener?.let { l -> appContext?.getSystemService(SensorManager::class.java)?.unregisterListener(l) }
        sensorListener = null
        try { locationManager?.removeUpdates(gpsListener) } catch (ignored: Exception) {}
        locationManager = null
        synchronized(tracker) { tracker.gps(null, null, Long.MIN_VALUE / 2) }
        _reading.value = HeadingTracker.Reading(null, HeadingTracker.Source.NONE)
    }

    private fun publish() {
        val now = SystemClock.elapsedRealtime()
        // Debug builds' tour only (set from an intent extra that release builds ignore).
        if (com.obdreader.app.obd.DemoTestHooks.noHeading) { _reading.value = HeadingTracker.Reading(null, HeadingTracker.Source.NONE); return }
        demoKmh?.let { kmh ->
            // The demo car "drives" a gentle winding road, slowly turning through every direction.
            val t = now / 1000.0
            val d = Heading.wrap(t * 4.0 + 35.0 * sin(t / 6.0))
            _reading.value = HeadingTracker.Reading(d, if (kmh >= HeadingTracker.MOVING_MS * 3.6) HeadingTracker.Source.GPS else HeadingTracker.Source.COMPASS)
            return
        }
        _reading.value = synchronized(tracker) { tracker.reading(now) }
    }

    private fun startCompass(app: Context) {
        val sm = app.getSystemService(SensorManager::class.java) ?: return
        val sensor = compassSensor(app) ?: return
        val l = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                try { SensorManager.getRotationMatrixFromVector(matrix, e.values) } catch (ignored: IllegalArgumentException) { return }
                val (upX, upY) = Heading.screenUp(rotation)
                val facing = Heading.facing(matrix, upX, upY)
                synchronized(tracker) { tracker.compass(facing, SystemClock.elapsedRealtime()) }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sensorListener = l
        sm.registerListener(l, sensor, SensorManager.SENSOR_DELAY_UI, android.os.Handler(sensorThread.looper))
    }

    private val gpsListener = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            // Timed by when the position was measured: a remembered one handed over at the start is
            // too old to count as moving, so it can't point the strip the way the car went last time.
            val at = l.elapsedRealtimeNanos / 1_000_000
            val bearing = if (l.hasBearing()) l.bearing.toDouble() else null
            val speed = if (l.hasSpeed()) l.speed.toDouble() else null
            synchronized(tracker) {
                tracker.gps(bearing, speed, at)
                tracker.declination = declination(l.latitude, l.longitude, l.altitude)
            }
        }
        @Deprecated("Needed on Android 9 and older") override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    @SuppressLint("MissingPermission") // checked first
    private fun startGps(app: Context) {
        if (!permitted(app)) return
        val lm = app.getSystemService(LocationManager::class.java) ?: return
        // Android 12 and newer: the phone's fused location bridges short GPS dropouts (as for a
        // recorded route); everything stays on the phone. Otherwise GPS alone, once a second.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && lm.hasProvider(LocationManager.FUSED_PROVIDER) &&
                lm.isProviderEnabled(LocationManager.FUSED_PROVIDER)) {
                val request = android.location.LocationRequest.Builder(1000L)
                    .setQuality(android.location.LocationRequest.QUALITY_HIGH_ACCURACY)
                    .setMinUpdateIntervalMillis(500L)
                    .build()
                lm.requestLocationUpdates(LocationManager.FUSED_PROVIDER, request, ContextCompat.getMainExecutor(app), gpsListener)
            } else if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gpsListener, Looper.getMainLooper())
            } else return
            locationManager = lm
        } catch (e: Exception) {
            // Location is off or refused: the compass carries on alone.
        }
    }

    private var demoWatch: Job? = null

    /** The demo car has no real place: while it's connected, the strip follows a made-up road instead. */
    private fun watchDemo() {
        demoWatch?.cancel()
        demoWatch = scope.launch {
            launch {
                ObdSession.state.collect { s ->
                    val demo = s.isDemo && s.phase == ObdSession.Phase.CONNECTED
                    if (!demo) demoKmh = null else if (demoKmh == null) demoKmh = 0.0
                }
            }
            launch {
                ObdSession.samples.collect { s ->
                    if (s.key == SPEED && demoKmh != null) demoKmh = s.value
                }
            }
        }
    }

    private const val SPEED = "0D"

    private fun declination(lat: Double, lon: Double, alt: Double): Double = try {
        GeomagneticField(lat.toFloat(), lon.toFloat(), alt.toFloat(), System.currentTimeMillis()).declination.toDouble()
    } catch (e: Exception) { 0.0 }
}
