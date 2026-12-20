package com.obdreader.app

import android.Manifest
import android.view.View
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.materialswitch.MaterialSwitch
import com.obdreader.app.session.AppPrefs
import com.obdreader.app.session.HeadingFeed
import com.obdreader.app.ui.CompassStripView
import com.obdreader.app.ui.panelBackground
import kotlinx.coroutines.launch

// The compass strip under the Dashboard's title, its setting and its sheet.
// Split out of MainActivity to keep it a readable size; these run on the activity like its own functions.

/** Shows or hides the strip, wires its setting, and draws whatever heading the feed has. */
internal fun MainActivity.setupCompass() {
    val strip = findViewById<CompassStripView>(R.id.compassStrip)
    strip.visibility = if (AppPrefs.compassStrip(prefs) && advancedUi()) View.VISIBLE else View.GONE
    strip.setOnClickListener { showCompassSheet() }
    findViewById<MaterialSwitch>(R.id.compassSwitch).apply {
        isChecked = AppPrefs.compassStrip(prefs)
        setOnCheckedChangeListener { _, on -> setCompassStrip(on) }
    }
    findViewById<View>(R.id.compassRow).apply {
        background = panelBackground()
        setOnClickListener { findViewById<MaterialSwitch>(R.id.compassSwitch).toggle() }
        readAsSwitch(findViewById(R.id.compassSwitch))
    }
    lifecycleScope.launch {
        repeatOnLifecycle(Lifecycle.State.STARTED) {
            HeadingFeed.reading.collect { strip.set(it) }
        }
    }
}

/** Turns the strip on or off, from its setting or its sheet. */
internal fun MainActivity.setCompassStrip(on: Boolean) {
    if (AppPrefs.compassStrip(prefs) == on) return
    prefs.edit().putBoolean(AppPrefs.COMPASS_STRIP, on).apply()
    findViewById<View>(R.id.compassStrip).visibility = if (on && advancedUi()) View.VISIBLE else View.GONE
    findViewById<MaterialSwitch>(R.id.compassSwitch).let { if (it.isChecked != on) it.isChecked = on }
    android.util.Log.i("OBD2Compass", "strip: ${if (on) "on" else "off"}")
    updateCompassFeed()
    // Sideways, the main dial is sized to the height left under the title and the strip.
    if (landscape) fitHero()
}

/**
 * The heading runs only while it can be seen: this screen started, the strip on, the Dashboard
 * showing, and not shrunk to the floating window. [onScreen] is false from onStop.
 */
internal fun MainActivity.updateCompassFeed(onScreen: Boolean = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
    val want = onScreen && AppPrefs.compassStrip(prefs) &&
        pageDashboard.visibility == View.VISIBLE && !isInPictureInPictureMode
    HeadingFeed.want(this, compassOwner, want)
}

/** Tapping the strip: what it shows and where from, location for GPS, and a way to hide it. */
internal fun MainActivity.showCompassSheet() {
    choiceSheet(getString(R.string.compass_title)) { body, sheet ->
        sheetNote(body, getString(R.string.compass_about))
        if (!HeadingFeed.hasCompass(this)) sheetNote(body, getString(R.string.compass_no_sensor))
        if (HeadingFeed.permitted(this)) {
            sheetNote(body, getString(R.string.compass_gps_on))
        } else {
            sheetNote(body, getString(R.string.compass_gps_off))
            sheetStackedButtons(body, listOf(getString(R.string.compass_allow) to {
                sheet.dismiss()
                compassPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            }))
        }
        sheetSwitch(body, getString(R.string.compass_show), AppPrefs.compassStrip(prefs)) { on ->
            setCompassStrip(on)
            if (!on) sheet.dismiss()
        }
    }
}

/**
 * Diagnostics → Car and connection → Save routes of recorded drives: the "Save route" choice made
 * when recording, shown and changed here. On only while location is allowed too. Turning it on asks
 * for location if needed; turning it off doesn't touch the permission, so the compass keeps GPS.
 */
internal fun MainActivity.setupRouteSetting() {
    val switch = findViewById<MaterialSwitch>(R.id.routeSwitch)
    showRouteSetting()
    switch.setOnCheckedChangeListener { _, on ->
        if (on == routeSaving()) return@setOnCheckedChangeListener
        if (!on) AppPrefs.route(this).edit().putBoolean(AppPrefs.ROUTE_YES, false).apply()
        else if (com.obdreader.app.session.LocationFeed.permitted(this)) AppPrefs.route(this).edit().putBoolean(AppPrefs.ROUTE_YES, true).apply()
        else { routeSettingLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)); return@setOnCheckedChangeListener }
        if (!on && com.obdreader.app.session.LogRecorder.active.value?.withLocation == true)
            com.obdreader.app.session.LogRecorder.stop()
        android.util.Log.i("OBD2Route", "save routes: ${if (on) "on" else "off"}")
    }
    findViewById<View>(R.id.routeRow).apply {
        background = panelBackground()
        setOnClickListener { switch.toggle() }
        readAsSwitch(switch)
    }
}

/** Whether recordings save their route now: chosen, and location allowed. */
internal fun MainActivity.routeSaving(): Boolean =
    AppPrefs.route(this).getBoolean(AppPrefs.ROUTE_YES, false) && com.obdreader.app.session.LocationFeed.permitted(this)

internal fun MainActivity.showRouteSetting() {
    val switch = findViewById<MaterialSwitch>(R.id.routeSwitch) ?: return
    val on = routeSaving()
    if (switch.isChecked != on) switch.isChecked = on
}
