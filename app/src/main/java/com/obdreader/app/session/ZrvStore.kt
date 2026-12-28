package com.obdreader.app.session

import android.content.SharedPreferences
import com.obdreader.app.obd.FillUp
import com.obdreader.app.obd.DashRange
import com.obdreader.app.obd.FuelCalibration
import com.obdreader.app.obd.Maintenance
import com.obdreader.app.obd.OdometerEstimate

/** ZR-V Health v2 state on the phone: fuel calibration, estimated odometer, maintenance center. */
object ZrvStore {
    private var cachedHistory: String? = null
    private var cachedOwner: String? = null
    private var cachedTrips = emptyList<com.obdreader.app.obd.TripSummary>()
    private var populated = false

    @Synchronized fun trips(prefs: SharedPreferences): List<com.obdreader.app.obd.TripSummary> {
        val text = prefs.getString(DriveScorer.PREF_TRIP_HISTORY, null)
        val owner = prefs.getString(com.obdreader.app.obd.CarProfiles.ACTIVE, null)
        if (!populated || cachedHistory != text || cachedOwner != owner) {
            cachedHistory = text
            cachedOwner = owner
            cachedTrips = com.obdreader.app.obd.TripHistory.parse(text).filter { it.carId == owner }
            populated = true
        }
        return cachedTrips
    }

    fun recentCoveredL100(prefs: SharedPreferences): Double? =
        com.obdreader.app.obd.FuelAverages.recentCoveredL100(trips(prefs), correction(prefs))

    @Synchronized fun snapshot(prefs: SharedPreferences): com.obdreader.app.obd.FuelSnapshot? {
        val verifiedAverage = recentCoveredL100(prefs) ?: return null
        return com.obdreader.app.obd.FuelSnapshot.of(fuelLevel(prefs, verifiedAverage), verifiedAverage, reserveBars(prefs))
    }

    @Volatile private var drive: com.obdreader.app.obd.DriveFuel? = null
    private var checkpointMs = 0L
    private fun storedKm(prefs: SharedPreferences) =
        prefs.getString(DashRange.DISTANCE,null)?.toDoubleOrNull()?.takeIf { it in 0.0..1e8 } ?: 0.0
    fun pairedKm(prefs: SharedPreferences) = drive?.takeIf {
        !it.demo && it.vehicle == prefs.getString(com.obdreader.app.obd.CarProfiles.ACTIVE,null)
    }?.pairedKm ?: storedKm(prefs)

    private const val EPOCH = "zrv_fuel_coverage_epoch"
    private const val ANCHOR = "zrv_fuel_coverage_anchor"
    private const val ACTIVE = "zrv_fuel_coverage_active"
    fun coverageEpoch(prefs: SharedPreferences): String {
        return prefs.getString(EPOCH, null) ?: java.util.UUID.randomUUID().toString().also {
            prefs.edit().putString(EPOCH, it).commit()
        }
    }
    private fun gap(edit: SharedPreferences.Editor): SharedPreferences.Editor =
        edit.putString(EPOCH, java.util.UUID.randomUUID().toString()).putString(ANCHOR, "blocked")
    private fun interrupted(prefs: SharedPreferences) =
        pending(prefs) || (drive == null && prefs.getString(ACTIVE,null)=="running")
    fun needsFuelAnchor(prefs: SharedPreferences): Boolean = interrupted(prefs) || prefs.getString(ANCHOR, null) != "anchored"

    fun beginDrive(prefs: SharedPreferences, demo: Boolean) {
        val id = if (demo) null else CarGarage.load(prefs).active
        if (!demo && id != null) {
            val edit = prefs.edit()
            if (prefs.getString(ACTIVE, null) == "running") gap(edit)
            if (prefs.getString(EPOCH, null) == null) {
                edit.putString(EPOCH, java.util.UUID.randomUUID().toString())
                dashRange(prefs)?.let { edit.putString(DashRange.KEY,it.copy(blocked=true).encode()) }
            }
            edit.putString(ACTIVE, "running").commit()
        }
        drive = com.obdreader.app.obd.DriveFuel(id, demo, storedRaw(prefs),storedKm(prefs))
        checkpointMs = android.os.SystemClock.elapsedRealtime()
    }
    fun sample(prefs: SharedPreferences, raw: Double, now: Long, km: Double) {
        val counter = drive ?: return
        if (counter.demo || counter.vehicle != prefs.getString(com.obdreader.app.obd.CarProfiles.ACTIVE, null)) return
        counter.update(raw,km)
        if (now - checkpointMs >= 10000) {
            prefs.edit().putString(AppPrefs.ZRV_FUEL_EST_TOTAL, counter.total.toString())
                .putString(DashRange.DISTANCE,counter.pairedKm.toString()).apply()
            checkpointMs = now
        }
    }

