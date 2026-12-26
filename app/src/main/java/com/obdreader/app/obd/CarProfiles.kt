package com.obdreader.app.obd

import java.util.Base64

/**
 * Your cars: each car the user adds keeps its own settings, so someone with several cars can swap
 * between them from the home screen. What a car keeps: the car itself (make, year, model, engine),
 * where it was sold new, the protocol setting, a typed-in VIN, the adapter used with it, and its
 * dashboard tiles, graphs, custom readings and Android Auto readings ([KEYS]). Units, styles,
 * alerts and the histories (codes, drives, battery) stay the same for every car; code history is
 * already kept per car by its name.
 *
 * The app's own settings always hold the chosen car's copy, so the rest of the app reads them as it
 * always has. Switching car saves the chosen car's copy into its entry here and puts the other car's
 * copy in its place ([switchTo]). Nothing here talks to a car: it only moves the phone's own settings.
 *
 * Saved as one line per car, `id|nickname|values`, the nickname and values in Base64; the
 * values are lines in the backup file's own setting format ([BackupFile.encodeSetting]), so a restore
 * checks each one with the same rules as the settings themselves.
 */
object CarProfiles {

    /** The list of cars. */
    const val PREF = "car_profiles"
    /** The id of the car the app's settings belong to now. */
    const val ACTIVE = "active_car"
    /** At most this many cars. */
    const val MAX = 20
    /** A nickname's length: it has to fit the switcher's list and the home screen's line. */
    const val MAX_NICKNAME = 20

    /** The settings each car keeps for itself (the names AppPrefs and MainActivity save them under). */
    val OWNERSHIP = setOf(
        "zrv_fillups", "zrv_fill_revisions", "zrv_last_fill_anchor", "zrv_fuel_price", "zrv_fuel_est_total", "zrv_fuel_level_base",
        VehicleSnapshot.KEY, DashRange.KEY, DashRange.DISTANCE, "zrv_fuel_level_anchor_est", "zrv_fuel_reserve_bars", "zrv_odometer",
        "zrv_maint_items", "zrv_maint_history", "zrv_maint_profile", "zrv_oil_calibration",
        "zrv_fuel_coverage_epoch", "zrv_fuel_coverage_anchor", "zrv_fuel_coverage_active",
    )

    fun ambiguousOwnership(all: Map<String, *>): Map<String, Any> =
        if (decode(all[PREF] as? String).size > 1) snapshot(all).filterKeys { it in OWNERSHIP }
        else emptyMap()

    val KEYS: Set<String> = OWNERSHIP + "zrv_fuel_reserve_state" + setOf(
        // The car.
        "car_make", "car_year", "car_model", "car_engine", "car_market",
        "protocol", "last_protocol", "user_vin", "user_vin_car",
        // The adapter used with it (the Bluetooth ones stay on this phone: a backup never carries them).
        "last_type", "last_address", "last_name", "wifi_host", "wifi_port",
        // Its tiles, graphs and readings.
        "dash_slots", "graph_channels", "custom_readings", "car_readings",
    )

    private val ID = Regex("[a-z0-9]{1,40}")

    data class Profile(val id: String, val nickname: String? = null, val values: Map<String, Any> = emptyMap()) {
        val car: VehicleCatalog.Car?
            get() {
                val make = values["car_make"] as? String ?: return null
                val year = values["car_year"] as? Int ?: return null
                if (year <= 0) return null
                return VehicleCatalog.Car(make, year, values["car_model"] as? String, values["car_engine"] as? String)
            }

        /** How the car is named in the list: its nickname, else "2006 Mazda Tribute". */
        val title: String? get() = nickname ?: car?.label

        /** The adapter last used with this car, by name ("OBDLink MX+"), or a Wi-Fi adapter's address. */
        val adapter: String?
            get() = (values["last_name"] as? String)?.takeIf { it.isNotBlank() }
                ?: (values["wifi_host"] as? String)?.takeIf { values["last_type"] == "wifi" }
    }

