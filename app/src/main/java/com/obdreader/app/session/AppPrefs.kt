package com.obdreader.app.session

import android.content.Context
import android.content.SharedPreferences
import com.obdreader.app.obd.VehicleCatalog

/** Settings shared by the phone screens, the car screen and the background connection. */
object AppPrefs {
    const val FILE = "obd_reader"

    const val THEME = "theme"
    /** Day and night switching ([com.obdreader.app.obd.DayNight.Mode]) and the two styles it switches between. */
    const val STYLE_AUTO = "style_auto"
    const val STYLE_DAY = "style_day"
    const val STYLE_NIGHT = "style_night"
    const val APP_ICON = "app_icon"
    const val PROTOCOL = "protocol"
    const val LAST_PROTOCOL = "last_protocol"
    const val CAR_MAKE = "car_make"
    const val CAR_YEAR = "car_year"
    const val CAR_MODEL = "car_model"
    const val CAR_ENGINE = "car_engine"
    const val LAST_TYPE = "last_type"
    const val LAST_ADDRESS = "last_address"
    const val LAST_NAME = "last_name"
    const val HOST = "wifi_host"
    const val PORT = "wifi_port"
    const val AUTO_RECONNECT = "auto_reconnect"
    /** "Faster live data": tell the adapter how many answers to expect on CAN cars ([com.obdreader.app.obd.ElmClient.fasterLiveData]). Off unless turned on. */
    const val FASTER_LIVE_DATA = "faster_live_data"
    const val ALERTS = "alerts"
    const val UNITS_MPH = "units_mph"
    const val UNITS_FAHRENHEIT = "units_fahrenheit"
    const val UNITS_PRESSURE = "units_pressure"
    /** The four Android Auto readings next to speed and engine speed (see CarReadings). */
    const val CAR_READINGS = "car_readings"
    /** Where the car was sold new (a Market name); absent means worked out from the phone's country. */
    const val MARKET = "car_market"
    const val USER_VIN = "user_vin"
    /** Battery checks at engine start (time, resting and cranking voltage): no location. */
    const val BATTERY_CHECKS = "battery_checks"
    /** "Watch the battery while the car is off": off unless the user turns it on. */
    const val BATTERY_WATCH = "battery_watch"
    /** The last night's battery readings (time and voltage only) and when the car was switched off. */
    const val BATTERY_NIGHT = "battery_night"
    const val BATTERY_NIGHT_OFF = "battery_night_off"
    const val USER_VIN_CAR = "user_vin_car"
    /** Every trouble code seen, per car ([com.obdreader.app.obd.CodeHistory]). */
    const val CODE_HISTORY = "code_history"
    /** How much of the VIN to show and share ([com.obdreader.app.obd.VinPrivacy]). */
    const val VIN_PRIVACY = "vin_privacy"
    /** "Record car replies": saves each connection's requests and replies ([com.obdreader.app.obd.ReplyRecording]). Off unless turned on. */
    const val RECORD_REPLIES = "record_replies"
    /** How the phone sits in its mount (two directions in the phone's own axes, for g-force), kept for the next drive. Not in the app's own backup file (it's this phone's); Android's device backup carries it like the other settings, which is harmless. */
    const val GFORCE_MOUNT = "gforce_mount"
    /** The compass strip across the top of the Dashboard: on unless the user turns it off. */
    const val COMPASS_STRIP = "compass_strip"
    /**
     * The user chose "Save route" for recorded drives. Kept apart from the location permission, which
     * the compass strip can ask for too: allowing location for the strip doesn't start saving routes.
     * This phone's own choice: it's kept in its own file ([ROUTE_FILE]), which neither the app's backup
     * file nor Android's backup or move to a new phone carries (res/xml/backup_rules.xml and
     * data_extraction_rules.xml), so a new phone asks again.
     */
    /** ZR-V Health v2: fuel price (SAR/litre, user-entered), fill-ups, cumulative raw estimated litres, estimated odometer, maintenance items/history. */
    const val ZRV_FUEL_PRICE = "zrv_fuel_price"
    const val ZRV_FILLUPS = "zrv_fillups"
    const val ZRV_FUEL_EST_TOTAL = "zrv_fuel_est_total"
    const val ZRV_ODOMETER = "zrv_odometer"
    const val ZRV_MAINT_ITEMS = "zrv_maint_items"
    const val ZRV_MAINT_HISTORY = "zrv_maint_history"
    const val ZRV_MAINT_PROFILE = "zrv_maint_profile"
    const val ZRV_OIL_CALIBRATION = "zrv_oil_calibration"
    /** ZR-V Health experimental Honda probe: the last run's full log text and when it ran. */
    const val ZRV_PROBE_LOG = "zrv_probe_log"
    const val ZRV_PROBE_AT = "zrv_probe_at"
    /** ZR-V Health telemetry opt-in (default OFF) + anonymous per-install UUID. */
    const val ZRV_TELEMETRY_OPTIN = "zrv_telemetry_optin"
    /** Answering module addresses from the last address search, per car label suffix. */
    const val MODULE_SCAN_CACHE = "module_scan_cache_"
    const val ZRV_INSTALL_ID = "zrv_install_id"
    // Earlier versions also wrote route_yes from permission alone. Require a fresh choice.
    const val ROUTE_YES = "route_explicit_v2"
    const val AUTO_RECORD = "auto_record"
    const val ROUTE_FILE = "obd_reader_route"

