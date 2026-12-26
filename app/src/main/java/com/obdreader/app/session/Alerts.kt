package com.obdreader.app.session

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.car.app.notification.CarAppExtender
import androidx.car.app.notification.CarNotificationManager
import androidx.core.app.NotificationCompat
import com.obdreader.app.HomeActivity
import com.obdreader.app.R
import com.obdreader.app.obd.AlertRules
import com.obdreader.app.obd.SignalWatch
import com.obdreader.app.obd.VehicleSnapshot
import com.obdreader.app.obd.DtcLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Warns the driver with a sound and vibration when something needs attention while driving:
 * the engine running hot, the battery not charging (or overcharging), or a new trouble code.
 * Alerts go out as high-priority notifications, which Android Auto shows on the car's screen
 * too. They can be switched off under Diagnostics → Alerts.
 */
object Alerts {

    private val rules = AlertRules()
    val activeWarning get() = rules.activeWarning
    private var started = false
    private var lastCheck = 0L

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        AppPrefs.applyUnits(AppPrefs.of(app))
        createChannel(app)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope.launch {
            val prefs = AppPrefs.of(app)
            var watch = SignalWatch()
            var recording: String? = null
            var savedAt = 0L
            var owner: String? = null
            while (true) {
                kotlinx.coroutines.delay(1000)
                val state = ObdSession.state.value
                val car = prefs.getString(com.obdreader.app.obd.CarProfiles.ACTIVE,null)
                if (!state.isConnected || state.isDemo || ObdSession.sensorsPaused) {
                    recording = null
                    savedAt = 0
                    continue
                }
                val now = SystemClock.elapsedRealtime()
                fun fresh(pid: String): Double? {
                    val ts = state.sampledAt[pid] ?: return null
                    return state.readings[pid]?.takeIf { it.isFinite() && now-ts in 0..15000L }
                }
                val v = VehicleSnapshot(System.currentTimeMillis(),fresh("05") ?: fresh("67"),
                    ObdSession.freshCvt(),fresh("5C"),ObdSession.trustedVoltage(mapOf(
                        "42" to fresh("42"),ObdSession.VOLTAGE_KEY to fresh(ObdSession.VOLTAGE_KEY))),
                    fresh("0D"),fresh("0C"))
                val signals = listOf("RPM" to v.rpm,"km/h" to v.speed,
                    AppLanguage.t("مياه التبريد","Coolant") to v.coolant,"CVT" to v.cvt,
                    AppLanguage.t("زيت المحرك","Engine oil") to v.oil)
                    .filter { it.second != null }.map { it.first }.toSet()
                if (signals.isNotEmpty() && (savedAt == 0L || owner != car || now-savedAt >= 5000L)) {
                    prefs.edit().putString(VehicleSnapshot.KEY,v.encode()).apply()
                    savedAt = now
                    owner = car
                }
                val file = LogRecorder.active.value?.file?.name
                if (recording != file) { watch = SignalWatch(); recording = file }
                if (file == null) continue
                val missing = watch.check(now,signals)
                if (missing.isNotEmpty()) notify(app,AlertRules.Alert(AlertRules.Kind.SIGNAL_GAP,
                    AppLanguage.t("انقطاع قراءات أثناء التسجيل","Recording signal gap"),
                    missing.joinToString(" · ") + AppLanguage.t(" · لم تصل قراءة حديثة"," · No recent reading")))
            }
        }
        scope.launch {
            var last: ObdSession.Phase? = null
            var lastCodes: ObdSession.Codes? = null
            ObdSession.state.collect { s ->
                if (s.phase == ObdSession.Phase.CONNECTING && (last == null || last == ObdSession.Phase.IDLE || last == ObdSession.Phase.ERROR)) {
                    rules.reset(); lastCodes = null
                }
                last = s.phase
                if (!s.isConnected || s.isDemo || ObdSession.sensorsPaused) { rules.reset(); return@collect }
                val codes = s.codes
                if (codes != null && codes != lastCodes) {
                    lastCodes = codes
                    val make = ObdSession.carMake(app)
                    val year = ObdSession.carYear(app)
                    val model = ObdSession.carModel(app)
                    val engine = ObdSession.carEngine(app)
                    rules.codes(codes.stored + codes.pending) { DtcLibrary.title(it, make, year, model, engine) }.forEach { notify(app, it) }
                }
                // Readings arrive many times a second; once a second is plenty for these.
                val now = SystemClock.elapsedRealtime()
                if (now - lastCheck < 1000) return@collect
                lastCheck = now
                val fresh = s.readings.filterKeys { key -> s.sampledAt[key]?.let { now - it in 0..15_000L } == true }
                    .filterValues { it?.isFinite() == true }
                val coolantKey = if (fresh["05"] != null) "05" else "67"
                val voltageKey = if (fresh["42"]?.let { it in 8.0..16.0 } == true) "42" else ObdSession.VOLTAGE_KEY
                rules.readings(now, fresh["0C"], fresh[coolantKey], fresh["5C"], ObdSession.trustedVoltage(fresh),
                    s.sampledAt["0C"], s.sampledAt[coolantKey], s.sampledAt["5C"], s.sampledAt[voltageKey]).forEach { notify(app, it) }
                if (!s.isDemo) checkFuelReserve(app)
            }
        }
    }

    /** Once per state change: warn before the fuel reserve is touched, and again inside it. */
    private fun checkFuelReserve(app: android.content.Context) {
        val prefs = AppPrefs.of(app)
        val ranges = ZrvStore.snapshot(prefs)?.ranges ?: return
        val last = prefs.getString("zrv_fuel_reserve_state", null)
        if (ranges.state.name == last) return
        prefs.edit().putString("zrv_fuel_reserve_state", ranges.state.name).apply()
        val ar = AppLanguage.isArabic(app)
        when (ranges.state) {
            com.obdreader.app.obd.FuelReserve.State.APPROACHING -> notify(app, AlertRules.Alert(
                AlertRules.Kind.FUEL_RESERVE,
                if (ar) "فول قبل الاحتياطي" else "Refuel before the reserve",
                if (ar) "فاضل حوالي ${ranges.usableRangeKm.toInt()} كم وتدخل احتياطي البنزين (${ranges.reserveBars} شرطة). فول قبل ما تلمسه."
                else "About ${ranges.usableRangeKm.toInt()} km until the fuel reserve (${ranges.reserveBars} bars). Refuel before touching it."))
            com.obdreader.app.obd.FuelReserve.State.IN_RESERVE -> notify(app, AlertRules.Alert(
                AlertRules.Kind.FUEL_RESERVE,
                if (ar) "دخلت احتياطي البنزين" else "Into the fuel reserve",
                if (ar) "المستوى التقديري وصل للاحتياطي. فول دلوقتي."
                else "Estimated level has reached the reserve. Refuel now."))
            com.obdreader.app.obd.FuelReserve.State.OK -> {}
        }
    }

    @android.annotation.SuppressLint("MissingPermission") // checked just below
    private fun notify(context: Context, alert: AlertRules.Alert) {
        if (!AppPrefs.alerts(AppPrefs.of(context))) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return
        val quiet = alert.kind == AlertRules.Kind.NEW_CODE
        val open = PendingIntent.getActivity(
            context, 10 + alert.kind.ordinal,
            Intent(context, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP).apply { if (quiet) putExtra(EXTRA_SHOW_CODES, true) },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        if (quiet) {
            // A new trouble code isn't an emergency: a quiet notification (no sound, vibration or pop-up,
            // on the phone or the car's screen) that waits in the notification list until you look.
            val b = NotificationCompat.Builder(context, CODES_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(alert.title)
                .setContentText(alert.text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setSilent(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .setContentIntent(open)
                .extend(CarAppExtender.Builder().setContentTitle(alert.title).setContentText(alert.text).setContentIntent(open)
                    .setImportance(androidx.core.app.NotificationManagerCompat.IMPORTANCE_LOW).build())
            try {
                CarNotificationManager.from(context).notify(NOTIFICATION_BASE + 600 + (alert.code?.hashCode()?.mod(100) ?: 0), b)
                android.util.Log.i("OBD2Alerts", "new code ${alert.code}: quiet notification")
            } catch (e: SecurityException) {
            }
            return
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(alert.text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(open)
            // Android Auto shows it as a heads-up card on the car's screen.
            .extend(CarAppExtender.Builder().setContentTitle(alert.title).setContentText(alert.text).setContentIntent(open).build())
        val id = NOTIFICATION_BASE + alert.kind.ordinal * 100 + (alert.code?.hashCode()?.mod(100) ?: 0)
        try {
            CarNotificationManager.from(context).notify(id, builder)
        } catch (e: SecurityException) {
            // Notifications not allowed: nothing more to do.
        }
    }

    private fun createChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, "Driving alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Engine running hot, oil hot and battery not charging"
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 300, 150, 300)
        }
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CODES_CHANNEL_ID, "New trouble codes", NotificationManager.IMPORTANCE_LOW).apply {
                description = "A quiet note when the car reports a new trouble code while you drive"
                enableVibration(false); setSound(null, null)
            },
        )
    }

    private const val CHANNEL_ID = "alerts"
    private const val CODES_CHANNEL_ID = "new_codes"

    /** Opens the app on Diagnostics, where the new code is listed. */
    const val EXTRA_SHOW_CODES = "show_codes"
    private const val NOTIFICATION_BASE = 1000
}