    fun fuelPrice(prefs: SharedPreferences): Double? =
        prefs.getString(AppPrefs.ZRV_FUEL_PRICE, null)?.toDoubleOrNull()?.takeIf { it > 0 }
    fun setFuelPrice(prefs: SharedPreferences, price: Double?) {
        prefs.edit().apply { if (price == null) remove(AppPrefs.ZRV_FUEL_PRICE) else putString(AppPrefs.ZRV_FUEL_PRICE, price.toString()) }.apply()
    }

    fun dashRange(prefs: SharedPreferences) = DashRange.parse(prefs.getString(DashRange.KEY,null))
    fun dashEstimate(prefs: SharedPreferences) = dashRange(prefs)?.takeUnless { interrupted(prefs) || it.blocked || !prefs.contains(EPOCH) || prefs.getString(ANCHOR,null)=="blocked" || (drive!=null && !DriveScorer.learningReady()) }?.estimate(estTotalRaw(prefs),correction(prefs),pairedKm(prefs))
    fun setDashRange(prefs: SharedPreferences, km: Int, l100: Double, tripKm: Double?) {
        val total = estTotalRaw(prefs)
        val previousEpoch = prefs.getString(EPOCH,null)
        val reference = DashRange(km,l100,total,System.currentTimeMillis(),pairedKm(prefs),tripKm)
            .learn(dashRange(prefs)?.let { if (interrupted(prefs) || !prefs.contains(EPOCH) || prefs.getString(ANCHOR,null)=="blocked" || (drive!=null && !DriveScorer.learningReady())) it.copy(blocked=true) else it },correction(prefs))
        prefs.edit().putString(AppPrefs.ZRV_FUEL_EST_TOTAL,total.toString())
            .putString(DashRange.DISTANCE,reference.distanceStart.toString())
            .putString(EPOCH,previousEpoch ?: java.util.UUID.randomUUID().toString())
            .putString(DashRange.KEY,reference.encode()).apply()
    }

    fun fillUps(prefs: SharedPreferences): List<FillUp> = FillUp.parse(prefs.getString(AppPrefs.ZRV_FILLUPS, null))
    /** The receipt, unit price, actual odometer and tank anchor commit together. */
    @Synchronized fun addFillUp(prefs: SharedPreferences, fillUp: FillUp): Boolean {
        if (pending(prefs)) return false
        val current = fuelLevel(prefs, null)?.litres
        val base = com.obdreader.app.obd.FuelLevel.anchorAfterFill(current, fillUp.litres, fillUp.fullTank)
        val total = estTotalRaw(prefs)
        val lost = interrupted(prefs) || (drive!=null && !DriveScorer.learningReady())
        val epoch = prefs.getString(EPOCH, null)?.takeUnless { lost } ?: java.util.UUID.randomUUID().toString()
        val stored = fillUp.copy(coverageEpoch = epoch)
        val previous = fillUps(prefs)
        if (previous.any { it == stored }) return true
        if (previous.any { it.atMs >= stored.atMs }) return false
        val edit = prefs.edit().putString(EPOCH, epoch)
            .putString(AppPrefs.ZRV_FILLUPS, FillUp.encodeAll(previous + stored))
            .remove(DashRange.KEY).putString("zrv_last_fill_anchor", fillUp.atMs.toString())
            .putString(AppPrefs.ZRV_FUEL_EST_TOTAL, total.toString())
            .putString(DashRange.DISTANCE, pairedKm(prefs).toString())
        fillUp.pricePerLitre?.takeIf { it.isFinite() && it > 0 }?.let { edit.putString(AppPrefs.ZRV_FUEL_PRICE, it.toString()) }
        fillUp.odometerKm?.takeIf { it.isFinite() && it > 0 }?.let { edit.putString(AppPrefs.ZRV_ODOMETER, OdometerEstimate(it,fillUp.atMs).encode()) }
        if (lost) {
            if (drive==null) edit.remove(ACTIVE)
            edit.putString(ANCHOR,"blocked")
        }
        if (fillUp.fullTank) edit.putString(ANCHOR, "anchored")
        if (base != null) edit.putString("zrv_fuel_level_base", base.toString())
            .putString("zrv_fuel_level_anchor_est", total.toString())
        return edit.commit()
    }

