@file:OptIn(androidx.car.app.annotations.ExperimentalCarApi::class)

package com.obdreader.app.car

import android.annotation.SuppressLint
import androidx.car.app.CarContext
import androidx.car.app.annotations.ExperimentalCarApi
import androidx.car.app.Screen
import androidx.car.app.model.Action
import androidx.car.app.model.ActionStrip
import androidx.car.app.model.CarIcon
import androidx.car.app.model.GridItem
import androidx.car.app.model.GridTemplate
import androidx.car.app.constraints.ConstraintManager
import androidx.core.graphics.drawable.IconCompat
import com.obdreader.app.R
import androidx.car.app.model.ItemList
import androidx.car.app.model.MessageTemplate
import androidx.car.app.model.Template
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.obdreader.app.obd.Boost
import com.obdreader.app.obd.CarReadings
import com.obdreader.app.obd.Pids
import com.obdreader.app.obd.Units
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.AppPrefs
import com.obdreader.app.session.ObdSession
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Android Auto screen, deliberately minimal and robust (2.15.3).
 *
 * The previous version redrew six large bitmap tiles five times a second and changed the
 * action-strip titles with connection state. On a real head unit that produced
 * "unexpected error" and the app flickering in and out: heavy templates at 5 fps can be
 * rejected/throttled by the host, and every title/item change counts toward Android
 * Auto's limit of 5 new templates per task flow, after which the host closes the app.
 *
 * Now: one fixed grid of 6 text tiles (fixed template title, fixed tile titles, fixed
 * action titles — only tile *text* changes, which counts as a free refresh), no bitmaps,
 * updates throttled to once a second and only when the visible text actually changed,
 * and every failure falls back to a plain message template instead of crashing the
 * session. Safe defaults ("—") whenever disconnected or a reading is missing.
 */
@OptIn(ExperimentalCarApi::class)
class DashboardScreen(carContext: CarContext) : Screen(carContext) {

    private fun t(ar: String, en: String) = AppLanguage.t(ar, en)

    private data class Tile(val key: String, val title: String, val unit: String, val decimals: Int)

    private var tilesFor: String? = null
    private var tiles: List<Tile> = emptyList()
    private var lastSentTexts: List<String>? = null

    private fun buildTiles(chosen: List<String>): List<Tile> {
        fun pidTile(number: Int, title: String): Tile {
            val pid = Pids.dashboard.firstOrNull { it.number == number }
                ?: return Tile(String.format(Locale.US, "%02X", number), title, "", 0)
            return Tile(pid.hex, title, Units.unit(pid.hex, pid.unit), Units.decimals(pid.hex, pid.decimals))
        }
        fun tile(key: String): Tile = when (key) {
            ObdSession.VOLTAGE_KEY -> Tile(key, t("البطارية", "Battery"), "V", 1)
            Boost.KEY -> Tile(key, Pids.localizeLabel(Boost.LABEL), Units.unit(key, "kPa"), Units.decimals(key, 0))
            "2F" -> Tile(key, t("البنزين", "Fuel"), "%", 0)
            else -> Pids.dashboard.firstOrNull { it.hex == key }
                ?.let { pidTile(it.number, SHORT[key]?.let { s -> Pids.localizeLabel(s) } ?: it.displayLabel) }
                ?: Tile(key, key, "", 0)
        }
        return (listOf(
            pidTile(Pids.SPEED, t("السرعة", "Speed")),
            pidTile(Pids.RPM, t("المحرك", "Engine")),
        ) + chosen.map { tile(it) }).take(5) // 5 reading cards + codes card = 6, within host grid limit
    }

    private fun currentTiles(): List<Tile> {
        val saved = runCatching { AppPrefs.of(carContext).getString(AppPrefs.CAR_READINGS, null) }.getOrNull().orEmpty()
        if (saved != tilesFor || tiles.isEmpty()) {
            tiles = buildTiles(CarReadings.decode(saved))
            tilesFor = saved
            lastSentTexts = null
        }
        return tiles
    }

