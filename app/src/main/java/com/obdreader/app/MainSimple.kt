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
import com.obdreader.app.session.AppPrefs
import com.obdreader.app.session.LogRecorder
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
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
        minimumHeight = dp(48f).toInt()
        isFocusable = true
        setOnClickListener { vehicleTools() }
        background = panelBackground()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        typeface = uiTypeface(500)
        setPadding(dp(14f).toInt(), dp(10f).toInt(), dp(14f).toInt(), dp(10f).toInt())
    }
    // Ready-to-drive card: when to move off, from coolant/CVT/RPM/voltage/mixture.
    val readyCard = TextView(this).apply {
        id = R.id.readyToDriveCard
        accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        background = panelBackground()
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        typeface = uiTypeface(600)
        setPadding(dp(14f).toInt(), dp(12f).toInt(), dp(14f).toInt(), dp(12f).toInt())
    }
    val privacy = findViewById<View>(R.id.telemetryToggleStrip)
    val connection = findViewById<View>(R.id.connectButton).parent as View
    if (connection.parent === content) {
        content.removeView(connection)
        content.addView(connection, content.indexOfChild(findViewById<View>(R.id.gpsSpeedStrip)))
    }
    val after = content.indexOfChild(connection).takeIf { it >= 0 } ?: (content.indexOfChild(privacy) - 1)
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
        minimumHeight = dp(48f).toInt()
        isClickable = true; isFocusable = true
        setOnClickListener {
            prefs.edit().putBoolean(PREF_ADVANCED_UI, !advancedUi()).apply()
            applySimpleUi()
        }
    }
    val dashToggle = toggleStrip().apply { id = R.id.advancedToggleDash }
    content.addView(dashToggle, content.indexOfChild(privacy) + 1, LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
    ).apply { topMargin = dp(8f).toInt() })
    val diagContent = findViewById<ViewGroup>(R.id.contentDiag)
    val diagToggle = toggleStrip().apply { id = R.id.advancedToggleDiag }
    diagContent.addView(diagToggle, diagContent.indexOfChild(findViewById<View>(R.id.titleDiagnostics)) + 1,
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8f).toInt() })

    val controls = android.widget.Button(this).apply { minimumHeight = dp(48f).toInt() }
    content.addView(controls, content.indexOfChild(dashToggle) + 1)
    val auto = android.widget.CheckBox(this).apply {
        text = st("تسجيل الرحلات تلقائيًا", "Record drives automatically")
        minimumHeight = dp(48f).toInt()
        isChecked = AppPrefs.route(context).getBoolean(AppPrefs.AUTO_RECORD, true)
        setOnCheckedChangeListener { _, on ->
            AppPrefs.route(context).edit().putBoolean(AppPrefs.AUTO_RECORD, on).apply()
            if (!on) LogRecorder.stop()
            else if (ObdSession.state.value.isConnected && !ObdSession.state.value.isDemo)
                beginRecording(routeSaving())
        }
    }
    content.addView(auto, content.indexOfChild(controls) + 1)
    controls.setOnClickListener {
        if (LogRecorder.active.value != null) LogRecorder.stop() else startRecording()
    }
    lifecycleScope.launch {
        kotlinx.coroutines.flow.combine(LogRecorder.active, ObdSession.state) { recording, state ->
            recording?.withLocation to (state.isConnected && !state.isDemo)
        }.distinctUntilChanged().collect { (route, connected) ->
            controls.visibility = if (route != null || connected) View.VISIBLE else View.GONE
            controls.text = when (route) {
                true -> st("تسجيل بالمسار · إيقاف للرحلة دي", "Recording with route · Stop for this drive")
                false -> st("تسجيل بدون مسار · إيقاف للرحلة دي", "Recording without route · Stop for this drive")
                null -> st("ابدأ التسجيل", "Start recording")
            }
        }
    }
    applySimpleUi()
    readyCard.minimumHeight = dp(48f).toInt()
    readyCard.isFocusable = true
    readyCard.setOnClickListener { vehicleTools() }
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
    val label = getString(if (adv) R.string.vehicle_collapse else R.string.vehicle_expand)
    findViewById<TextView>(R.id.advancedToggleDash)?.text = label
    findViewById<TextView>(R.id.advancedToggleDiag)?.text = label
    // Let the renderers re-apply their own visibility rules under the new mode.
    updateButtons(ObdSession.state.value.isConnected, false)
    showRecordGroup(ObdSession.state.value.isConnected)
}