    /** A correction replaces the last receipt, leaving integrated consumption and later manual bars alone. */
    fun correctLastFill(prefs: SharedPreferences, old: FillUp, litres: Double): Boolean {
        val rows = fillUps(prefs)
        if (rows.lastOrNull() != old || !litres.isFinite() || litres <= 0 || litres >= 200) return false
        val revisions = FillUp.parse(prefs.getString("zrv_fill_revisions", null))
        val edit = prefs.edit().putString(AppPrefs.ZRV_FILLUPS,
            FillUp.encodeAll(rows.dropLast(1) + old.copy(litres = litres, litresSource = "pump")))
            .putString("zrv_fill_revisions", FillUp.encodeAll(revisions + old))
        if (prefs.getString("zrv_last_fill_anchor", null) == old.atMs.toString()) {
            val previous = old.predictedLitres?.let { com.obdreader.app.obd.FuelLevel.TANK_LITRES - it }
            val level = com.obdreader.app.obd.FuelLevel.anchorAfterFill(previous, litres, old.fullTank)
            if (level != null) edit.putString("zrv_fuel_level_base", level.toString())
        }
        return edit.commit()
    }

    /** Estimated level from last fill-up/manual correction minus integrated consumption. */
    fun fuelLevel(prefs: SharedPreferences, avgL100: Double?): com.obdreader.app.obd.FuelLevel.Estimate? {
        if (needsFuelAnchor(prefs) || (drive != null && !DriveScorer.learningReady())) return null
        val base = prefs.getString("zrv_fuel_level_base", null)?.toDoubleOrNull()
        val anchor = prefs.getString("zrv_fuel_level_anchor_est", null)?.toDoubleOrNull()
        if (base != null && anchor != null) {
            return com.obdreader.app.obd.FuelLevel.estimate(base, anchor, estTotalRaw(prefs), correction(prefs), avgL100)
        }
        // Existing users: last recorded full fill-up (e.g. 17.5 L to full) anchors at 57 L.
        val lastFull = fillUps(prefs).lastOrNull { it.fullTank } ?: return null
        return com.obdreader.app.obd.FuelLevel.estimate(
            com.obdreader.app.obd.FuelLevel.TANK_LITRES, lastFull.estTotalRaw, estTotalRaw(prefs), correction(prefs), avgL100)
    }

    /** Reserve kept untouched at the bottom of the tank, in dashboard bars (default 2 of 8). */
    fun reserveBars(prefs: SharedPreferences): Int =
        prefs.getInt("zrv_fuel_reserve_bars", com.obdreader.app.obd.FuelReserve.DEFAULT_BARS)
            .coerceIn(0, com.obdreader.app.obd.FuelReserve.MAX_BARS)
    fun setReserveBars(prefs: SharedPreferences, bars: Int) {
        prefs.edit().putInt("zrv_fuel_reserve_bars",
            bars.coerceIn(0, com.obdreader.app.obd.FuelReserve.MAX_BARS)).apply()
    }

