package com.obdreader.app.obd

import com.obdreader.app.session.AppLanguage
import java.net.URLDecoder
import java.net.URLEncoder
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * ZR-V Health v2: maintenance center (مركز الصيانات).
 *
 * The car does not report an odometer (standard PID A6 is absent), so the odometer here is entered
 * by the user and advanced by recorded trip distance — an estimate, never a car reading. Service
 * intervals are editable placeholders, NOT Honda factory specifications for the Saudi ZR-V (that
 * schedule has not been verified); the UI says so and tells the user to follow the owner's manual.
 */
object Maintenance {
    enum class ItemId(val labelAr: String, val labelEn: String, val defaultKm: Int, val defaultMonths: Int) {
        OIL("زيت الموتور والفلتر", "Engine oil and filter", 10_000, 12),
        AIR_FILTER("فلتر الهواء", "Air filter", 30_000, 24),
        CABIN_FILTER("فلتر التكييف", "Cabin filter", 20_000, 12),
        SPARK_PLUGS("البوجيهات", "Spark plugs", 100_000, 60),
        CVT_FLUID("زيت الـCVT", "CVT fluid", 40_000, 36),
        BRAKE_FLUID("سائل الفرامل", "Brake fluid", 0, 36),
        COOLANT("سائل التبريد", "Coolant", 100_000, 60),
        TIRE_ROTATION("تدوير الكاوتش", "Tyre rotation", 10_000, 12),
        BATTERY("البطارية", "Battery", 0, 36);
    val label: String get() = AppLanguage.t(labelAr, labelEn)
    }

    /** One service item's settings and last-done baseline. Interval 0 means "not by km/months". */
    data class Item(
        val id: ItemId,
        val intervalKm: Int = id.defaultKm,
        val intervalMonths: Int = id.defaultMonths,
        val lastDoneMs: Long? = null,
        val lastDoneOdoKm: Double? = null,
    )

    data class HistoryEntry(
        val id: ItemId, val atMs: Long, val odometerKm: Double?,
        val costSar: Double?, val note: String?,
    )

    enum class Status { OK, SOON, OVERDUE, UNKNOWN }

    data class Due(
        val item: Item, val status: Status,
        val remainingKm: Double?, val remainingDays: Int?,
        /** Share of the interval used (0..>1), the larger of km and time; for sorting. */
        val usedShare: Double,
    )

    private const val DAY_MS = 86_400_000.0
    private const val DAYS_PER_MONTH = 30.44

    fun due(item: Item, nowMs: Long, odometerKm: Double?): Due {
        if (item.lastDoneMs == null && item.lastDoneOdoKm == null) {
            return Due(item, Status.UNKNOWN, null, null, -1.0)
        }
        var remainingKm: Double? = null
        var kmShare = 0.0
        if (item.intervalKm > 0 && item.lastDoneOdoKm != null && odometerKm != null) {
            val used = odometerKm - item.lastDoneOdoKm
            remainingKm = item.intervalKm - used
            kmShare = used / item.intervalKm
        }
        var remainingDays: Int? = null
        var timeShare = 0.0
        if (item.intervalMonths > 0 && item.lastDoneMs != null) {
            val usedDays = (nowMs - item.lastDoneMs) / DAY_MS
            remainingDays = (item.intervalMonths * DAYS_PER_MONTH - usedDays).roundToInt()
            timeShare = usedDays / (item.intervalMonths * DAYS_PER_MONTH)
        }
        if (remainingKm == null && remainingDays == null) return Due(item, Status.UNKNOWN, null, null, -1.0)
        val status = when {
            (remainingKm ?: 1.0) < 0 || (remainingDays ?: 1) < 0 -> Status.OVERDUE
            (remainingKm ?: Double.MAX_VALUE) <= 1000.0 || (remainingDays ?: Int.MAX_VALUE) <= 30 -> Status.SOON
            else -> Status.OK
        }
        return Due(item, status, remainingKm, remainingDays, max(kmShare, timeShare))
    }

    /** The item needing attention first: overdue/soon by used share, then the closest OK one. */
    fun nextDue(items: List<Item>, nowMs: Long, odometerKm: Double?): Due? =
        items.map { due(it, nowMs, odometerKm) }.filter { it.status != Status.UNKNOWN }
            .maxByOrNull { it.usedShare }

    // ---- persistence: one line per item, one per history entry, plain key=value like TripSummary ----

    fun encodeItems(items: List<Item>): String = items.joinToString("\n") { i ->
        buildList {
            add("id=${i.id.name}"); add("km=${i.intervalKm}"); add("mo=${i.intervalMonths}")
            i.lastDoneMs?.let { add("at=$it") }; i.lastDoneOdoKm?.let { add("odo=$it") }
        }.joinToString(";")
    }

    fun parseItems(text: String?): List<Item> {
        val saved = text.orEmpty().lines().mapNotNull { line ->
            val m = line.split(";").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            val id = ItemId.values().firstOrNull { it.name == m["id"] } ?: return@mapNotNull null
            Item(
                id,
                m["km"]?.toIntOrNull()?.coerceIn(0, 500_000) ?: id.defaultKm,
                m["mo"]?.toIntOrNull()?.coerceIn(0, 240) ?: id.defaultMonths,
                m["at"]?.toLongOrNull(), m["odo"]?.toDoubleOrNull(),
            )
        }.associateBy { it.id }
        return ItemId.values().map { saved[it] ?: Item(it) }
    }