    data class Garage(val cars: List<Profile>, val active: String?) {
        val current: Profile? get() = cars.firstOrNull { it.id == active }
        val canAdd: Boolean get() = cars.size < MAX
    }

    // ---------- Saving ----------

    private fun b64(s: String) = Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8))
    private fun unb64(s: String): String? = try { String(Base64.getDecoder().decode(s), Charsets.UTF_8) } catch (e: IllegalArgumentException) { null }

    fun encode(cars: List<Profile>): String = cars.take(MAX).joinToString("\n") { p ->
        val values = p.values.filterKeys { it in KEYS }.toSortedMap().entries
            .joinToString("\n") { (k, v) -> BackupFile.encodeSetting(BackupFile.Setting(k, v)) }
        listOf(p.id, b64(p.nickname.orEmpty()), b64(values)).joinToString("|")
    }

    /** The saved list back, skipping anything malformed. Only [KEYS] are kept, as Strings or Ints. */
    fun decode(text: String?): List<Profile> = text.orEmpty().lines().mapNotNull { line ->
        val p = line.split("|")
        if (p.size != 3 || !ID.matches(p[0])) return@mapNotNull null
        val nickname = unb64(p[1])?.let { cleanNickname(it) }
        val values = unb64(p[2])?.lines().orEmpty()
            .mapNotNull { BackupFile.decodeSetting(it) }
            .filter { it.key in KEYS && (it.value is String || it.value is Int) }
            .associate { it.key to it.value }
        Profile(p[0], nickname, values)
    }.distinctBy { it.id }.take(MAX)

    /** A nickname as the app keeps it: letters, digits, spaces and a little punctuation, at most [MAX_NICKNAME] characters. */
    fun cleanNickname(text: String): String? =
        text.filter { it.isLetterOrDigit() || it in " -'.&/" }.replace(Regex("\\s+"), " ").trim().take(MAX_NICKNAME).trim().ifEmpty { null }

    /** The chosen car's settings from the app's settings [all]. */
    fun snapshot(all: Map<String, *>): Map<String, Any> =
        KEYS.mapNotNull { k -> all[k]?.takeIf { it is String || it is Int }?.let { k to it } }.toMap()

    /** A new id not in [taken]. */
    fun newId(taken: Collection<String>, random: java.util.Random = java.util.Random()): String {
        while (true) {
            val id = "c" + java.lang.Long.toString(random.nextLong() and Long.MAX_VALUE, 36).take(10)
            if (id !in taken) return id
        }
    }

    // ---------- Reading the app's settings ----------

    /**
     * The cars, brought up to date with the app's settings [all]: the chosen car's entry takes the
     * settings as they are now. When no car is chosen in the list yet but the app has a car (the first
     * time, or after an older backup was restored), that car joins the list, or becomes the entry
     * that already has the same car. Cars left without a make (an "Add a car" that was never finished)
     * drop off, unless it's the chosen one.
     */
    fun load(all: Map<String, *>, random: java.util.Random = java.util.Random()): Garage {
        var cars = decode(all[PREF] as? String)
        var active = (all[ACTIVE] as? String)?.takeIf { id -> cars.any { it.id == id } }
        val now = snapshot(all)
        if (active != null) {
            cars = cars.map { if (it.id == active) it.copy(values = now) else it }
        } else if (now["car_make"] != null) {
            val label = Profile("x", values = now).car?.label
            val same = cars.firstOrNull { label != null && it.car?.label == label }
            if (same != null) {
                active = same.id
                cars = cars.map { if (it.id == same.id) it.copy(values = now) else it }
            } else {
                val id = newId(cars.map { it.id }, random)
                // A full list makes room by leaving out its oldest car (the first).
                cars = (cars + Profile(id, values = now)).takeLast(MAX)
                active = id
            }
        }
        cars = cars.filter { it.id == active || it.car != null }
        return Garage(cars, active)
    }

    /**
     * Switches to car [id]: the garage afterwards, and the changes to make to the app's settings
     * (a value to save, or null to remove that setting). [garage] must be up to date ([load]).
     */
    fun switchTo(garage: Garage, id: String): Pair<Garage, Map<String, Any?>> {
        val target = garage.cars.firstOrNull { it.id == id } ?: return garage to emptyMap()
        return Garage(garage.cars, id) to KEYS.associateWith { target.values[it] }
    }

    /** Adds an empty car (for "Add a car") and switches to it, so the car sheet fills it in. Null when the list is full. */
    fun addCar(garage: Garage, random: java.util.Random = java.util.Random()): Pair<Garage, Map<String, Any?>>? {
        if (!garage.canAdd) return null
        val id = newId(garage.cars.map { it.id }, random)
        return switchTo(Garage(garage.cars + Profile(id), garage.active), id)
    }

    /**
     * Removes car [id]. Removing the chosen car switches to the next one in the list (or to none),
     * so the changes to the app's settings come back as for [switchTo].
     */
    fun remove(garage: Garage, id: String): Pair<Garage, Map<String, Any?>> {
        val left = garage.cars.filter { it.id != id }
        if (id != garage.active) return Garage(left, garage.active) to emptyMap()
        val next = left.firstOrNull() ?: return Garage(left, null) to KEYS.associateWith { null }
        return switchTo(Garage(left, garage.active), next.id)
    }

    fun rename(garage: Garage, id: String, nickname: String?): Garage =
        garage.copy(cars = garage.cars.map { if (it.id == id) it.copy(nickname = nickname?.let { n -> cleanNickname(n) }) else it })

    // ---------- Backups ----------

    /**
     * The list as a backup carries it: each value checked with the backup's own rules (so the
     * Bluetooth adapter, which a backup never carries, is left out), and the VIN only when the user
     * chose to include it.
     */
    fun forBackup(text: String?, includeVin: Boolean): String = encode(decode(text).map { p ->
        p.copy(values = p.values.filterKeys { includeVin || it !in BackupFile.VIN_KEYS }
            .mapNotNull { (k, v) -> BackupFile.check(k, v)?.let { k to it } }.toMap())
    })

    /** Whether any car in the list carries a VIN. */
    fun hasVin(text: String?): Boolean = decode(text).any { p -> BackupFile.VIN_KEYS.any { it in p.values } }

    /**
     * The phone's list joined with a backup's: the backup's cars, each keeping this phone's own
     * adapter for the same car (a backup doesn't carry it), then the phone's cars the backup doesn't have.
     * Past [MAX] cars, the phone's own cars are kept and the backup's last ones are left out, so a
     * restore never loses a car that's only on this phone.
     */
    fun merge(phone: String?, backup: String): String {
        val mine = decode(phone)
        val theirs = decode(backup)
        val onlyMine = mine.filter { m -> theirs.none { it.id == m.id } }
        val joined = theirs.map { b ->
            val same = mine.firstOrNull { it.id == b.id && it.car?.label == b.car?.label }
            if (same == null) b else b.copy(values = same.values.filterKeys { !BackupFile.isBackedUp(it) ||
                (it in OWNERSHIP && b.values.keys.none { key -> key in OWNERSHIP }) } + b.values)
        }.take((MAX - onlyMine.size).coerceAtLeast(0)) + onlyMine
        return encode(joined.take(MAX))
    }

    /** After a restore with a list of cars: the settings a backup can't carry (the Bluetooth adapter), taken from the chosen car's entry. */
    fun localSettings(garage: Garage): Map<String, Any?> {
        val car = garage.current ?: return emptyMap()
        return KEYS.filter { !BackupFile.isBackedUp(it) }.associateWith { car.values[it] }
    }
}
