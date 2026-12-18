package com.obdreader.app

import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.obdreader.app.MainActivity.Companion.RPM_KEY
import com.obdreader.app.MainActivity.Companion.SPEED_KEY
import com.obdreader.app.MainActivity.Companion.THROTTLE_KEY
import com.obdreader.app.MainActivity.Companion.VOLTAGE_KEY
import com.obdreader.app.MainActivity.Readout
import com.obdreader.app.obd.Boost
import com.obdreader.app.obd.ChargingStatus
import com.obdreader.app.obd.GForce
import com.obdreader.app.obd.Pids
import com.obdreader.app.obd.Units
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.LiveHistory
import com.obdreader.app.session.ObdSession
import com.obdreader.app.ui.Channels
import com.obdreader.app.ui.CockpitRingView
import com.obdreader.app.ui.CyberHudView
import com.obdreader.app.ui.CyberChipView
import com.obdreader.app.ui.DashLayout
import com.obdreader.app.ui.DecalView
import com.obdreader.app.ui.FitTextView
import com.obdreader.app.ui.LiveryStripesView
import com.obdreader.app.ui.SmoothText
import com.obdreader.app.ui.TowerRowView
import com.obdreader.app.ui.VinDecalView
import com.obdreader.app.ui.dashLayout
import com.obdreader.app.ui.panelBackground
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.uiTypeface
import java.util.Locale
import kotlin.math.roundToInt

// The chosen style's dashboard and its readings.
// Split out of MainActivity to keep it a readable size. These are MainActivity's own functions,
// unchanged apart from being written as extensions, so they run on the activity exactly as before.