    fun encodeHistory(list: List<HistoryEntry>): String = list.sortedByDescending { it.atMs }.take(200).joinToString("\n") { h ->
        buildList {
            add("id=${h.id.name}"); add("at=${h.atMs}")
            h.odometerKm?.let { add("odo=$it") }; h.costSar?.let { add("cost=$it") }
            h.note?.takeIf { it.isNotBlank() }?.let { add("note=" + URLEncoder.encode(it.take(120), "UTF-8")) }
        }.joinToString(";")
    }

    fun parseHistory(text: String?): List<HistoryEntry> = text.orEmpty().lines().mapNotNull { line ->
        val m = line.split(";").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
        val id = ItemId.values().firstOrNull { it.name == m["id"] } ?: return@mapNotNull null
        val at = m["at"]?.toLongOrNull() ?: return@mapNotNull null
        HistoryEntry(id, at, m["odo"]?.toDoubleOrNull(), m["cost"]?.toDoubleOrNull(),
            m["note"]?.let { try { URLDecoder.decode(it, "UTF-8") } catch (e: IllegalArgumentException) { null } })
    }.sortedByDescending { it.atMs }
}

/**
 * The estimated odometer: a user-entered base plus recorded trip distance since. Correcting it
 * rebases it; it is never read from the car.
 */
data class OdometerEstimate(val baseKm: Double, val baseAtMs: Long, val addedKm: Double = 0.0) {
    val currentKm: Double get() = baseKm + addedKm
    fun advanced(tripKm: Double): OdometerEstimate =
        if (tripKm.isFinite() && tripKm > 0) copy(addedKm = addedKm + tripKm) else this
    fun corrected(km: Double, nowMs: Long): OdometerEstimate = OdometerEstimate(km, nowMs, 0.0)
    fun encode(): String = "base=$baseKm;at=$baseAtMs;added=$addedKm"

    companion object {
        fun decode(text: String?): OdometerEstimate? {
            if (text.isNullOrBlank()) return null
            val m = text.split(";").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            val base = m["base"]?.toDoubleOrNull()?.takeIf { it in 0.0..2_000_000.0 } ?: return null
            return OdometerEstimate(base, m["at"]?.toLongOrNull() ?: 0L,
                m["added"]?.toDoubleOrNull()?.takeIf { it in 0.0..1_000_000.0 } ?: 0.0)
        }
    }
}

/**
 * Estimated oil life (عمر الزيت التقديري): a model, not a sensor. The base is km/time since the
 * last oil change against the item's interval; recorded usage severity (cold short trips, idling,
 * high load/boost, hot coolant) makes it drain faster, like Honda's Maintenance Minder idea.
 * Only trips recorded by the app since the change count toward severity.
 */
object OilLife {
    data class Result(
        val remainingPct: Int,
        val estimatedKmLeft: Int?,
        val severityFactor: Double,
        val reasonsAr: List<String>,
    )

    fun estimate(oil: Maintenance.Item, nowMs: Long, odometerKm: Double?, tripsSince: List<TripSummary>): Result? {
        if (oil.lastDoneMs == null && oil.lastDoneOdoKm == null) return null
        val kmShare = if (oil.intervalKm > 0 && oil.lastDoneOdoKm != null && odometerKm != null)
            (odometerKm - oil.lastDoneOdoKm) / oil.intervalKm else 0.0
        val timeShare = if (oil.intervalMonths > 0 && oil.lastDoneMs != null)
            (nowMs - oil.lastDoneMs) / 86_400_000.0 / (oil.intervalMonths * 30.44) else 0.0
        val baseUsed = max(kmShare, timeShare)
        if (baseUsed <= 0.0 && kmShare == 0.0 && timeShare == 0.0) {
            // Baseline entered but nothing measurable yet (e.g. no odometer): still show 100%.
            return Result(100, oil.intervalKm.takeIf { it > 0 }, 0.0, emptyList())
        }

        val engineSec = tripsSince.sumOf { it.drivingSeconds + it.idleSeconds }.coerceAtLeast(1)
        val coldShort = tripsSince.count { it.coldStart && it.distanceKm < 8.0 }
        val idleShare = tripsSince.sumOf { it.idleSeconds }.toDouble() / engineSec
        val highLoadShare = tripsSince.sumOf { it.highLoadSeconds }.toDouble() / engineSec
        val hotShare = tripsSince.sumOf { it.hotSeconds }.toDouble() / engineSec

        var severity = 0.0
        val reasons = mutableListOf<String>()
        if (coldShort >= 5) { severity += minOf(0.20, coldShort * 0.01); reasons += AppLanguage.t("مشاوير قصيرة وتشغيل على البارد كتير ($coldShort)", "Many short trips and cold starts ($coldShort)") }
        if (idleShare > 0.25) { severity += 0.10; reasons += AppLanguage.t("وقت وقوف والموتور شغال كبير", "A lot of idling time") }
        if (highLoadShare > 0.10) { severity += 0.10; reasons += AppLanguage.t("حمل عالي وبوست متكرر", "Frequent high load and boost") }
        if (hotShare > 0.05) { severity += 0.10; reasons += AppLanguage.t("حرارة مية عالية لفترات", "High coolant temperature for long periods") }
        severity = minOf(severity, 0.5)

        val used = baseUsed * (1.0 + severity)
        val remaining = (1.0 - used).coerceIn(0.0, 1.0)
        val kmLeft = if (oil.intervalKm > 0) (remaining * oil.intervalKm / (1.0 + severity)).roundToInt() else null
        return Result((remaining * 100).roundToInt(), kmLeft, severity, reasons)
    }
}
