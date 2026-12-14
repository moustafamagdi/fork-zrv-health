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
    strip.visibility = if (AppPrefs.compassStrip(prefs)) View.VISIBLE else View.GONE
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
    findViewById<View>(R.id.compassStrip).visibility = if (on) View.VISIBLE else View.GONE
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