/** Shows the chosen style's dashboard and builds its readings. */
internal fun MainActivity.setupDashboard() {
    dash = dashLayout()
    val livery = dash == DashLayout.LIVERY
    // Only the chosen style's layout is built: the other six stay ViewStubs, which cost next to
    // nothing. (Changing style draws the whole screen again, so a stub is never needed later.)
    findViewById<android.view.ViewStub>(when (dash) {
        DashLayout.LIVERY -> R.id.layoutLiveryStub
        DashLayout.TELEMETRY -> R.id.layoutTelemetryStub
        DashLayout.COCKPIT -> R.id.layoutCockpitStub
        DashLayout.CYBERPUNK -> R.id.layoutCyberpunkStub
        DashLayout.RETRO -> R.id.layoutRetroStub
        DashLayout.RALLY -> R.id.layoutRallyStub
        DashLayout.HAIRLINE -> R.id.layoutHairlineStub
        DashLayout.ATOMIC -> R.id.layoutAtomicStub
        DashLayout.FIELD, DashLayout.FIELD2 -> R.id.layoutFieldStub
    }).inflate()
    // Livery stripes run across the top of each page; the title sits below them.
    listOf(R.id.stripesDash, R.id.stripesDiag, R.id.stripesGraphs).forEach { findViewById<LiveryStripesView>(it).visibility = if (livery) View.VISIBLE else View.GONE }
    if (livery) {
        findViewById<View>(R.id.topBar).setPadding(0, dp(92f).toInt(), 0, 0)
        findViewById<View>(R.id.titleDiagnostics).setPadding(0, dp(92f).toInt(), 0, 0)
        findViewById<View>(R.id.titleGraphs).setPadding(0, dp(92f).toInt(), 0, 0)
    }
    if (dash == DashLayout.COCKPIT) {
        findViewById<View>(R.id.root).background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(themeColor(R.attr.obdHazeCentre), themeColor(R.attr.obdHazeMiddle), themeColor(R.attr.obdBg))
            gradientRadius = resources.displayMetrics.heightPixels * 0.7f
            setGradientCenter(0.5f, 0.15f)
        }
    }
    if (dash == DashLayout.CYBERPUNK) {
        // A magenta haze over the top of the night-city black (a pale pink one on the day look).
        findViewById<View>(R.id.root).background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(themeColor(R.attr.obdHazeCentre), themeColor(R.attr.obdHazeMiddle), themeColor(R.attr.obdBg))
            gradientRadius = resources.displayMetrics.heightPixels * 0.6f
            setGradientCenter(0.5f, 0f)
        }
    }
    if (dash == DashLayout.ATOMIC) {
        // A teal glow over the top of the deep teal page (a warm cream one on the day look).
        findViewById<View>(R.id.root).background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            colors = intArrayOf(themeColor(R.attr.obdHazeCentre), themeColor(R.attr.obdHazeMiddle), themeColor(R.attr.obdBg))
            gradientRadius = resources.displayMetrics.heightPixels * 0.6f
            setGradientCenter(0.5f, 0f)
        }
    }
    if (dash == DashLayout.FIELD || dash == DashLayout.FIELD2) {
        // The casing's moulded plastic: a little lighter at the top.
        findViewById<View>(R.id.root).background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(themeColor(R.attr.obdHazeCentre), themeColor(R.attr.obdBg)))
    }
    listOf(R.id.carRow, R.id.protocolRow, R.id.logCard, R.id.helpRow, R.id.reportRow, R.id.ideaRow, R.id.updatesRow).forEach { findViewById<View>(it).background = panelBackground() }
    val vinDecal = findViewById<VinDecalView>(R.id.vinDecal)
    vinText.setTextColor(vinDecal.inkColor)
    findViewById<TextView>(R.id.vinLabel).setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(vinDecal.inkColor, 180))

    when (dash) {
        DashLayout.LIVERY -> buildLivery()
        DashLayout.TELEMETRY -> buildTelemetry()
        DashLayout.COCKPIT -> buildCockpit()
        DashLayout.CYBERPUNK -> buildCyberpunk()
        DashLayout.RETRO -> buildRetro()
        DashLayout.RALLY -> buildRally()
        DashLayout.HAIRLINE -> buildHairline()
        DashLayout.ATOMIC -> buildAtomic()
        DashLayout.FIELD, DashLayout.FIELD2 -> buildField()
    }
    bigKeys = slots.toSet() + wasteSlots.keys

    // The live-data list: everything except the readings the dashboard already shows big.
    val shownBig = setOf(RPM_KEY, SPEED_KEY, slots[0], slots[1])
    Pids.dashboard.filter { it.hex !in shownBig }.forEach { p ->
        val r = readout(p.hex)
        addTile(p.hex, TowerRowView(this, r.label, r.unit, r.min, r.max, r.warn, r.decimals, onPanels(Channels.forKey(p.hex, themeColor(R.attr.obdStripe1)))))
    }
    if (Boost.KEY !in shownBig) readout(Boost.KEY).let { r ->
        addTile(Boost.KEY, TowerRowView(this, r.label, r.unit, r.min, r.max, r.warn, r.decimals, onPanels(Channels.forKey(Boost.KEY, themeColor(R.attr.obdStripe1)))))
    }
    if (VOLTAGE_KEY !in shownBig) addTile(VOLTAGE_KEY, TowerRowView(this, AppLanguage.t("البطارية", "Battery"), "V", 11.0, 15.0, 15.0, 1, onPanels(Channels.forKey(VOLTAGE_KEY, themeColor(R.attr.obdStripe1)))))
    // G-force from the phone, at the end of the list.
    GForce.KEYS.filter { it !in shownBig }.forEach { k ->
        val r = readout(k)
        addTile(k, TowerRowView(this, r.label, r.unit, r.min, r.max, r.warn, r.decimals, onPanels(Channels.forKey(k, themeColor(R.attr.obdStripe1)))))
    }
}