    /** Manual correction from dashboard gauge bars (0-8). */
    fun setFuelBars(prefs: SharedPreferences, bars: Int) {
        prefs.edit().remove(DashRange.KEY).remove("zrv_last_fill_anchor").putString(ANCHOR, "anchored").putString(AppPrefs.ZRV_FUEL_EST_TOTAL, estTotalRaw(prefs).toString())
            .putString("zrv_fuel_level_base", com.obdreader.app.obd.FuelLevel.litresForBars(bars).toString())
            .putString("zrv_fuel_level_anchor_est", estTotalRaw(prefs).toString()).apply()
    }

    /** Cumulative raw (uncalibrated) estimated litres across all recorded trips. */
    fun estTotalRaw(prefs: SharedPreferences): Double = drive?.takeIf {
        !it.demo && it.vehicle == prefs.getString(com.obdreader.app.obd.CarProfiles.ACTIVE, null)
    }?.total ?: storedRaw(prefs)

    private fun storedRaw(prefs: SharedPreferences): Double =
        prefs.getString(AppPrefs.ZRV_FUEL_EST_TOTAL, null)?.toDoubleOrNull()?.takeIf { it >= 0 } ?: 0.0

    private var calibrationCache: Pair<Pair<String?,String?>, FuelCalibration.Evidence>? = null
    @Synchronized fun evidence(prefs: SharedPreferences): FuelCalibration.Evidence {
        val key = prefs.getString(AppPrefs.ZRV_FILLUPS,null) to prefs.getString(EPOCH,null)?.takeUnless { interrupted(prefs) }
        calibrationCache?.let { if (it.first == key) return it.second }
        return FuelCalibration.evidence(FillUp.parse(key.first),key.second).also { calibrationCache=key to it }
    }
    fun assessment(prefs: SharedPreferences) = evidence(prefs).assessment
    fun calibration(prefs: SharedPreferences): FuelCalibration.Result? = assessment(prefs).result
    /** The correction factor to apply to raw estimates; 1.0 while uncalibrated. */
    fun correction(prefs: SharedPreferences): Double = calibration(prefs)?.factor ?: 1.0

    fun odometer(prefs: SharedPreferences): OdometerEstimate? =
        OdometerEstimate.decode(prefs.getString(AppPrefs.ZRV_ODOMETER, null))
    fun setOdometer(prefs: SharedPreferences, odo: OdometerEstimate) {
        prefs.edit().putString(AppPrefs.ZRV_ODOMETER, odo.encode()).apply()
    }

    fun oilCalibration(prefs: SharedPreferences): com.obdreader.app.obd.OilCalibration? =
        com.obdreader.app.obd.OilCalibration.decode(prefs.getString(AppPrefs.ZRV_OIL_CALIBRATION, null))
    fun setOilCalibration(prefs: SharedPreferences, cal: com.obdreader.app.obd.OilCalibration?) {
        prefs.edit().apply { if (cal == null) remove(AppPrefs.ZRV_OIL_CALIBRATION) else putString(AppPrefs.ZRV_OIL_CALIBRATION, cal.encode()) }.apply()
    }

    fun maintItems(prefs: SharedPreferences): List<Maintenance.Item> =
        Maintenance.parseItems(prefs.getString(AppPrefs.ZRV_MAINT_ITEMS, null))
    fun setMaintItems(prefs: SharedPreferences, items: List<Maintenance.Item>) {
        prefs.edit().putString(AppPrefs.ZRV_MAINT_ITEMS, Maintenance.encodeItems(items)).apply()
    }
    fun maintProfile(prefs: SharedPreferences): Maintenance.Profile =
        Maintenance.Profile.byName(prefs.getString(AppPrefs.ZRV_MAINT_PROFILE, null))

    /** Selects [profile] and applies its intervals to every item, keeping last-done baselines. */
    fun setMaintProfile(prefs: SharedPreferences, profile: Maintenance.Profile): Boolean =
        prefs.edit().putString(AppPrefs.ZRV_MAINT_PROFILE, profile.name)
            .putString(AppPrefs.ZRV_MAINT_ITEMS, Maintenance.encodeItems(profile.applyTo(maintItems(prefs)))).commit()

