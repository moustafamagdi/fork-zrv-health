package com.obdreader.app.session

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.obdreader.app.HomeActivity
import com.obdreader.app.R
import com.obdreader.app.obd.Pids
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Keeps the app alive while connected to the car (screen off, phone in a pocket,
 * Android Auto in front), and shows a notification with live readings and a
 * Disconnect button.
 */
class ObdConnectionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lastUpdate = 0L
    private var lastPhase: ObdSession.Phase? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        DriveScorer.start(applicationContext)
        CrashCatcher.install(this)
        createChannel()
        // Started with startForegroundService, this service must call startForeground: if it stops
        // without doing so, Android closes the whole app ("did not then call startForeground"). So
        // when the full type is refused (location needs its permission while the app is on screen),
        // it tries again as a plain connected-device service, which needs nothing more.
        if (!goForeground(foregroundType()) && (foregroundType() == plainType() || !goForeground(plainType()))) {
            // Refused both ways. The connection still works while the app or Android Auto is open.
            stopSelf()
            return
        }
        running = true

        scope.launch {
            val card=com.obdreader.app.obd.ConnectionCard()
            ObdSession.state.collect { s ->
                // Nothing left to keep running (disconnected, not recording a route): stop, rather
                // than leave a "Disconnected" notification behind that the app no longer owns.
                if (idle()) { finish(); return@collect }
                val now = SystemClock.elapsedRealtime()
                val pending=waitingForData(s)
                val changed=card.changed(pending)
                if (changed || (!pending && (s.phase != lastPhase || now - lastUpdate > 2000))) {
                    lastPhase = s.phase
                    lastUpdate = now
                    getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, build(s))
                }
            }
        }
    }

    /** Shows the notification and makes this a foreground service of [type]; false if Android refused. */
    private fun goForeground(type: Int): Boolean = try {
        ServiceCompat.startForeground(this, NOTIFICATION_ID, build(ObdSession.state.value), type)
        true
    } catch (e: RuntimeException) {
        android.util.Log.w("OBD2Service", "foreground refused (type $type): ${e.javaClass.simpleName}: ${e.message?.take(120)}")
        false
    }

    private fun plainType(): Int = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) 0 else ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE

    /** Connected device, plus location only while a recorded drive is saving its route. */
    private fun foregroundType(): Int {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return 0
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        if (LocationFeed.running) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        return type
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            ObdSession.disconnect()
            // Tapped on a notification left over from an earlier connection, or the connection
            // was already down: there's nothing to disconnect, so just take the notification away.
            if (idle()) finish()
        } else if (idle()) finish()
        else if (LocationFeed.running) {
            // A drive started recording its route: keep the location going with the screen off.
            goForeground(foregroundType())
        }
        return START_NOT_STICKY
    }

    /** The app was swiped away from Recents: stop, unless Android Auto is showing it. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        AppClose.closed(applicationContext)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        // A refresh posted just as the service was stopping would otherwise stay on screen
        // as an ordinary notification, with a Disconnect button that does nothing.
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        super.onDestroy()
    }

    /** True when there's no connection (or attempt) and no route being recorded. */
    private fun idle(): Boolean = !ObdSession.isActive && !LocationFeed.running

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        stopSelf()
    }

    private fun waitingForData(s: ObdSession.State):Boolean =
        LinkJournal.waiting && s.title!="Bluetooth off" && s.title!="Motion retry limit" &&
            !s.detail.startsWith("Battery ") && s.phase in setOf(ObdSession.Phase.WAITING,
                ObdSession.Phase.CONNECTING,ObdSession.Phase.CONNECTED)

    private fun build(s: ObdSession.State): Notification {
        val pending=waitingForData(s)
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ObdConnectionService::class.java).setAction(ACTION_DISCONNECT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(if(pending) "ZR-V Health" else s.title)
            .setContentText(when {
                pending -> AppLanguage.t("في انتظار قراءات السيارة","Waiting for vehicle data")
                s.isConnected -> liveSummary(s)
                else -> s.detail
            })
            .setShowWhen(false)
            .setContentIntent(open)
            .addAction(R.drawable.ic_close, "Disconnect", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    private fun liveSummary(s: ObdSession.State): String {
        fun v(hex: String, unit: String) = s.readings[hex]?.let { String.format(Locale.US, "%,.0f %s", com.obdreader.app.obd.Units.value(hex, it), unit) }
        return listOfNotNull(
            v(Pids.dashboard.first { it.number == Pids.RPM }.hex, "rpm"),
            v(Pids.dashboard.first { it.number == Pids.SPEED }.hex, com.obdreader.app.obd.Units.speedUnit),
            v("05", "${com.obdreader.app.obd.Units.temperatureUnit} coolant"),
        ).joinToString(" · ").ifEmpty { "Reading live data…" }
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Car connection", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Shown while the app is connected to your car"
        }
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "connection"
        private const val NOTIFICATION_ID = 1
        private const val ACTION_DISCONNECT = "com.obdreader.app.DISCONNECT"

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, ObdConnectionService::class.java))
            } catch (e: Exception) {
                // Android may refuse when the app is in the background (for example started from the car).
                // The connection still works while the app stays open in Android Auto.
            }
        }

        /**
         * True once the service is up and in the foreground. Until then it isn't stopped from
         * outside: stopping a service Android is still starting with startForegroundService, before it
         * could call startForeground, closes the whole app. It stops itself instead, straight after
         * going foreground, when it finds nothing left to do (a connection that failed at once).
         */
        @Volatile private var running = false

        fun stop(context: Context) {
            if (!running) return
            context.stopService(Intent(context, ObdConnectionService::class.java))
        }
    }
}