/** Livery: the race-number roundel, start lights and the speed, coolant and fuel decals. */
private fun MainActivity.buildLivery() {
    roundel = findViewById(R.id.rpmRoundel)
    startLights = findViewById(R.id.startLights)
    fun pid(n: Int) = Pids.dashboard.first { it.number == n }
    val speed = pid(Pids.SPEED)
    fun decal(holder: Int, key: String, r: Readout, wide: Boolean) {
        val d = DecalView(this, r.label, r.unit, r.min, r.max, r.warn, r.decimals, wide)
        findViewById<FrameLayout>(holder).addView(d)
        decals[key] = d
    }
    decal(R.id.decalSpeed, SPEED_KEY, Readout(SPEED_KEY, getString(R.string.speed), Units.speedUnit, speed.decimals, 0.0, Units.speed(240.0), null), true)
    decal(R.id.decalCoolant, slots[0], readout(slots[0]), false)
    decal(R.id.decalFuel, slots[1], readout(slots[1]), false)
}
/** Race telemetry: shift lights, the big rpm and speed, the 30-second trace and two readouts. */
private fun MainActivity.buildTelemetry() {
    shiftLights = findViewById(R.id.shiftLights)
    val trace = findViewById<com.obdreader.app.ui.TraceView>(R.id.teleTrace)
    this.trace = trace
    val gMeter = findViewById<com.obdreader.app.ui.GMeterView>(R.id.teleGMeter)
    this.gMeter = gMeter
    gMeter.follow = trace
    gMeter.legend = findViewById(R.id.teleLegend)
    val teleRpm = findViewById<FitTextView>(R.id.teleRpm)
    val teleSpeed = findViewById<FitTextView>(R.id.teleSpeed)
    teleRpm.sample = "8,888"
    teleSpeed.sample = "888"
    val teleCoolant = findViewById<FitTextView>(R.id.teleCoolant)
    val teleFuel = findViewById<FitTextView>(R.id.teleFuel)
    teleCoolant.sample = AppLanguage.t("حرارة المية     888 °C", "Coolant     888 °C")
    val blank = getString(R.string.dash)
    teleRpmText = SmoothText(teleRpm, blank, settle = 2f) { String.format(Locale.US, "%,d", ((it / 10f).roundToInt() * 10)) }
    teleSpeedText = SmoothText(teleSpeed, blank) { it.roundToInt().toString() }
    // The two readouts under the trace: the first two chosen readings.
    listOf(teleCoolant to slots[0], teleFuel to slots[1]).forEach { (view, key) ->
        val r = readout(key)
        val gap = if (r.label.length > 8) "   " else "     "
        view.sample = "${r.label}${gap}888.8 ${r.unit}"
        teleLabels[key] = "${r.label}$gap"
        if (key == VOLTAGE_KEY) view.sample = AppLanguage.t("البطارية · شحن ضعيف 88.8 ${r.unit}", "Battery · charging weakly 88.8 ${r.unit}")
        teleTexts[key] = SmoothText(view, "${r.label}$gap$blank ${r.unit}", settle = if (r.decimals > 0) 0.01f else 0.05f) {
            "${teleLabels[key].orEmpty()}${String.format(Locale.US, "%.${r.decimals}f", it)} ${r.unit}"
        }
    }
    findViewById<View>(R.id.teleRpmBar).setBackgroundColor(Channels.RPM)
    findViewById<View>(R.id.teleSpeedBar).setBackgroundColor(Channels.SPEED)
    findViewById<View>(R.id.telePanel).background = panelBackground()
    teleCoolant.background = panelBackground()
    teleFuel.background = panelBackground()
    findViewById<TextView>(R.id.teleLegend).text = SpannableStringBuilder().apply {
        fun key(label: String, colour: Int) {
            val start = length
            append("■ ")
            setSpan(ForegroundColorSpan(colour), start, length, 0)
            append(label).append("   ")
        }
        key("rpm", Channels.RPM); key(Units.speedUnit, Channels.SPEED); key(AppLanguage.t("بوابة الهواء", "throttle body"), Channels.THROTTLE); append(AppLanguage.t("آخر\u00A030\u00A0ث", "Last\u00A030\u00A0s")) // non-breaking spaces: it wraps as one piece
    }
    teleSpeedUnit = findViewById<TextView>(R.id.teleSpeedUnit).apply { text = Units.speedUnit }
}
/** Digital cockpit: the glowing ring and glass panels for the three chosen readings. */
private fun MainActivity.buildCockpit() {
    cockpitRing = findViewById<CockpitRingView>(R.id.cockpitRing).apply { speedMax = Units.speed(240.0).toFloat(); speedUnit = Units.speedUnit }
    val row = findViewById<LinearLayout>(R.id.glassRow)
    slots.map { readout(it) }.forEachIndexed { i, r ->
        val key = r.key; val label = r.label; val unit = r.unit
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground(stroke = true)
            setPadding(dp(12f).toInt(), dp(12f).toInt(), dp(12f).toInt(), dp(10f).toInt())
        }
        box.addView(TextView(this).apply {
            text = label; maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setTextColor(themeColor(R.attr.obdTextSecondary))
            glassLabels[key] = this
        })
        // The number and its unit share one line, like the other styles' readouts.
        val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; isBaselineAligned = true }
        val value = TextView(this).apply {
            text = getString(R.string.dash); maxLines = 1; setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f); setTextColor(themeColor(R.attr.obdTextPrimary))
            typeface = uiTypeface(500); fontFeatureSettings = "tnum"
        }
        line.addView(value)
        line.addView(TextView(this).apply {
            glassUnits[key] = this
            text = unit; maxLines = 1; setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f); setTextColor(themeColor(R.attr.obdTextSecondary))
            setPadding(dp(4f).toInt(), 0, 0, 0)
        })
        box.addView(line)
        // Match the row's height, so a two-line label (the battery's status) keeps the panels even.
        row.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            if (i > 0) marginStart = dp(8f).toInt()
        })
        // Steady width: the panels don't lay the screen out again for each rolling number.
        glass[key] = SmoothText(value, getString(R.string.dash), settle = if (r.decimals > 0) 0.01f else 0.05f, steadyWidth = true) {
            String.format(Locale.US, "%.${r.decimals}f", it)
        }
    }
}
/** Cyberpunk: the neon heads-up display and glowing readouts. */
private fun MainActivity.buildCyberpunk() {
    cyberHud = findViewById<CyberHudView>(R.id.cyberHud).apply { speedUnit = Units.speedUnit }
    val cyberRow = findViewById<LinearLayout>(R.id.cyberRow)
    slots.map { readout(it) }.map { r ->
        CyberChipView(this, r.label, r.unit, r.decimals, r.min.toFloat(), r.max.toFloat(), r.warn?.toFloat()) to r.key
    }.forEachIndexed { i, (chip, key) ->
        cyberRow.addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(8f).toInt() })
        cyberChips[key] = chip
    }
}
/** Retro digital: the 80s digital dash, then three glowing readouts with segment bars. */
private fun MainActivity.buildRetro() {
    retroDash = findViewById<com.obdreader.app.ui.RetroDashView>(R.id.retroDash).apply { speedUnit = Units.speedUnit }
    val retroRow = findViewById<LinearLayout>(R.id.retroRow)
    slots.map { readout(it) }.forEachIndexed { i, r ->
        val chip = com.obdreader.app.ui.RetroChipView(this, r.label, r.unit, r.decimals, r.min.toFloat(), r.max.toFloat(), r.warn?.toFloat())
        retroRow.addView(chip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(8f).toInt() })
        retroChips[r.key] = chip
    }
}
/** Rally stage: speed in a black frame and the first reading on an orange block, the other two in a strip. */
private fun MainActivity.buildRally() {
    rallyRev = findViewById(R.id.rallyRev)
    val rallyRow = findViewById<LinearLayout>(R.id.rallyBlocks)
    val speedBlock = com.obdreader.app.ui.RallyBlockView(this, getString(R.string.speed), Units.speedUnit, 0, null, com.obdreader.app.ui.RallyBlockView.Style.OUTLINE)
    rallyRow.addView(speedBlock, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f))
    rallyBlocks[SPEED_KEY] = speedBlock
    readout(slots[0]).let { r ->
        val b = com.obdreader.app.ui.RallyBlockView(this, r.label, r.unit, r.decimals, r.warn, com.obdreader.app.ui.RallyBlockView.Style.ORANGE)
        rallyRow.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10f).toInt() })
        rallyBlocks[r.key] = b
    }
    val strip = findViewById<LinearLayout>(R.id.rallyStrip)
    slots.drop(1).map { readout(it) }.forEach { r ->
        val b = com.obdreader.app.ui.RallyBlockView(this, r.label, r.unit, r.decimals, r.warn, com.obdreader.app.ui.RallyBlockView.Style.CELL)
        strip.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        rallyBlocks[r.key] = b
    }
}
/** Hairline: the dial, then the three chosen readings as a quiet list under it. */
private fun MainActivity.buildHairline() {
    hairlineDial = findViewById<com.obdreader.app.ui.HairlineDialView>(R.id.hairlineDial).apply { speedUnit = Units.speedUnit }
    val hairList = findViewById<LinearLayout>(R.id.hairlineList)
    slots.map { readout(it) }.forEach { r ->
        val row = TowerRowView(this, r.label, r.unit, r.min, r.max, r.warn, r.decimals, themeColor(R.attr.obdStripe1))
        hairList.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        hairlineRows[r.key] = row
    }
}
/** Atomic gauges: the speedometer and rev tube, then the three chosen readings as cream panel meters. */
private fun MainActivity.buildAtomic() {
    wasteDash = findViewById<com.obdreader.app.ui.AtomicDashView>(R.id.atomicDash).apply { speedUnit = Units.speedUnit }
    val row = findViewById<LinearLayout>(R.id.atomicRow)
    slots.map { readout(it) }.forEachIndexed { i, r ->
        val meter = com.obdreader.app.ui.AtomicMeterView(this, r.label, r.unit, r.decimals, r.min.toFloat(), r.max.toFloat(), r.warn?.toFloat())
        row.addView(meter, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { if (i > 0) marginStart = dp(8f).toInt() })
        wasteSlots[r.key] = meter
    }
}
/**
 * The Field units: one screen in its casing, with the three chosen readings and a fourth (throttle,
 * or engine load or intake air if throttle is already one of them) in its corners or its list.
 */
