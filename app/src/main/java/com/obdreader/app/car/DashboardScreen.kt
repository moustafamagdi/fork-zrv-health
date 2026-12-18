package com.obdreader.app.car

import android.os.SystemClock
import androidx.car.app.CarContext
import androidx.car.app.CarToast
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.model.ItemList
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.obdreader.app.obd.Boost
import com.obdreader.app.obd.CarReadings
import com.obdreader.app.obd.DemoTransport
import com.obdreader.app.obd.Pids
import com.obdreader.app.obd.Units
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.AppPrefs
import com.obdreader.app.session.DriveScorer
import com.obdreader.app.session.ObdSession
import com.obdreader.app.ui.SmoothValue
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * The Android Auto screen: big, glanceable live readings while driving, built from Android
 * Auto's driving-safe templates.
 *
 * Two Android Auto rules shape it:
 * - A screen may only send 5 *new* templates before the car closes the app with an error.
 *   An update only counts as a refresh (free) if the title, the number of tiles and each tile's
 *   title stay the same. So there's one grid for every state (not connected, connecting,
 *   live, ignition off) with fixed tile titles; the live numbers are drawn into the tiles'
 *   images, and the status goes in the engine-speed tile's text.
 * - The car throttles how often the screen redraws. Within that, the screen refreshes several
 *   times a second, and each reading glides between refreshes, like the phone's Dashboard.
 */
class DashboardScreen(carContext: CarContext) : Screen(carContext) {

    private class Tile(val key: String, val title: String, val unit: String, val decimals: Int, val min: Float, val max: Float, val warnAt: Float?) {
        val smooth = SmoothValue(tauMs = 140f, settle = if (decimals > 0) 0.05f else 0.5f, maxStepMs = 300L, firstStepMs = REFRESH_MS)
    }

    private fun t(ar: String, en: String) = AppLanguage.t(ar, en)

    private var tilesFor: String? = null
    private var tiles: List<Tile> = emptyList()

    /** Speed and engine speed, then the four chosen readings (Diagnostics → Android Auto readings). */
    private fun buildTiles(chosen: List<String>): List<Tile> {
        // In the chosen units (mph, °F, psi), like the phone.
        fun u(k: String, v: Double) = Units.value(k, v).toFloat()
        fun pidTile(n: Int, title: String, max: Float? = null, warn: Float? = null) = Pids.dashboard.first { it.number == n }.let {
            val k = it.hex
            Tile(k, title, Units.unit(k, it.unit), Units.decimals(k, it.decimals), u(k, it.min), max?.let { m -> u(k, m.toDouble()) } ?: u(k, it.max), warn ?: it.warnAbove?.let { w -> u(k, w) })
        }
        fun tile(k: String): Tile = when (k) {
            ObdSession.VOLTAGE_KEY -> Tile(k, t("البطارية", "Battery"), "V", 1, 11f, 15f, null)
            Boost.KEY -> Tile(k, Pids.localizeLabel(Boost.LABEL), Units.unit(k, "kPa"), Units.decimals(k, 0), u(k, Boost.MIN), u(k, Boost.MAX), null)
            else -> Pids.dashboard.first { it.hex == k }.let { pidTile(it.number, SHORT[k]?.let { short -> Pids.localizeLabel(short) } ?: it.displayLabel) }
        }
        // The rev roundel follows the car's engine, as the phone's dial does.
        val rec = AppPrefs.savedCar(AppPrefs.of(carContext))?.let { com.obdreader.app.obd.VehicleCatalog.recommend(it) }
        return listOf(
            // Speed first, so engine speed sits top centre of the grid in every style.
            pidTile(Pids.SPEED, t("السرعة", "Speed"), 240f),
            pidTile(Pids.RPM, t("سرعة المحرك", "Engine speed"), max = com.obdreader.app.obd.VehicleCatalog.dialMax(rec?.redline).toFloat(), warn = (rec?.redline ?: 6500).toFloat()),
        ) + chosen.map { tile(it) }
    }

