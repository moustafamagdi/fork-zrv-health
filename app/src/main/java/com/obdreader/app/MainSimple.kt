package com.obdreader.app

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.obdreader.app.obd.EnhancedReadings
import com.obdreader.app.obd.FuelMath
import com.obdreader.app.obd.Maintenance
import com.obdreader.app.obd.OilLife
import com.obdreader.app.obd.ReadyToDrive
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.DriveScorer
import com.obdreader.app.session.ObdSession
import com.obdreader.app.session.ZrvStore
import com.obdreader.app.ui.panelBackground
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.uiTypeface
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Simple UI (2.14.0): the Dashboard shows only the essentials — OBD/GPS speed, RPM, coolant,
// fuel estimate, CVT temperature, consumption, oil life, sharing and language. Everything
// else (live-data list, driving score, recording, demo, compass, theme/car switchers, the
// Honda probe, VIN, battery card and all Diagnostics setting/check groups incl. deeper
// checks, address scan, custom PIDs and raw logs, plus the Graphs tab) is hidden behind a
// single «متقدم / Advanced» toggle. Nothing is removed; the toggle is remembered.

internal const val PREF_ADVANCED_UI = "advanced_ui"

internal fun MainActivity.advancedUi(): Boolean = prefs.getBoolean(PREF_ADVANCED_UI, false)

private fun st(ar: String, en: String) = AppLanguage.t(ar, en)

/** Dashboard views hidden in simple mode. */
private val DASH_ADVANCED = listOf(
    R.id.compassStrip, R.id.androidAutoNote, R.id.demoButton, R.id.gaugeGrid,
    R.id.scoreStyle, R.id.scoreCard, R.id.recordGroup, R.id.chooseCarButton,
    R.id.themeButton, R.id.carSwitchButton, R.id.carLine,
)

/** Diagnostics views hidden in simple mode (groups are tagged in setupGroups). */
private val DIAG_ADVANCED = listOf(
    R.id.probeCard, R.id.vinDecal, R.id.vinDetailsButton, R.id.vinMismatch,
    R.id.vinMismatchFix, R.id.vinNote, R.id.vinEnter, R.id.batteryCard,
    R.id.shareReportButton, R.id.statusText2,
)

internal fun MainActivity.setupSimpleUi() {
    // Summary strip: CVT temperature · consumption · oil life, under the sharing toggle.
    val content = findViewById<ViewGroup>(R.id.content)
    val summary = TextView(this).apply {
        id = R.id.simpleSummaryStrip
        background = panelBackground()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        typeface = uiTypeface(500)
        setPadding(dp(14f).toInt(), dp(10f).toInt(), dp(14f).toInt(), dp(10f).toInt())
    }
    // Ready-to-drive card: when to move off, from coolant/CVT/RPM/voltage/mixture.
    val readyCard = TextView(this).apply {
        id = R.id.readyToDriveCard
        background = panelBackground()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        typeface = uiTypeface(600)
        setPadding(dp(14f).toInt(), dp(12f).toInt(), dp(14f).toInt(), dp(12f).toInt())
    }
    val after = content.indexOfChild(findViewById<View>(R.id.telemetryToggleStrip))
    content.addView(readyCard, after + 1, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(8f).toInt() })
    content.addView(summary, after + 2, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(8f).toInt() })

    // The Advanced toggle, on both pages so it's findable wherever the user is.
    fun toggleStrip(): TextView = TextView(this).apply {
        background = panelBackground()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(themeColor(R.attr.obdAccentText))
        typeface = uiTypeface(600)
        setPadding(dp(14f).toInt(), dp(12f).toInt(), dp(14f).toInt(), dp(12f).toInt())
        isClickable = true; isFocusable = true
        setOnClickListener {
            prefs.edit().putBoolean(PREF_ADVANCED_UI, !advancedUi()).apply()
            applySimpleUi()
        }
    }
    val dashToggle = toggleStrip().apply { id = R.id.advancedToggleDash }
    content.addView(dashToggle, content.indexOfChild(summary) + 1, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(8f).toInt() })
    val diagContent = findViewById<ViewGroup>(R.id.contentDiag)
    val diagToggle = toggleStrip().apply { id = R.id.advancedToggleDiag }
    diagContent.addView(diagToggle, diagContent.indexOfChild(findViewById<View>(R.id.titleDiagnostics)) + 1,
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8f).toInt() })

    applySimpleUi()
    startSimpleSummary(summary, readyCard)
}

internal fun MainActivity.applySimpleUi() {
    val adv = advancedUi()
    val vis = if (adv) View.VISIBLE else View.GONE
    (DASH_ADVANCED + DIAG_ADVANCED).forEach { id -> findViewById<View>(id)?.visibility = vis }
    // Programmatically added advanced views (score quick row, Diagnostics groups).
    fun walk(v: View) {
        when (v.tag) {
            "advancedOnly", "advHeader" -> v.visibility = vis
            "advBox" -> if (!adv) v.visibility = View.GONE // open/closed state kept when shown again
        }
        if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
    }
    walk(findViewById(R.id.root))
    // Explanatory header text lives in Help/settings, not on the Dashboard.
    findViewById<View>(R.id.androidAutoNote)?.visibility = View.GONE
    // Graphs is an advanced tab.
    bottomNav.menu.findItem(R.id.nav_graphs)?.isVisible = adv
    if (!adv && pageGraphs.visibility == View.VISIBLE) bottomNav.selectedItemId = R.id.nav_dashboard
    val label = if (adv) st("متقدم: ظاهر ✓", "Advanced: shown ✓") else st("متقدم ▸", "Advanced ▸")
    findViewById<TextView>(R.id.advancedToggleDash)?.text = label
    findViewById<TextView>(R.id.advancedToggleDiag)?.text = label
    // Let the renderers re-apply their own visibility rules under the new mode.
    updateButtons(ObdSession.state.value.isConnected, false)
    showRecordGroup(ObdSession.state.value.isConnected)
}

