package com.obdreader.app.session

import android.content.SharedPreferences
import com.obdreader.app.obd.FillUp
import com.obdreader.app.obd.FuelCalibration
import com.obdreader.app.obd.Maintenance
import com.obdreader.app.obd.OdometerEstimate

/** ZR-V Health v2 state on the phone: fuel calibration, estimated odometer, maintenance center. */
object ZrvStore {
    fun fuelPrice(prefs: SharedPreferences): Double? =
        prefs.getString(AppPrefs.ZRV_FUEL_PRICE, null)?.toDoubleOrNull()?.takeIf { it > 0 }
    fun setFuelPrice(prefs: SharedPreferences, price: Double?) {
        prefs.edit().apply { if (price == null) remove(AppPrefs.ZRV_FUEL_PRICE) else putString(AppPrefs.ZRV_FUEL_PRICE, price.toString()) }.apply()
    }

    fun fillUps(prefs: SharedPreferences): List<FillUp> = FillUp.parse(prefs.getString(AppPrefs.ZRV_FILLUPS, null))
    fun addFillUp(prefs: SharedPreferences, fillUp: FillUp) {
        prefs.edit().putString(AppPrefs.ZRV_FILLUPS, FillUp.encodeAll(fillUps(prefs) + fillUp)).apply()
    }

    /** Cumulative raw (uncalibrated) estimated litres across all recorded trips. */
    fun estTotalRaw(prefs: SharedPreferences): Double =
        prefs.getString(AppPrefs.ZRV_FUEL_EST_TOTAL, null)?.toDoubleOrNull()?.takeIf { it >= 0 } ?: 0.0

    fun calibration(prefs: SharedPreferences): FuelCalibration.Result? = FuelCalibration.factor(fillUps(prefs))
    /** The correction factor to apply to raw estimates; 1.0 while uncalibrated. */
    fun correction(prefs: SharedPreferences): Double = calibration(prefs)?.factor ?: 1.0

    fun odometer(prefs: SharedPreferences): OdometerEstimate? =
        OdometerEstimate.decode(prefs.getString(AppPrefs.ZRV_ODOMETER, null))
    fun setOdometer(prefs: SharedPreferences, odo: OdometerEstimate) {
        prefs.edit().putString(AppPrefs.ZRV_ODOMETER, odo.encode()).apply()
    }

    fun maintItems(prefs: SharedPreferences): List<Maintenance.Item> =
        Maintenance.parseItems(prefs.getString(AppPrefs.ZRV_MAINT_ITEMS, null))
    fun setMaintItems(prefs: SharedPreferences, items: List<Maintenance.Item>) {
        prefs.edit().putString(AppPrefs.ZRV_MAINT_ITEMS, Maintenance.encodeItems(items)).apply()
    }
    fun maintHistory(prefs: SharedPreferences): List<Maintenance.HistoryEntry> =
        Maintenance.parseHistory(prefs.getString(AppPrefs.ZRV_MAINT_HISTORY, null))
    fun addMaintHistory(prefs: SharedPreferences, entry: Maintenance.HistoryEntry) {
        prefs.edit().putString(AppPrefs.ZRV_MAINT_HISTORY, Maintenance.encodeHistory(maintHistory(prefs) + entry)).apply()
    }

    /**
     * A finished real trip: advance the estimated odometer by its distance and add its raw
     * estimated litres to the calibration total. Demo/replay trips never reach here.
     */
    fun recordTrip(prefs: SharedPreferences, distanceKm: Double, litresRaw: Double) {
        val e = prefs.edit()
        odometer(prefs)?.let { e.putString(AppPrefs.ZRV_ODOMETER, it.advanced(distanceKm).encode()) }
        if (litresRaw > 0) e.putString(AppPrefs.ZRV_FUEL_EST_TOTAL, (estTotalRaw(prefs) + litresRaw).toString())
        e.apply()
    }
}