    /** Where [ROUTE_YES] is kept. */
    fun route(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(ROUTE_FILE, Context.MODE_PRIVATE)

    const val TYPE_CLASSIC = "classic"
    const val TYPE_BLE = "ble"
    const val TYPE_WIFI = "wifi"
    const val DEFAULT_HOST = "192.168.0.10"
    const val DEFAULT_PORT = 35000

    fun of(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** "Reconnect automatically": on unless the user turns it off. */
    fun autoReconnect(prefs: SharedPreferences): Boolean = prefs.getBoolean(AUTO_RECONNECT, true)

    fun fasterLiveData(prefs: SharedPreferences): Boolean = prefs.getBoolean(FASTER_LIVE_DATA, false)

    fun compassStrip(prefs: SharedPreferences): Boolean = prefs.getBoolean(COMPASS_STRIP, true)

    fun recordReplies(prefs: SharedPreferences): Boolean = prefs.getBoolean(RECORD_REPLIES, false)

    fun alerts(prefs: SharedPreferences): Boolean = prefs.getBoolean(ALERTS, true)

    fun batteryWatch(prefs: SharedPreferences): Boolean = prefs.getBoolean(BATTERY_WATCH, false)

    /** Loads the chosen units (km/h or mph, °C or °F) for display. */
    fun applyUnits(prefs: SharedPreferences) {
        com.obdreader.app.obd.Units.mph = mph(prefs)
        com.obdreader.app.obd.Units.fahrenheit = fahrenheit(prefs)
        com.obdreader.app.obd.Units.pressure = pressure(prefs)
        com.obdreader.app.obd.Market.current = market(prefs)
    }

    /** The chosen units, or until one is chosen, what the phone's country uses. */
    fun mph(prefs: SharedPreferences): Boolean = prefs.getBoolean(UNITS_MPH, false) // ZR-V Health: metric by default
    fun fahrenheit(prefs: SharedPreferences): Boolean = prefs.getBoolean(UNITS_FAHRENHEIT, false) // ZR-V Health: metric by default
    fun pressure(prefs: SharedPreferences): com.obdreader.app.obd.Units.Pressure =
        prefs.getString(UNITS_PRESSURE, null)?.let { com.obdreader.app.obd.Units.Pressure.from(it) } ?: com.obdreader.app.obd.Units.Pressure.KPA // ZR-V Health: metric by default

    /** The phone's country, from its region setting. */
    fun phoneCountry(): String? = java.util.Locale.getDefault().country.takeIf { it.isNotEmpty() }

    /** The saved market, or the one for the phone's country. */
    fun market(prefs: SharedPreferences): com.obdreader.app.obd.Market =
        com.obdreader.app.obd.Market.byName(prefs.getString(MARKET, null)) ?: com.obdreader.app.obd.Market.OTHER // ZR-V Health: Saudi-market car by default

    /** ZR-V Health: the car this fork is built for, until the user picks another in the car sheet. */
    val DEFAULT_CAR = VehicleCatalog.Car("Honda", 2025, "ZR-V", "1.5 turbo")

    fun savedCar(prefs: SharedPreferences): VehicleCatalog.Car? {
        val make = prefs.getString(CAR_MAKE, null) ?: return DEFAULT_CAR
        val year = prefs.getInt(CAR_YEAR, 0).takeIf { it > 0 } ?: return DEFAULT_CAR
        return VehicleCatalog.Car(make, year, prefs.getString(CAR_MODEL, null), prefs.getString(CAR_ENGINE, null))
    }

    /**
     * The VIN the user typed in from their VIN plate, if any. It belongs to the car that was chosen
     * when it was entered, so choosing a different car stops using it.
     */
    fun userVin(prefs: SharedPreferences): String? {
        val vin = prefs.getString(USER_VIN, null) ?: return null
        val car = savedCar(prefs)?.label
        return if (car == prefs.getString(USER_VIN_CAR, null)) vin else null
    }

    fun vinPrivacy(prefs: SharedPreferences): com.obdreader.app.obd.VinPrivacy.Mode =
        com.obdreader.app.obd.VinPrivacy.of(prefs.getString(VIN_PRIVACY, null))

    fun setUserVin(prefs: SharedPreferences, vin: String?) {
        if (vin == null) prefs.edit().remove(USER_VIN).remove(USER_VIN_CAR).apply()
        else prefs.edit().putString(USER_VIN, vin).putString(USER_VIN_CAR, savedCar(prefs)?.label).apply()
    }
}