    fun maintHistory(prefs: SharedPreferences): List<Maintenance.HistoryEntry> =
        Maintenance.parseHistory(prefs.getString(AppPrefs.ZRV_MAINT_HISTORY, null))
    fun addMaintHistory(prefs: SharedPreferences, entry: Maintenance.HistoryEntry) {
        prefs.edit().putString(AppPrefs.ZRV_MAINT_HISTORY, Maintenance.encodeHistory(maintHistory(prefs) + entry)).apply()
    }

    /** Service item, history entry and oil calibration form one durable update. */
    @Synchronized fun saveMaintenance(prefs: SharedPreferences, item: Maintenance.Item,
        history: Maintenance.HistoryEntry?, changeOilCalibration: Boolean, oilCalibration: com.obdreader.app.obd.OilCalibration?): Boolean {
        val edited = maintItems(prefs).map { if (it.id == item.id) item else it }
        val e = prefs.edit().putString(AppPrefs.ZRV_MAINT_ITEMS, Maintenance.encodeItems(edited))
        if (history != null) {
            val records = maintHistory(prefs)
            if (history !in records) e.putString(AppPrefs.ZRV_MAINT_HISTORY, Maintenance.encodeHistory(records + history))
        }
        if (changeOilCalibration) {
            if (oilCalibration == null) e.remove(AppPrefs.ZRV_OIL_CALIBRATION)
            else e.putString(AppPrefs.ZRV_OIL_CALIBRATION, oilCalibration.encode())
        }
        return e.commit()
    }

    /**
     * A finished real trip: advance the estimated odometer by its distance and add its raw
     * estimated litres to the calibration total. Demo/replay trips never reach here.
     */
    private const val PENDING = "v3_pending_close"
    fun pending(prefs: SharedPreferences) = prefs.contains(PENDING)

    // The journal and all absolute targets live in the same preference file.
    // History insertion is repeatable. Removing the journal and committing the
    // odometer, fuel and last-trip pointer are a single preference write.
    @Synchronized fun recover(ctx: android.content.Context): Boolean {
        val p = AppPrefs.of(ctx)
        val line = p.getString(PENDING,null) ?: return true
        return runCatching {
            val j = org.json.JSONObject(line)
            val trip = requireNotNull(com.obdreader.app.obd.TripSummary.decode(j.getString("trip")))
            check(j.optString("owner","") == p.getString(com.obdreader.app.obd.CarProfiles.ACTIVE,null).orEmpty())
            val e = p.edit()
            if (trip.isDrive) {
                check(TripRepository.add(ctx,trip))
                e.putString(DriveScorer.PREF_LAST_TRIP,trip.encode())
            }
            if (j.has("total")) {
                e.remove(ACTIVE)
                if (!j.getBoolean("good")) {
                    gap(e)
                    dashRange(p)?.let { e.putString(DashRange.KEY,it.copy(blocked=true).encode()) }
                }
                if (j.has("odo")) e.putString(AppPrefs.ZRV_ODOMETER,j.getString("odo"))
                e.putString(AppPrefs.ZRV_FUEL_EST_TOTAL,j.getString("total"))
                e.putString(DashRange.DISTANCE,j.getString("paired"))
            }
            if (!e.remove(PENDING).commit()) {
                p.edit().putString(PENDING,line).apply()
                false
            } else true
        }.getOrDefault(false)
    }

    @Synchronized fun finishDrive(ctx: android.content.Context, trip: com.obdreader.app.obd.TripSummary,
                                  litresRaw: Double, reliable: Boolean): Boolean {
        val p = AppPrefs.of(ctx)
        val counter = drive ?: return false
        counter.update(litresRaw,0.0)
        if (pending(p)) return false
        val owner = p.getString(com.obdreader.app.obd.CarProfiles.ACTIVE,null)
        val j = org.json.JSONObject().put("trip",trip.encode()).put("owner",owner.orEmpty())
        if (counter.vehicle == owner && !counter.demo) {
            j.put("good",reliable).put("total",maxOf(counter.total,storedRaw(p)).toString())
                .put("paired",counter.pairedKm.toString())
            odometer(p)?.let { j.put("odo",it.advanced(trip.distanceKm).encode()) }
        }
        drive = null
        if (!p.edit().putString(PENDING,j.toString()).commit()) return false
        return recover(ctx)
    }
}