    /** The tiles, rebuilt when the chosen readings change (new titles count as a new template, so only then). */
    private fun currentTiles(): List<Tile> {
        AppLanguage.current(carContext)
        val saved = AppPrefs.of(carContext).getString(AppPrefs.CAR_READINGS, null).orEmpty()
        if (saved != tilesFor || tiles.isEmpty()) {
            tiles = buildTiles(CarReadings.decode(saved))
            tilesFor = saved
            carTiles.reset()
        }
        return tiles
    }

    private val carTiles = CarTiles(carContext)
    private var lastPhase: ObdSession.Phase? = null
    private var lastTitle: String? = null

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // Status changes: redraw straight away, and say the important ones out loud as a toast.
                launch {
                    ObdSession.state.collect { s ->
                        if (s.phase != lastPhase || s.title != lastTitle) {
                            if (s.phase == ObdSession.Phase.ERROR && lastPhase != null) {
                                CarToast.makeText(carContext, "${s.title}. ${s.detail}", CarToast.LENGTH_LONG).show()
                            }
                            lastPhase = s.phase
                            lastTitle = s.title
                            next = null // drawn before the change: draw afresh when the car asks
                            invalidate()
                        }
                    }
                }
                // Live readings: several times a second while connected, so values glide. Each screen
                // is drawn here first and only sent to the car when something on it changed, so a
                // steady screen (parked, cruising) isn't redrawn and resent five times a second.
                launch {
                    while (isActive) {
                        delay(REFRESH_MS)
                        if (ObdSession.state.value.isConnected || tiles.any { it.smooth.target != null && it.smooth.shown != it.smooth.target }) {
                            val frame = build()
                            val last = sent
                            // Comparing pictures is work for a background thread (the pictures don't change once drawn).
                            if (!kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { frame.looksLike(last) }) {
                                next = frame
                                invalidate()
                            }
                        }
                    }
                }
                // While this screen is up, live data keeps its usual pace even with the phone's screen off.
                launch {
                    ObdSession.watching(watcher, true)
                    try { kotlinx.coroutines.awaitCancellation() } finally { ObdSession.watching(watcher, false) }
                }
            }
        }
    }

    /** This screen in [ObdSession.watching]. */
    private val watcher = "car@" + System.identityHashCode(this)

    /**
     * One car screen as drawn: the template, and what's on it (each tile's picture and text, and the
     * buttons), to tell whether the next one looks any different.
     */
    private class Frame(val template: Template, val pictures: List<android.graphics.Bitmap?>, val texts: List<String>) {
        /** True when [other] would look exactly the same on the car's screen. */
        @androidx.annotation.WorkerThread
        fun looksLike(other: Frame?): Boolean {
            if (other == null || texts != other.texts || pictures.size != other.pictures.size) return false
            return pictures.indices.all { i ->
                val a = pictures[i]
                val b = other.pictures[i]
                // A tile drawn another way (the plain fallback) can't be compared: count it as changed.
                a != null && b != null && a.sameAs(b)
            }
        }
    }

    /** The last screen handed to the car, and one drawn and waiting for the car to ask for it. */
    private var sent: Frame? = null
    private var next: Frame? = null

    override fun onGetTemplate(): Template {
        val frame = next ?: build()
        next = null
        sent = frame
        return frame.template
    }

    private fun build(): Frame {
        val s = ObdSession.state.value
        val now = SystemClock.uptimeMillis()
        val tiles = currentTiles()
        val items = ItemList.Builder()
        // Step every reading first: the cockpit ring and the HUD show speed and engine speed together.
        val shownAll = tiles.map { t ->
            val raw = Units.value(t.key, s.readings[t.key])
            t.smooth.set(raw?.toFloat())
            t.smooth.step(now)
            raw to (if (raw == null) null else t.smooth.shown)
        }
        val iRpm = tiles.indexOfFirst { it.key == HEX_RPM }
        val iSpeed = tiles.indexOfFirst { it.key == HEX_SPEED }
        val rpmTile = tiles[iRpm]
        val speedTile = tiles[iSpeed]
        val rpmShown = shownAll[iRpm].second
        val speedShown = shownAll[iSpeed].second
        val top = DriveScorer.topSpeed.value?.let { Units.speed(it).toFloat() }
        val checkEngine = (s.codes?.total ?: 0) > 0
        val pictures = mutableListOf<android.graphics.Bitmap?>()
        val texts = mutableListOf<String>()
        tiles.forEachIndexed { i, t ->
            val (raw, shown) = shownAll[i]
            val unsupported = t.key in s.unsupported
            val high = raw != null && t.warnAt != null && raw >= t.warnAt
            val text = when {
                i == iRpm && !s.isConnected -> statusLine(s)
                unsupported -> AppLanguage.t("غير مدعومة", "Not supported")
                high -> AppLanguage.t("عالية", "High")
                // The drive's top speed under the speed (tile text can change freely; only titles must stay fixed).
                t.key == HEX_SPEED && top != null -> AppLanguage.t("الأقصى ${top.roundToInt()} ${t.unit}", "Top ${top.roundToInt()} ${t.unit}")
                // Battery: the estimated charging status under the voltage.
                t.key == ObdSession.VOLTAGE_KEY && s.isConnected && s.charging != null -> "${t.unit} · ${chargingAr(s.charging.short)}" + AppLanguage.t(" (تقديري)", " (est.)")
                // Boost against sea level when the car doesn't give the outside air pressure.
                t.key == Boost.KEY && s.isConnected && Boost.KEY in s.standIns -> "${t.unit}" + AppLanguage.t(" (تقديري)", " (est.)")
                else -> t.unit
            }
            var picture: android.graphics.Bitmap? = null
            val image = try {
                carTiles.image(
                    CarTiles.Reading(t.key, t.unit, t.decimals, t.min, t.max, t.warnAt, shown, unsupported),
                    speed = speedShown, rpm = rpmShown, rpmMax = rpmTile.max, redline = rpmTile.warnAt ?: 6500f,
                    speedMax = speedTile.max, speedUnit = speedTile.unit, top = top, checkEngine = checkEngine, slot = i,
                ).also { picture = carTiles.lastPicture }
            } catch (e: Exception) {
                // Never lose the car screen over a drawing problem: fall back to the plain tiles.
                android.util.Log.w("OBD2Car", "tile: ${e.message}")
                if (t.key == HEX_RPM) CarLivery.roundel(carContext, ((shown ?: 0f) / t.max).coerceIn(0f, 1f), shown?.let { String.format(Locale.US, "%,d", ((it / 10f).toInt() * 10)) } ?: "—")
                else CarLivery.readingTile(carContext, if (unsupported) "N/A" else shown?.let { String.format(Locale.US, "%.${t.decimals}f", it) } ?: "—", shown?.let { ((it - t.min) / (t.max - t.min)).coerceIn(0f, 1f) }, high)
            }
            pictures += picture
            texts += text
            items.addItem(
                GridItem.Builder()
                    .setTitle(t.title) // fixed, so every update is a free refresh
                    .setText(text)
                    .setImage(image, GridItem.IMAGE_TYPE_LARGE)
                    .build(),
            )
        }
        val template = GridTemplate.Builder()
            .setTitle("OBD2 Reader") // fixed for the same reason
            .setHeaderAction(Action.APP_ICON)
            .setActionStrip(actions(s))
            .setSingleList(items.build())
            .build()
        // The buttons follow the connection and the number of codes.
        texts += s.phase.name + ":" + (s.codes?.total ?: -1)
        return Frame(template, pictures, texts)
    }

    /** ChargingStatus.State.short in the app's language (that file is outside this change). */
    private fun chargingAr(short: String): String = if (!AppLanguage.isArabic()) short else when (short) {
        "charging" -> "بتشحن"; "charging weakly" -> "بتشحن بضعف"; "not charging" -> "مش بتشحن"
        "overcharging" -> "شحن زايد"; "engine off" -> "المحرك مطفي"; "engine off, low" -> "المحرك مطفي، ضعيفة"
        else -> short
    }

    private fun statusLine(s: ObdSession.State): String = when (s.phase) {
        ObdSession.Phase.CONNECTING -> t("جارٍ الاتصال…", "Connecting…")
        // ObdSession's titles are English; map the ones this screen shows.
        ObdSession.Phase.WAITING, ObdSession.Phase.ERROR -> when (s.title) {
            "Ignition off" -> t("الكونتاكت مطفي", s.title)
            "Waiting for the car" -> t("مستني السيارة", s.title)
            "Couldn't connect" -> t("ما قدرش يتصل", s.title)
            "Connection lost" -> t("الاتصال اتقطع", s.title)
            "Stopped reconnecting" -> t("وقف إعادة الاتصال", s.title)
            else -> s.title
        }
        else -> if (ObdSession.lastAdapterName(carContext) != null) t("مش متصل", "Not connected") else t("اعمل اقتران من التليفون", "Pair on phone")
    }

    private fun actions(s: ObdSession.State): ActionStrip {
        val strip = ActionStrip.Builder()
        when (s.phase) {
            ObdSession.Phase.CONNECTED -> {
                val codes = s.codes
                strip.addAction(
                    Action.Builder()
                        .setTitle(when { codes == null -> t("الأكواد", "Codes"); codes.total == 0 -> t("مفيش أكواد", "No codes"); else -> t("الأكواد (${codes.total})", "Codes (${codes.total})") })
                        .setOnClickListener { screenManager.push(CodesScreen(carContext)) }
                        .build(),
                )
                strip.addAction(Action.Builder().setTitle(t("قطع الاتصال", "Disconnect")).setOnClickListener { ObdSession.disconnect() }.build())
            }
            ObdSession.Phase.CONNECTING, ObdSession.Phase.WAITING -> {
                strip.addAction(Action.Builder().setTitle(t("إيقاف", "Stop")).setOnClickListener { ObdSession.disconnect() }.build())
            }
            else -> {
                if (ObdSession.lastAdapterName(carContext) != null) {
                    strip.addAction(Action.Builder().setTitle(t("اتصال", "Connect")).setOnClickListener { connectLast() }.build())
                }
                strip.addAction(Action.Builder().setTitle(t("تجريبي", "Demo")).setOnClickListener { ObdSession.connect(carContext, DemoTransport(com.obdreader.app.obd.VinDecoder.sampleVin(com.obdreader.app.session.AppPrefs.savedCar(com.obdreader.app.session.AppPrefs.of(carContext))?.make, com.obdreader.app.session.AppPrefs.savedCar(com.obdreader.app.session.AppPrefs.of(carContext))?.year))) }.build())
            }
        }
        return strip.build()
    }

    private fun connectLast() {
        val t = ObdSession.lastAdapter(carContext)
        if (t == null) {
            CarToast.makeText(carContext, AppLanguage.t("افتح التطبيق على تليفونك عشان تتصل", "Open OBD2 Reader on your phone to connect"), CarToast.LENGTH_LONG).show()
        } else {
            ObdSession.connect(carContext, t)
        }
    }

    companion object {
        /** About 5 refreshes a second: smooth to the eye, and within what Android Auto shows. */
        private const val REFRESH_MS = 200L
        private val HEX_RPM = String.format(Locale.US, "%02X", Pids.RPM)
        private val HEX_SPEED = String.format(Locale.US, "%02X", Pids.SPEED)
        /** Shorter tile titles where the phone's label is long. */
        private val SHORT = mapOf("2F" to "Fuel", "0B" to "Manifold", "10" to "Airflow", "0E" to "Timing", "04" to "Load")
    }
}
