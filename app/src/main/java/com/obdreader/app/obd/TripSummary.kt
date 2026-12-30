package com.obdreader.app.obd

import com.obdreader.app.session.AppLanguage
import java.util.Locale
import kotlin.math.roundToInt

/**
 * What one drive added up to, shown when it ends: distance, time, speeds, idling and the score
 * in each style. Kept on the phone only (the last drive), never uploaded.
 */
data class TripSummary(
    val startedAt: Long,
    val endedAt: Long,
    val distanceKm: Double,
    val drivingSeconds: Int,
    val connectedSeconds: Int,
    val idleSeconds: Int,
    val topSpeed: Double?,
    val averageSpeed: Double?,
    val best0to100: Double?,
    /** Score out of 100 in each style, or null where the drive was too short to score. */
    val scores: Map<DrivingScore.Style, Int?>,
    /** G-force from the phone's motion sensor, or null when there was none (no sensor, or the mount was still being learned). */
    val motion: Motion? = null,
    /** The car it was driven in: its id in the list of cars ([CarProfiles]), when it had one. */
    val carId: String? = null,
    /** The car it was driven in, as it was named then ("2018 Subaru Forester"). Null for drives saved before 2.5.26. */
    val car: String? = null,
    /** ZR-V Health v2: estimated fuel used this drive, litres, calibration applied. Null before 2.7.0. */
    val fuelLitres: Double? = null,
    /** Of [fuelLitres], the part burned while stopped with the engine running. */
    val fuelIdleLitres: Double? = null,
    /** The drive started with cold coolant (<40 °C): oil-life severity input. */
    val coldStart: Boolean = false,
    /** Seconds at high load (>=70%) or boost (>=130 kPa actual). */
    val highLoadSeconds: Int = 0,
    /** Seconds with coolant at/above 100 °C. */
    val hotSeconds: Int = 0,
    /** Seconds CVT fluid temperature was sampled, and seconds at/above 100 / 110 °C. */
    val cvtSeconds: Int = 0,
    val cvtHotSeconds: Int = 0,
    val cvtVeryHotSeconds: Int = 0,
    /** V3 measurement provenance; absent for historical trips. */
    val fuelCoveragePct: Int? = null,
    val fuelObservedRawLitres: Double? = null,
    val fuelEstimatorVersion: String? = null,
    val linkDelays:Int?=null,
    val linkResumes:Int?=null,
    val autoEnded:Boolean=false,
) {
    /**
     * The drive's hardest moments in g, and how many times it braked, pulled away or cornered harshly
     * (see [GForce]). Shown beside the scores; they don't change them.
     */
    data class Motion(
        val peakBrake: Double, val peakAccel: Double, val peakSide: Double,
        val harshBrakes: Int, val harshAccels: Int, val harshCorners: Int,
    ) {
        /** The hardest of the three, in g. */
        val peak: Double get() = maxOf(peakBrake, peakAccel, peakSide)
        val harsh: Int get() = harshBrakes + harshAccels + harshCorners

        /** "1 harsh brake, 2 harsh corners" / "1 فرملة عنيفة، 2 منعطف عنيف", or the no-harsh-moments line. */
        fun harshText(): String {
            fun n(count: Int, ar: String, en: String) =
                if (count == 0) null else AppLanguage.t("$count $ar", "$count harsh $en" + if (count == 1) "" else "s")
            return listOfNotNull(
                n(harshBrakes, "فرملة عنيفة", "brake"),
                n(harshAccels, "انطلاقة عنيفة", "start"),
                n(harshCorners, "منعطف عنيف", "corner"),
            ).joinToString(AppLanguage.t("، ", ", ")).ifEmpty { AppLanguage.t("مافيش لحظات عنيفة", "No harsh moments") }
        }

        companion object {
            fun g(value: Double): String = String.format(Locale.US, "%.2f g", value)
        }
    }

    /** Worth showing: the car actually went somewhere. */
    val isDrive: Boolean get() = drivingSeconds >= 30 || distanceKm >= 0.2

    /** Saved as one line of "key=value" pairs, so it needs nothing beyond plain Kotlin. */
    fun encode(): String = buildList {
        add("start=$startedAt"); add("end=$endedAt"); add("km=$distanceKm")
        add("drive=$drivingSeconds"); add("conn=$connectedSeconds"); add("idle=$idleSeconds")
        topSpeed?.let { add("top=$it") }; averageSpeed?.let { add("avg=$it") }; best0to100?.let { add("best=$it") }
        scores.forEach { (style, s) -> if (s != null) add("score_${style.name}=$s") }
        motion?.let { m ->
            add(String.format(Locale.US, "gbrake=%.3f", m.peakBrake)); add(String.format(Locale.US, "gaccel=%.3f", m.peakAccel))
            add(String.format(Locale.US, "gside=%.3f", m.peakSide))
            add("hbrake=${m.harshBrakes}"); add("haccel=${m.harshAccels}"); add("hcorner=${m.harshCorners}")
        }
        fuelLitres?.let { add(String.format(Locale.US, "fl=%.3f", it)) }
        fuelIdleLitres?.let { add(String.format(Locale.US, "fil=%.3f", it)) }
        if (coldStart) add("cold=1")
        if (highLoadSeconds > 0) add("hl=$highLoadSeconds")
        if (hotSeconds > 0) add("hot=$hotSeconds")
        if (cvtSeconds > 0) add("cvt=$cvtSeconds")
        if (cvtHotSeconds > 0) add("cvthot=$cvtHotSeconds")
        if (cvtVeryHotSeconds > 0) add("cvtvhot=$cvtVeryHotSeconds")
        fuelCoveragePct?.let { add("fcov=$it") }
        fuelObservedRawLitres?.let { add(String.format(Locale.US,"fraw=%.5f",it)) }
        fuelEstimatorVersion?.let { add("falg=$it") }
        linkDelays?.let { add("late=$it") }
        linkResumes?.let { add("back=$it") }
        if(autoEnded) add("arrived=1")
        carId?.let { add("carid=$it") }
        car?.let { add("car=" + java.net.URLEncoder.encode(it, "UTF-8")) }
    }.joinToString(";")

    companion object {
        fun from(
            result: DrivingScore.Result, all: Map<DrivingScore.Style, DrivingScore.Result>, startedAt: Long, endedAt: Long,
            motion: Motion? = null, carId: String? = null, car: String? = null,
        ) = TripSummary(
            startedAt, endedAt, result.distanceKm, result.drivingSeconds, result.connectedSeconds, result.idleSeconds,
            result.topSpeed, result.averageSpeed, result.best0to100, all.mapValues { it.value.score }, motion,
            cleanCarId(carId), cleanCar(car),
        )

        /** A car id as the list of cars makes them (letters and digits), else nothing. */
        fun cleanCarId(id: String?): String? = id?.takeIf { Regex("[a-z0-9]{1,40}").matches(it) }

        /** A car's name as a drive keeps it: one line, no control or direction-changing characters, at most 80 characters. */
        fun cleanCar(name: String?): String? =
            name?.filter { !it.isISOControl() && Character.getType(it) != Character.FORMAT.toInt() }?.replace(Regex("\\s+"), " ")?.trim()?.take(80)?.trim()?.ifEmpty { null }

        /** A saved drive's g-force, when it has one; numbers outside what a car can do are left out. */
        private fun motion(m: Map<String, String>): Motion? {
            fun g(k: String) = m[k]?.toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..5.0 }
            fun n(k: String) = m[k]?.toIntOrNull()?.takeIf { it in 0..100_000 }
            return Motion(g("gbrake") ?: return null, g("gaccel") ?: return null, g("gside") ?: return null,
                n("hbrake") ?: return null, n("haccel") ?: return null, n("hcorner") ?: return null)
        }

        fun decode(text: String?): TripSummary? {
            if (text.isNullOrBlank()) return null
            val m = text.split(";").mapNotNull { p -> p.split("=", limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
            return try {
                TripSummary(
                    m.getValue("start").toLong(), m.getValue("end").toLong(), m.getValue("km").toDouble(),
                    m.getValue("drive").toInt(), m.getValue("conn").toInt(), m.getValue("idle").toInt(),
                    m["top"]?.toDouble(), m["avg"]?.toDouble(), m["best"]?.toDouble(),
                    DrivingScore.Style.values().associateWith { m["score_${it.name}"]?.toIntOrNull() },
                    motion(m),
                    cleanCarId(m["carid"]),
                    cleanCar(m["car"]?.let { c -> try { java.net.URLDecoder.decode(c, "UTF-8") } catch (e: IllegalArgumentException) { null } }),
                    m["fl"]?.toDoubleOrNull()?.takeIf { it in 0.0..500.0 },
                    m["fil"]?.toDoubleOrNull()?.takeIf { it in 0.0..500.0 },
                    m["cold"] == "1",
                    m["hl"]?.toIntOrNull()?.takeIf { it in 0..1_000_000 } ?: 0,
                    m["hot"]?.toIntOrNull()?.takeIf { it in 0..1_000_000 } ?: 0,
                    m["cvt"]?.toIntOrNull()?.takeIf { it in 0..1_000_000 } ?: 0,
                    m["cvthot"]?.toIntOrNull()?.takeIf { it in 0..1_000_000 } ?: 0,
                    m["cvtvhot"]?.toIntOrNull()?.takeIf { it in 0..1_000_000 } ?: 0,
                    m["fcov"]?.toIntOrNull()?.takeIf { it in 0..100 },
                    m["fraw"]?.toDoubleOrNull()?.takeIf { it in 0.0..1000.0 },
                    m["falg"]?.takeIf { it == "v3-maf" },
                    m["late"]?.toIntOrNull()?.takeIf { it>=0 },
                    m["back"]?.toIntOrNull()?.takeIf { it>=0 },
                    m["arrived"]=="1",
                )
            } catch (e: Exception) {
                null
            }
        }

        /** "45 s" / "45 ث", "28 min" / "28 د" or "1 h 12 min" / "1 س 12 د". */
        fun duration(seconds: Int): String = when {
            seconds < 60 -> AppLanguage.t("$seconds ث", "$seconds s")
            seconds < 3600 -> AppLanguage.t("${(seconds / 60.0).roundToInt()} د", "${(seconds / 60.0).roundToInt()} min")
            else -> AppLanguage.t("${seconds / 3600} س ${(seconds % 3600) / 60} د", "${seconds / 3600} h ${(seconds % 3600) / 60} min")
        }

        /** "0.4 km" / "0.4 كم", "12.4 km" or "128 km". */
        fun distance(km: Double): String {
            val unit = AppLanguage.t("كم", "km")
            return if (km >= 100) "${km.roundToInt()} $unit" else String.format(Locale.US, "%.1f $unit", km)
        }
    }
}