    init {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    while (isActive) {
                        delay(REFRESH_MS)
                        runCatching {
                            if (tileTexts() != lastSentTexts) invalidate()
                        }
                    }
                }
                launch {
                    runCatching { ObdSession.watching(watcher, true) }
                    try { kotlinx.coroutines.awaitCancellation() }
                    finally { runCatching { ObdSession.watching(watcher, false) } }
                }
            }
        }
    }

    private val watcher = "car@" + System.identityHashCode(this)

    private fun tileTexts(): List<String> {
        val s = ObdSession.state.value
        return currentTiles().mapIndexed { i, tile ->
            val raw = runCatching { Units.value(tile.key, s.readings[tile.key]) }.getOrNull()
            when {
                i == 1 && !s.isConnected -> statusLine(s)
                // 2.16.8: the car reports no fuel-level PID (2F unsupported),
                // so show the app's estimated level instead of "unsupported".
                tile.key == "2F" -> runCatching {
                    val est = com.obdreader.app.session.ZrvStore
                        .fuelLevel(AppPrefs.of(carContext), 8.0)
                    // Short two lines so nothing truncates on the head unit:
                    // big percent first, litres + range on the second line.
                    if (est == null) "—" else String.format(
                        Locale.US, "%.0f%%\n%.0f L · ~%.0f km",
                        est.percent, est.litres, est.rangeKm ?: 0.0,
                    )
                }.getOrDefault("—")
                tile.key in s.unsupported -> t("غير مدعومة", "Not supported")
                raw == null || !raw.isFinite() -> "—"
                tile.key == HEX_SPEED -> {
                    val gps = runCatching { com.obdreader.app.session.GpsSpeed.reading.value.gpsKmh }.getOrNull()
                    val base = "${raw.roundToInt()} ${tile.unit}"
                    if (gps != null && gps.isFinite()) "$base\nGPS ${Units.speed(gps).roundToInt()}" else base
                }
                else -> String.format(Locale.US, "%.${tile.decimals}f %s", raw, tile.unit).trim()
            }
        }
    }

    private var loggedOk = false

    @SuppressLint("UnsafeOptInUsageError") // ExperimentalCarApi opted in at file/class level; lint does not see it
    override fun onGetTemplate(): Template = try {
        runCatching { AppLanguage.current(carContext) }
        val tiles = currentTiles()
        val texts = tileTexts()
        lastSentTexts = texts
        // Cards (GridTemplate), within every host limit learned on the real
        // head unit: each GridItem carries the mandatory icon (2.16.4), the
        // item count stays within the host grid limit (6 max here), and
        // header APP_ICON + one strip action = 2 actions (2.16.6). Fixed
        // card titles, only card text changes, throttled to 1s on change.
        val limit = runCatching {
            carContext.getCarService(ConstraintManager::class.java)
                .getContentLimit(ConstraintManager.CONTENT_LIMIT_TYPE_GRID)
        }.getOrDefault(6).coerceIn(2, 6)
        val items = ItemList.Builder()
        tiles.take(limit - 1).forEachIndexed { i, tile ->
            items.addItem(
                GridItem.Builder()
                    .setTitle(tile.title)
                    .setText(texts.getOrElse(i) { "—" })
                    .setImage(iconFor(tile.key), GridItem.IMAGE_TYPE_ICON)
                    .build(),
            )
        }
        // Codes as a clickable card, not a second strip action.
        items.addItem(
            GridItem.Builder()
                .setTitle(t("أكواد الأعطال", "Trouble codes"))
                .setText(t("اضغط", "Tap"))
                .setImage(iconFor("CODES"), GridItem.IMAGE_TYPE_ICON)
                .setOnClickListener { runCatching { screenManager.push(CodesScreen(carContext)) } }
                .build(),
        )
        val template = GridTemplate.Builder()
            .setTitle("ZR-V Health")
            .setHeaderAction(Action.APP_ICON)
            .setActionStrip(actions())
            .setSingleList(items.build())
            // Large items: fewer, bigger cards per row so the 6 cards use
            // both rows (3 + 3) instead of 5 cramped in one row + 1 below.
            .setItemSize(GridTemplate.ITEM_SIZE_LARGE)
            .build()
        if (!loggedOk) { loggedOk = true; CarDiag.log(carContext, "grid template ok (${tiles.size} cards, limit $limit)") }
        template
    } catch (e: Exception) {
        CarDiag.log(carContext, "template failed", e)
        MessageTemplate.Builder(
            t("افتح التطبيق على التليفون", "Open the app on your phone") +
                "\n${e.javaClass.simpleName}: ${e.message}",
        )
            .setTitle("ZR-V Health")
            .setHeaderAction(Action.APP_ICON)
            .build()
    }

    private val iconCache = mutableMapOf<Int, CarIcon>()
    private fun iconFor(key: String): CarIcon {
        val res = when (key) {
            HEX_SPEED -> R.drawable.ic_car_speed
            "0C" -> R.drawable.ic_speed
            "05", "67" -> R.drawable.ic_car_thermo
            "2F" -> R.drawable.ic_car_fuel
            ObdSession.VOLTAGE_KEY -> R.drawable.ic_car_battery
            "11" -> R.drawable.ic_car_throttle
            "CODES" -> R.drawable.ic_lamp_engine
            else -> R.drawable.ic_car
        }
        return iconCache.getOrPut(res) {
            CarIcon.Builder(IconCompat.createWithResource(carContext, res)).build()
        }
    }

    /** Fixed titles in every state, so state changes never burn the template budget. */
    /** Header APP_ICON + this single strip action = 2, the host action-list limit. */
    private fun actions(): ActionStrip = ActionStrip.Builder()
        .addAction(
            Action.Builder()
                .setTitle(t("اتصال / قطع", "Connect / Stop"))
                .setOnClickListener {
                    runCatching {
                        val phase = ObdSession.state.value.phase
                        if (phase == ObdSession.Phase.CONNECTED ||
                            phase == ObdSession.Phase.CONNECTING ||
                            phase == ObdSession.Phase.WAITING
                        ) ObdSession.disconnect()
                        else ObdSession.lastAdapter(carContext)?.let { ObdSession.connect(carContext, it) }
                    }
                }
                .build(),
        )
        .build()

    private fun statusLine(s: ObdSession.State): String = when (s.phase) {
        ObdSession.Phase.CONNECTING -> t("جارٍ الاتصال…", "Connecting…")
        ObdSession.Phase.WAITING, ObdSession.Phase.ERROR -> when (s.title) {
            "Ignition off" -> t("الكونتاكت مطفي", s.title)
            "Waiting for the car" -> t("مستني السيارة", s.title)
            "Couldn't connect" -> t("ما قدرش يتصل", s.title)
            "Connection lost" -> t("الاتصال اتقطع", s.title)
            "Stopped reconnecting" -> t("وقف إعادة الاتصال", s.title)
            else -> s.title.ifBlank { t("مش متصل", "Not connected") }
        }
        else -> t("مش متصل", "Not connected")
    }

    companion object {
        private const val REFRESH_MS = 1000L
        private val HEX_SPEED = String.format(Locale.US, "%02X", Pids.SPEED)
        private val SHORT = mapOf("2F" to "Fuel", "0B" to "Manifold", "10" to "Airflow", "0E" to "Timing", "04" to "Load")
    }
}