private fun MainActivity.buildField() {
    val screen = com.obdreader.app.ui.FieldScreenView(this, mk2 = dash == DashLayout.FIELD2).apply { speedUnit = Units.speedUnit }
    findViewById<FrameLayout>(R.id.fieldHolder).addView(screen, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    wasteDash = screen
    val fourth = listOf(THROTTLE_KEY, "04", "0F").first { it !in slots }
    (slots + fourth).map { readout(it) }.forEach { r ->
        wasteSlots[r.key] = screen.addSlot(r.label, r.unit, r.decimals, r.min.toFloat(), r.max.toFloat(), r.warn?.toFloat())
    }
}
/**
 * Fills the Dashboard's traces (Race telemetry's trace, the Cyberpunk bars and each reading's little
 * trace) from the last minute of readings kept outside the screen. Before, they lived only in the
 * screen, so changing style (which draws the screen again) or a spell on another tab started them empty.
 */
internal fun MainActivity.seedDashTraces() {
    if (!ObdSession.state.value.isConnected) return
    val now = android.os.SystemClock.elapsedRealtime()
    fun points(key: String): List<Double?> {
        val ser = LiveHistory.series(key)
        val (times, values) = synchronized(LiveHistory) { ser.times.toList() to ser.values.toList() }
        return com.obdreader.app.obd.TraceSeed.steps(times, values, now, TowerRowView.TRACE_STEP_MS, TowerRowView.HISTORY)
    }
    val rpm = points(RPM_KEY).map { it?.toFloat() }
    val speed = points(SPEED_KEY).map { v -> Units.value(SPEED_KEY, v)?.toFloat() }
    trace?.seed(rpm, speed, points(THROTTLE_KEY).map { it?.toFloat() })
    // The trace takes the speed from the last speed reading shown. A screen drawn again has none
    // until the next one arrives, which drew a drop to zero in the middle of the carried-on trace.
    if (lastSpeed == null) lastSpeed = speed.lastOrNull()
    cyberHud?.seed(com.obdreader.app.obd.TraceSeed.latestRun(rpm))
    tiles.forEach { (key, tile) -> tile.seedTrace(com.obdreader.app.obd.TraceSeed.latestRun(points(key).map { Units.value(key, it) })) }
}
internal fun MainActivity.setRpm(value: Float?) {
    lastRpm = value
    roundel?.setValue(value)
    shiftLights?.setRpm(value, redline)
    teleRpmText?.set(value)
    cockpitRing?.set(lastSpeed, value)
    cyberHud?.set(lastSpeed, value)
    retroDash?.set(lastSpeed, value)
    rallyRev?.setValue(value)
    hairlineDial?.set(lastSpeed, value)
    wasteDash?.set(lastSpeed, value)
    if (ObdSession.state.value.isConnected) {
        trace?.push(value, lastSpeed, ObdSession.state.value.readings[THROTTLE_KEY]?.toFloat())
        cyberHud?.push(value)
    } else if (value == null) {
        cyberHud?.push(null)
    }
}
internal fun MainActivity.setSpeed(value: Float?) {
    lastSpeed = value
    decals[SPEED_KEY]?.setValue(value?.toDouble())
    teleSpeedText?.set(value)
    cockpitRing?.set(value, lastRpm)
    cyberHud?.set(value, lastRpm)
    retroDash?.set(value, lastRpm)
    rallyBlocks[SPEED_KEY]?.setValue(value?.toDouble())
    hairlineDial?.set(value, lastRpm)
    wasteDash?.set(value, lastRpm)
}
/** G-force: while the phone learns how it sits in its mount, the readings say so instead of a blank. */
internal fun MainActivity.showMotionStatus(status: com.obdreader.app.session.PhoneMotion.Status) {
    val learning = status == com.obdreader.app.session.PhoneMotion.Status.LEARNING
    GForce.KEYS.forEach { k -> tiles[k]?.labelOverride = if (learning) readout(k).label + " · " + getString(R.string.g_learning).lowercase(Locale.getDefault()) else null }
    gMeter?.mode = when (status) {
        com.obdreader.app.session.PhoneMotion.Status.OFF -> com.obdreader.app.ui.GMeterView.Mode.OFF
        com.obdreader.app.session.PhoneMotion.Status.LEARNING -> com.obdreader.app.ui.GMeterView.Mode.LEARNING
        com.obdreader.app.session.PhoneMotion.Status.NO_SENSOR -> com.obdreader.app.ui.GMeterView.Mode.NO_SENSOR
        com.obdreader.app.session.PhoneMotion.Status.READY -> com.obdreader.app.ui.GMeterView.Mode.LIVE
    }
}
/** The top speed this drive, beside the speed in every style. */
internal fun MainActivity.showTopSpeed(top: Double?) {
    val t = top?.let { Units.speed(it) }
    decals[SPEED_KEY]?.top = t
    cockpitRing?.top = t?.toFloat()
    cyberHud?.top = t?.toFloat()
    retroDash?.top = t?.toFloat()
    hairlineDial?.top = t?.toFloat()
    wasteDash?.top = t?.toFloat()
    rallyBlocks[SPEED_KEY]?.note = t?.let { AppLanguage.t("أقصى ${it.roundToInt()}", "Top ${it.roundToInt()}") }
    teleSpeedUnit?.setIfChanged(t?.let { AppLanguage.t("${Units.speedUnit} · أقصى ${it.roundToInt()}", "${Units.speedUnit} · top ${it.roundToInt()}") } ?: Units.speedUnit)
}
/** Shows the estimated charging status beside the battery voltage, wherever the battery is shown. */
internal fun MainActivity.showCharging(state: ChargingStatus.State?) {
    val k = VOLTAGE_KEY
    tiles[k]?.labelOverride = state?.let { ChargingStatus.label(it) }
    decals[k]?.labelOverride = state?.let { ChargingStatus.label(it, roomy = false) }
    glassLabels[k]?.text = ChargingStatus.label(state, roomy = false)
    cyberChips[k]?.labelOverride = state?.short
    retroChips[k]?.labelOverride = state?.short
    rallyBlocks[k]?.labelOverride = state?.short
    hairlineRows[k]?.labelOverride = state?.let { ChargingStatus.label(it) }
    wasteSlots[k]?.labelOverride = state?.short
    if (k in teleLabels) {
        teleLabels[k] = ChargingStatus.label(state, roomy = false) + "   "
        ObdSession.state.value.readings[k]?.let { teleTexts[k]?.set(it.toFloat()) }
    }
}
/** No reading from the car for [key]: every place it's shown says N/A, never a stale or made-up number. */
internal fun MainActivity.showNoReading(key: String) {
    tiles[key]?.setUnsupported()
    if (key !in bigKeys) return
    decals[key]?.setUnsupported()
    cyberChips[key]?.setUnsupported()
    retroChips[key]?.setUnsupported()
    rallyBlocks[key]?.setUnsupported()
    hairlineRows[key]?.setUnsupported()
    wasteSlots[key]?.setUnsupported()
    glass[key]?.showText(AppLanguage.t("غير متاح", "N/A"))
    glassUnits[key]?.visibility = View.GONE
    teleTexts[key]?.showText("${teleLabels[key].orEmpty()}${AppLanguage.t("غير متاح", "N/A")}")
}
internal fun MainActivity.setBigReading(key: String, reading: Double?) {
    // The odometer shows in thousands in the readouts (see Readout.inThousands).
    val value = if (Units.inThousands(key)) reading?.div(1000) else reading
    if (value != null) glassUnits[key]?.visibility = View.VISIBLE
    decals[key]?.setValue(value)
    glass[key]?.set(value?.toFloat())
    cyberChips[key]?.setValue(value)
    retroChips[key]?.setValue(value)
    rallyBlocks[key]?.setValue(value)
    hairlineRows[key]?.setValue(value)
    wasteSlots[key]?.setValue(value)
    teleTexts[key]?.set(value?.toFloat())
}
