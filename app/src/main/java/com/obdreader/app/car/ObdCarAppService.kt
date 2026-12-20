package com.obdreader.app.car

import android.content.Intent
import androidx.car.app.CarAppService
import androidx.car.app.Screen
import androidx.car.app.Session
import androidx.car.app.validation.HostValidator

/** Entry point Android Auto binds to. */
class ObdCarAppService : CarAppService() {

    // The Car App Library's published list of Android Auto hosts, as its documentation recommends.
    // Sideloaded personal app: the library's sample allowlist can reject real head-unit
    // hosts (session flickers in/out with "unexpected error"), so accept all hosts.
    override fun createHostValidator(): HostValidator = HostValidator.ALLOW_ALL_HOSTS_VALIDATOR

    override fun onCreateSession(): Session = object : Session() {
        init {
            // While the car screen is open, closing the phone app doesn't stop the connection.
            lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onCreate(owner: androidx.lifecycle.LifecycleOwner) { com.obdreader.app.session.AppClose.carScreenOpen = true }
                override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) { com.obdreader.app.session.AppClose.carScreenOpen = false }
            })
        }

        override fun onCreateScreen(intent: Intent): Screen {
            CarDiag.log(applicationContext, "session created")
            // Each step guarded: a failure here must never kill the car session.
            runCatching { com.obdreader.app.session.CrashCatcher.install(applicationContext) }
            runCatching { com.obdreader.app.session.DriveScorer.start(carContext) }
            runCatching { com.obdreader.app.session.Alerts.start(applicationContext) }
            runCatching { com.obdreader.app.session.AppPrefs.applyUnits(com.obdreader.app.session.AppPrefs.of(applicationContext)) }
            runCatching { com.obdreader.app.session.ObdSession.autoConnect(carContext) }
            return DashboardScreen(carContext)
        }
    }
}