/** CVT temperature · consumption · oil life, refreshed while the app is open. */
private fun MainActivity.startSimpleSummary(summary: TextView, readyCard: TextView) {
    var cvtC: Double? = null
    var lastRpm: Double? = null
    var cycle = 0
    var autoRecording = false
    lifecycleScope.launch {
        while (true) {
            // CVT fluid temperature from the confirmed Honda reading, every ~10 s while connected.
            if (cycle % 2 == 0 && ObdSession.state.value.isConnected) {
                val reading = EnhancedReadings.ALL.firstOrNull { it.id == "honda.trans_temp" }
                if (reading != null) {
                    try {
                        ObdSession.readEnhanced(listOf(reading))[reading]?.let { cvtC = it }
                    } catch (e: CancellationException) { throw e } catch (ignored: Exception) { }
                }
            }
            cycle++
            // Auto-record every drive, route included, no tap needed. The route file stays
            // on the phone; coordinates are never uploaded (telemetry carries speeds only).
            val state = ObdSession.state.value
            if (state.isConnected && !state.isDemo &&
                com.obdreader.app.session.LogRecorder.active.value == null) {
                val permitted = com.obdreader.app.session.LocationFeed.permitted(this@startSimpleSummary)
                if (permitted) com.obdreader.app.session.AppPrefs.route(this@startSimpleSummary)
                    .edit().putBoolean(com.obdreader.app.session.AppPrefs.ROUTE_YES, true).apply()
                beginRecording(withLocation = permitted)
                autoRecording = true
            } else if (!state.isConnected && autoRecording &&
                com.obdreader.app.session.LogRecorder.active.value != null) {
                com.obdreader.app.session.LogRecorder.stop()
                autoRecording = false
            }
            val live = DriveScorer.liveFuel.value
            val speed = ObdSession.state.value.readings["0D"]
            val consumption = when {
                live?.flowLph == null -> null
                else -> FuelMath.instantL100(live.flowLph, speed)?.let {
                    st("الاستهلاك ${String.format(Locale.US, "%.1f", it)} لتر/100كم",
                        "Consumption ${String.format(Locale.US, "%.1f", it)} L/100 km")
                } ?: st("الاستهلاك ${String.format(Locale.US, "%.2f", live.flowLph)} لتر/ساعة",
                        "Consumption ${String.format(Locale.US, "%.2f", live.flowLph)} L/h")
            }
            val odo = ZrvStore.odometer(prefs)
            val oilPct = if (odo == null) null else {
                val oil = ZrvStore.maintItems(prefs).first { it.id == Maintenance.ItemId.OIL }
                val trips = tripHistory().filter { oil.lastDoneMs == null || it.startedAt >= oil.lastDoneMs }
                OilLife.estimate(oil, System.currentTimeMillis(), odo.currentKm, trips, ZrvStore.oilCalibration(prefs))?.remainingPct
            }
            val parts = listOfNotNull(
                cvtC?.let { st("حرارة الفتيس ${String.format(Locale.US, "%.0f", it)}°", "CVT ${String.format(Locale.US, "%.0f", it)}°C") },
                consumption,
                oilPct?.let { st("عمر الزيت $it%", "Oil life $it%") },
            )
            summary.text = if (parts.isEmpty()) st("حرارة الفتيس — · الاستهلاك — · عمر الزيت —",
                    "CVT — · Consumption — · Oil life —")
            else parts.joinToString(" · ")
            // Ready-to-drive card.
            val r = ObdSession.state.value.readings
            val rpm = r["0C"]
            val rpmStable = if (rpm != null && lastRpm != null) kotlin.math.abs(rpm - lastRpm!!) < 150.0 else null
            lastRpm = rpm
            val ready = ReadyToDrive.evaluate(
                rpm = rpm,
                coolantC = r["05"] ?: r["67"],
                cvtC = cvtC,
                voltage = ObdSession.trustedVoltage(r),
                shortTrimPct = r["06"],
                longTrimPct = r["07"],
                lambda = r["24"] ?: r["44"],
                rpmStable = rpmStable,
            )
            val (icon, titleAr, titleEn) = when (ready.state) {
                ReadyToDrive.State.ENGINE_OFF -> Triple("⚪", "جاهزية التحرك", "Ready to drive")
                ReadyToDrive.State.WAIT -> Triple("🟠", "استنى لحظة…", "Wait a moment…")
                ReadyToDrive.State.READY_GENTLE -> Triple("🟢", "ابدأ اتحرك بهدوء", "Move off gently")
                ReadyToDrive.State.FULLY_WARM -> Triple("🟢", "جاهز — اتحرك عادي", "Ready — drive normally")
                ReadyToDrive.State.CAUTION -> Triple("🟡", "اتحرك بهدوء وخلي بالك", "Drive gently — caution")
            }
            readyCard.text = "$icon ${st(titleAr, titleEn)}\n${st(ready.reasonAr, ready.reasonEn)}"
            delay(5000)
        }
    }
}