/** CVT temperature · consumption · oil life, refreshed while the app is open. */
private fun MainActivity.startSimpleSummary(summary: TextView, readyCard: TextView) {
    val startupIdle = ReadyToDrive()
    lifecycleScope.launch { ObdSession.dashboardCvt.collect { } }
    lifecycleScope.launch {
        while (true) {
            val sampledNow=android.os.SystemClock.elapsedRealtime()
            val cvtSample=ObdSession.freshCvtSample(sampledNow)
            val cvtC=cvtSample?.degrees
            val state = ObdSession.state.value
            val speed = state.freshReading("0D",android.os.SystemClock.elapsedRealtime())
            val flow = DriveScorer.freshFlow().takeIf { state.isConnected }
            val consumption = when {
                flow == null -> null
                else -> FuelMath.instantL100(flow, speed)?.let {
                    st("الاستهلاك ${String.format(Locale.US, "%.1f", it)} لتر/100كم",
                        "Consumption ${String.format(Locale.US, "%.1f", it)} L/100 km")
                } ?: st("الاستهلاك ${String.format(Locale.US, "%.2f", flow)} لتر/ساعة",
                        "Consumption ${String.format(Locale.US, "%.2f", flow)} L/h")
            }
            val odo = ZrvStore.odometer(prefs)
            val oilPct = if (odo == null) null else {
                val oil = ZrvStore.maintItems(prefs).first { it.id == Maintenance.ItemId.OIL }
                val trips = ZrvStore.trips(prefs).filter { oil.lastDoneMs == null || it.startedAt >= oil.lastDoneMs }
                OilLife.estimate(oil, System.currentTimeMillis(), odo.currentKm, trips, ZrvStore.oilCalibration(prefs))?.remainingPct
            }
            val fuel = ZrvStore.snapshot(prefs)
            val parts = listOfNotNull(
                consumption ?: st("الاستهلاك —", "Consumption —"),
                oilPct?.let { st("عمر زيت المحرك $it%", "Oil life $it%") } ?: st("عمر زيت المحرك —", "Oil life —"),
            )
            val distance = fuel?.ranges?.usableRangeKm?.let { String.format(Locale.US, "%.0f", it) } ?: "—"
            fun temp(value: Double?) = value?.let { String.format(Locale.US,"\u2066%.0f °C\u2069",it) }
                ?: if (state.isConnected) st("غير متاحة","Unavailable") else "—"
            val temperatures = listOf(
                st("حرارة مياه التبريد","Engine coolant temperature") to ObdSession.freshTemperature("05"),
                st("حرارة زيت الفتيس CVT","CVT fluid temperature") to cvtC,
                st("حرارة زيت المحرك","Engine oil temperature") to ObdSession.freshTemperature("5C")
            ).joinToString("\n") { (label, value) ->
                val at=when(label) {
                    st("حرارة زيت الفتيس CVT","CVT fluid temperature") -> cvtSample?.time
                    st("حرارة مياه التبريد","Engine coolant temperature") -> state.sampledAt["05"]
                    else -> state.sampledAt["5C"]
                }
                label + "    " + temp(value) + if(value!=null && at!=null)
                    " · "+((sampledNow-at).coerceAtLeast(0)/1000)+st(" ث"," s") else ""
            }
            val line = temperatures + "\n" + parts.joinToString(" · ") + "\n" + getString(R.string.vehicle_reserve) + "  " + distance +
                (if (fuel?.fallback == true) " · " + getString(R.string.vehicle_fallback) else "")
            val dash = ZrvStore.dashEstimate(prefs)?.let {
                st("تقدير من التابلوه","Dash estimate") + String.format(Locale.US,"  \u2066%.0f km · %.1f L/100 km\u2069\n",it.km,it.l100)
            }.orEmpty()
            val details = dash + line + "\n" + st("تفاصيل السيارة والسجلات", "Vehicle details and records")
            if (summary.text != details) summary.text = details
            delay(2000)
        }
    }
    lifecycleScope.launch {
        while (true) {
            val current = ObdSession.state.value
            val now = android.os.SystemClock.elapsedRealtime()
            val r = current.readings.filter { (key, value) ->
                current.isConnected && value?.isFinite() == true &&
                    current.sampledAt[key]?.let { now - it in 0L..com.obdreader.app.obd.SampleFreshness.maxAge(key) } == true
            }
            val rpm = r["0C"]
            val ready = startupIdle.evaluate(
                connected = current.isConnected,
                nowMs = now,
                rpm = rpm,
                rpmAt = current.sampledAt["0C"],
                speedKmh = r["0D"],
                speedAt = current.sampledAt["0D"],
                coolantC = r["05"] ?: r["67"],
                oilC = r["5C"],
                warning = if (current.isConnected) com.obdreader.app.session.Alerts.activeWarning else null,
            )
            val icon = if (ready.state == ReadyToDrive.State.WARNING) "⚠ " else ""
            val status = when {
                current.phase == ObdSession.Phase.IDLE -> st("اختر محولاً أو جرّب رحلة", "Choose adapter or preview a drive")
                current.title=="Motion retry limit" && current.linkDelayed && ready.state!=ReadyToDrive.State.WARNING ->
                    st("تعذر الاتصال · راجع القطعة عند الوقوف","Check adapter when parked")
                current.phase==ObdSession.Phase.WAITING && current.title=="Motion without replies" ->
                    st("حركة بدون رد من المحرك · فحص الاتصال","Motion without engine data · Checking link")
                current.phase==ObdSession.Phase.WAITING && current.title=="Bluetooth off" -> st("البلوتوث غير متاح","Bluetooth unavailable")
                current.phase==ObdSession.Phase.WAITING && current.title=="Ignition off" -> st("انتظار رد السيارة","Waiting for vehicle")
                !current.isConnected && com.obdreader.app.session.LinkJournal.waiting &&
                    current.phase!=ObdSession.Phase.ERROR -> st("انقطع الاتصال · إعادة المحاولة تلقائيًا","Connection lost · Reconnecting")
                !current.isConnected -> current.title
                ready.state == ReadyToDrive.State.WARNING -> icon + st(ready.reasonAr, ready.reasonEn)
                rpm == null -> st("المحول متصل · في انتظار بيانات المحرك", "Adapter connected · Waiting for engine data")
                else -> st(ready.reasonAr, ready.reasonEn)
            }
            val display = if (current.isDemo && current.isConnected) st("تجربة · ", "Demo · ") + status else status
            val initial=startupIdle.initialRpm
            val timer=if (initial!=null && rpm!=null && ready.state in
                setOf(ReadyToDrive.State.FAST_IDLE,ReadyToDrive.State.SETTLING)) {
                val seconds=(now-(startupIdle.firstAt ?: now))/1000
                "\n"+st("منذ أول قراءة","Since first reading")+" "+seconds+" s  ·  "+
                    st("الثبات","Stable")+" "+startupIdle.stableMs()/100/10.0+" / 2 s\n"+
                    "\u2066"+initial.toInt()+" → "+rpm.toInt()+" RPM  (Δ "+(rpm-initial).toInt()+")  ≤ 1000\u2069"
            } else ""
            val health=if(current.isConnected && !current.isDemo)
                com.obdreader.app.session.LinkJournal.status(now)?.let { "\n"+it }.orEmpty() else ""
            val content=display+timer+health
            if (readyCard.text != content) readyCard.text = content
            delay(500)
        }
    }
}
