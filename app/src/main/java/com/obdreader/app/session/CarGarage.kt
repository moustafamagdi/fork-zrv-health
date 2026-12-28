package com.obdreader.app.session

import android.content.SharedPreferences
import com.obdreader.app.obd.CarProfiles

/**
 * Your cars on the phone: reads and saves [CarProfiles] in the app's settings, and swaps the
 * chosen car's settings in and out. Only the phone's own settings change; nothing is sent anywhere.
 */
object CarGarage {
    private const val MIGRATED = "ownership_migrated_v1"
    const val UNASSIGNED = "ownership_unassigned_v1"

    @Synchronized fun prepareOwnership(prefs: SharedPreferences) {
        if (prefs.getBoolean(MIGRATED, false)) return
        val legacy = CarProfiles.ambiguousOwnership(prefs.all)
        val edit = prefs.edit()
        if (legacy.isNotEmpty()) {
            edit.putString(UNASSIGNED, CarProfiles.encode(listOf(CarProfiles.Profile("legacy", values = legacy))))
            legacy.keys.forEach { edit.remove(it) }
            edit.remove("zrv_fuel_reserve_state")
        }
        edit.putBoolean(MIGRATED, true).commit()
    }

    @Synchronized fun assignLegacy(prefs: SharedPreferences, id: String) {
        if (prefs.getString(CarProfiles.ACTIVE, null) != id || CarProfiles.OWNERSHIP.any { prefs.contains(it) }) return
        val data = CarProfiles.decode(prefs.getString(UNASSIGNED, null)).singleOrNull() ?: return
        val garage = load(prefs)
        if (garage.current?.id == id) save(prefs, garage, data.values + (UNASSIGNED to null))
    }


    /** The cars, brought up to date with the settings as they are now (and saved that way). */
    fun load(prefs: SharedPreferences): CarProfiles.Garage {
        prepareOwnership(prefs)
        val garage = CarProfiles.load(prefs.all)
        save(prefs, garage)
        return garage
    }

    private fun save(prefs: SharedPreferences, garage: CarProfiles.Garage, changes: Map<String, Any?> = emptyMap()): Boolean {
        if (ZrvStore.pending(prefs)) return false
        val encoded = CarProfiles.encode(garage.cars).takeIf { garage.cars.isNotEmpty() }
        if (changes.isEmpty() && prefs.getString(CarProfiles.PREF, null) == encoded &&
            prefs.getString(CarProfiles.ACTIVE, null) == garage.active) return true
        val edit = prefs.edit()
        if (encoded == null) edit.remove(CarProfiles.PREF) else edit.putString(CarProfiles.PREF, encoded)
        if (garage.active == null) edit.remove(CarProfiles.ACTIVE) else edit.putString(CarProfiles.ACTIVE, garage.active)
        for ((k, v) in changes) when (v) {
            null -> edit.remove(k)
            is String -> edit.putString(k, v)
            is Int -> edit.putInt(k, v)
        }
        // One write, straight away: the screen is rebuilt from these settings right after.
        return edit.commit().also { if (!it) android.util.Log.w("ZrvGarage", "Vehicle profile change was not saved") }
    }

    /** Makes car [id] the chosen one. */
    fun switchTo(prefs: SharedPreferences, id: String) {
        val (garage, changes) = CarProfiles.switchTo(load(prefs), id)
        save(prefs, garage, changes)
    }

    /** Starts a new, empty car and makes it the chosen one, ready for the car sheet. False when the list is already full. */
    fun addCar(prefs: SharedPreferences): Boolean {
        val (garage, changes) = CarProfiles.addCar(load(prefs)) ?: return false
        return save(prefs, garage, changes)
    }

    fun remove(prefs: SharedPreferences, id: String) {
        val (garage, changes) = CarProfiles.remove(load(prefs), id)
        save(prefs, garage, changes)
    }

    fun rename(prefs: SharedPreferences, id: String, nickname: String?) {
        save(prefs, CarProfiles.rename(load(prefs), id, nickname))
    }

    /**
     * After a restore: brings the list up to date with the restored settings. When the backup had
     * a list of cars, the chosen car's Bluetooth adapter (which a backup doesn't carry) comes from
     * this phone's entry for it, so Connect goes to that car's own adapter.
     */
    fun afterRestore(prefs: SharedPreferences, backupHadCars: Boolean) {
        val restored = CarProfiles.decode(prefs.getString(CarProfiles.PREF, null))
        val active = prefs.getString(CarProfiles.ACTIVE, null)
        if (backupHadCars) {
            val local = CarProfiles.localSettings(CarProfiles.Garage(restored, active))
            if (local.isNotEmpty()) save(prefs, CarProfiles.Garage(restored, active), local)
        }
        load(prefs)
    }
}
