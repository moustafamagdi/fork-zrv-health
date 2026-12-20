package com.obdreader.app

import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputLayout
import com.obdreader.app.MainActivity.AllItemsAdapter
import com.obdreader.app.MainActivity.Companion.PREF_CAR_ASKED
import com.obdreader.app.MainActivity.Companion.PREF_CAR_ENGINE
import com.obdreader.app.MainActivity.Companion.PREF_CAR_MAKE
import com.obdreader.app.MainActivity.Companion.PREF_CAR_MODEL
import com.obdreader.app.MainActivity.Companion.PREF_CAR_YEAR
import com.obdreader.app.MainActivity.Companion.PREF_LAST_PROTOCOL
import com.obdreader.app.MainActivity.Companion.PREF_PROTOCOL
import com.obdreader.app.obd.CarSupport
import com.obdreader.app.obd.DtcLibrary
import com.obdreader.app.obd.ObdProtocols
import com.obdreader.app.obd.VehicleCatalog
import com.obdreader.app.session.DriveScorer
import com.obdreader.app.session.ObdSession
import com.obdreader.app.ui.DashLayout
import com.obdreader.app.ui.MilBannerView
import com.obdreader.app.ui.PlateView
import com.obdreader.app.ui.applyTitleFonts
import com.obdreader.app.ui.panelBackground
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.uiTypeface

import java.util.Locale
private fun lt(ar: String, en: String) = com.obdreader.app.session.AppLanguage.t(ar, en)

// Your car, the protocol setting and the check-engine rows.
// Split out of MainActivity to keep it a readable size. These are MainActivity's own functions,
// unchanged apart from being written as extensions, so they run on the activity exactly as before.

// ---------- Your car ----------

internal fun MainActivity.savedCar(): VehicleCatalog.Car? =
    com.obdreader.app.session.AppPrefs.savedCar(prefs) // ZR-V Health: defaults to the ZR-V
/** Scales the RPM dial to the chosen engine's redline, or the default 8,000 / 6,500 rpm. */
internal fun MainActivity.applyRedline() {
    val redline = savedCar()?.let { VehicleCatalog.recommend(it).redline }
    val max = VehicleCatalog.dialMax(redline).toFloat()
    this.redline = (redline ?: 6500).toFloat()
    DriveScorer.setRedline(this.redline)
    rpmMax = max
    roundel?.max = max
    roundel?.warnAt = this.redline
    cockpitRing?.rpmMax = max
    cockpitRing?.warnAt = this.redline
    cyberHud?.rpmMax = max
    cyberHud?.warnAt = this.redline
    retroDash?.rpmMax = max; retroDash?.warnAt = this.redline
    rallyRev?.max = max; rallyRev?.warnAt = this.redline
    hairlineDial?.rpmMax = max; hairlineDial?.warnAt = this.redline
    wasteDash?.rpmMax = max; wasteDash?.warnAt = this.redline
    trace?.rpmMax = max
}
internal fun MainActivity.updateCarSetting() {
    val car = savedCar()
    carSetting.text = car?.label ?: getString(R.string.car_not_set)
    findViewById<View>(R.id.carExpect).visibility = if (car != null && CarSupport.expectations(car).isNotEmpty()) View.VISIBLE else View.GONE
    updateCarSwitch()
}
/**
 * Debug builds: the test tour chooses a car without the car sheet ("Subaru,2018,Forester"), so it
 * can check readings only some cars get, or clears it again ("none"), and the car switcher gets two
 * cars to list (demo_car_add, demo_cars_clear). Commas, because adb passes the
 * extra through a shell, where "|" would split the command. Release builds ignore it.
 */
internal fun MainActivity.demoCarIfAsked(intent: android.content.Intent?) {
    if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0 || intent?.hasExtra("demo_car") != true) return
    // demo_cars_clear empties the list of cars first; demo_car_add starts a new car (as Add a car does) for demo_car to fill in.
    if (intent.getBooleanExtra("demo_cars_clear", false)) prefs.edit().remove(com.obdreader.app.obd.CarProfiles.PREF).remove(com.obdreader.app.obd.CarProfiles.ACTIVE).commit()
    if (intent.getBooleanExtra("demo_car_add", false)) com.obdreader.app.session.CarGarage.addCar(prefs)
    intent.removeExtra("demo_cars_clear"); intent.removeExtra("demo_car_add")
    val parts = intent.getStringExtra("demo_car").orEmpty().split(",").map { it.trim() }
    intent.removeExtra("demo_car")
    val year = parts.getOrNull(1)?.toIntOrNull()
    val edit = prefs.edit().remove(PREF_LAST_PROTOCOL).remove(PREF_CAR_ENGINE)
    if (parts[0].isNotBlank() && year != null) edit.putString(PREF_CAR_MAKE, parts[0]).putInt(PREF_CAR_YEAR, year).putString(PREF_CAR_MODEL, parts.getOrNull(2))
    else edit.remove(PREF_CAR_MAKE).remove(PREF_CAR_YEAR).remove(PREF_CAR_MODEL)
    edit.apply()
    updateCarSetting()
    applyRedline()
}
/** No car chosen yet, and the user hasn't said theirs isn't listed. */
internal fun MainActivity.needsCar(): Boolean = savedCar() == null && !prefs.getBoolean(PREF_CAR_ASKED, false)
/** [onCancel] runs when the sheet is closed without Save or Clear. */
internal fun MainActivity.showCarPicker(firstRun: Boolean = false, prefill: VehicleCatalog.Car? = null, onDone: (() -> Unit)? = null, onCancel: (() -> Unit)? = null) {
    val sheet = BottomSheetDialog(this)
    carPickerShowing = true
    var answered = false
    sheet.setOnDismissListener { carPickerShowing = false; if (!answered) onCancel?.invoke() }
    val view = layoutInflater.inflate(R.layout.sheet_car, null)
    view.applyTitleFonts()
    if (firstRun) {
        view.findViewById<TextView>(R.id.carTitle).setText(R.string.car_first_title)
        view.findViewById<TextView>(R.id.carSubtitle).setText(R.string.car_first_subtitle)
        view.findViewById<com.google.android.material.button.MaterialButton>(R.id.carClear).setText(R.string.car_skip)
        sheet.setCanceledOnTouchOutside(false)
    }
    val makeInput = view.findViewById<MaterialAutoCompleteTextView>(R.id.makeInput)
    val yearInput = view.findViewById<MaterialAutoCompleteTextView>(R.id.yearInput)
    val modelInput = view.findViewById<MaterialAutoCompleteTextView>(R.id.modelInput)
    val protocolView = view.findViewById<TextView>(R.id.carProtocol)
    val noteView = view.findViewById<TextView>(R.id.carNote)
    val engineInput = view.findViewById<MaterialAutoCompleteTextView>(R.id.engineInput)
    val engineLayout = view.findViewById<com.google.android.material.textfield.TextInputLayout>(R.id.engineLayout)
    val redlineView = view.findViewById<TextView>(R.id.carRedline)

    // Filled in from the VIN when the user asked for that: nothing is saved until they tap Save.
    val current = prefill ?: savedCar()
    if (prefill != null) view.findViewById<TextView>(R.id.carSubtitle).setText(R.string.car_from_vin)
    var make = current?.make ?: VehicleCatalog.MAKES.first().name
    var year = current?.year ?: 2010

    makeInput.setSimpleItems(VehicleCatalog.makeNames.toTypedArray())
    yearInput.setSimpleItems((VehicleCatalog.LAST_YEAR downTo VehicleCatalog.FIRST_YEAR).map { it.toString() }.toTypedArray())
    makeInput.setText(make, false)
    yearInput.setText(year.toString(), false)
    modelInput.setText(current?.model.orEmpty())
    engineInput.setText(current?.engine.orEmpty())

    fun carNow() = VehicleCatalog.Car(
        make, year,
        // Another name the model is sold under ("Azkarra") is saved as the car list's name for it.
        modelInput.text?.toString()?.trim()?.ifEmpty { null }?.let { VehicleCatalog.listedModel(make, it) ?: it },
        engineInput.text?.toString()?.trim()?.ifEmpty { null },
    )

    fun refreshEngines() {
        val engines = VehicleCatalog.engines(make, year, modelInput.text?.toString()).map { it.name }
        // Always lists every engine for this model and year, whatever is typed (a plain adapter
        // would only show the ones matching the text already in the box).
        engineInput.setAdapter(AllItemsAdapter(this, engines))
        engineLayout.endIconMode = if (engines.isEmpty()) com.google.android.material.textfield.TextInputLayout.END_ICON_NONE
            else com.google.android.material.textfield.TextInputLayout.END_ICON_DROPDOWN_MENU
        val model = modelInput.text?.toString()?.trim().orEmpty()
        val electric = model.isNotEmpty() && VehicleCatalog.isElectric(VehicleCatalog.Car(make, year, model), model.lowercase(Locale.US))
        engineLayout.helperText = getString(when {
            engines.isNotEmpty() -> R.string.car_engine_help
            electric -> R.string.car_engine_electric
            else -> R.string.car_engine_none
        })
    }

    fun refreshModels() {
        val names = VehicleCatalog.models(make, year).map { it.name }
        modelInput.setAdapter(ModelAdapter(this, make, names))
    }

    fun refreshResult() {
        val rec = VehicleCatalog.recommend(carNow())
        protocolView.text = rec.likely?.name ?: lt("بحث تلقائي", "Automatic search")
        noteView.text = rec.note.orEmpty()
        noteView.visibility = if (rec.note == null) View.GONE else View.VISIBLE
        redlineView.text = rec.redline?.let {
            val r = String.format(Locale.US, "%,d", it)
            val dial = "${rec.dialMax / 1000}k"
            if (rec.redlineExact) lt("الخط الأحمر لعداد الـRPM اتظبط على $r لفة/دقيقة للموتور ده (العداد لحد $dial).", "RPM dial redline set to $r rpm for this engine (dial to $dial).")
            else lt("الخط الأحمر لعداد الـRPM اتظبط على $r لفة/دقيقة، الأعلى للموديل ده (العداد لحد $dial). اختار موتورك عشان خطه الأحمر نفسه.", "RPM dial redline set to $r rpm, the highest for this model (dial to $dial). Choose your engine for its own redline.")
        }.orEmpty()
        redlineView.visibility = if (rec.redline == null) View.GONE else View.VISIBLE
    }

    makeInput.setOnItemClickListener { parent, _, position, _ ->
        make = parent.getItemAtPosition(position) as String
        modelInput.setText("")
        engineInput.setText("")
        refreshModels()
        refreshEngines()
        refreshResult()
    }
    yearInput.setOnItemClickListener { parent, _, position, _ ->
        year = (parent.getItemAtPosition(position) as String).toInt()
        refreshModels()
        refreshEngines()
        refreshResult()
    }
    modelInput.doAfterTextChanged {
        refreshEngines()
        refreshResult()
    }
    engineInput.doAfterTextChanged { refreshResult() }
    // Open the list on the first tap, like the Manufacturer and Year boxes.
    engineInput.setOnClickListener { if ((engineInput.adapter?.count ?: 0) > 0) engineInput.showDropDown() }
    engineInput.setOnFocusChangeListener { _, focused -> if (focused && (engineInput.adapter?.count ?: 0) > 0) engineInput.post { engineInput.showDropDown() } }
    modelInput.setOnClickListener { if (modelInput.adapter?.count ?: 0 > 0) modelInput.showDropDown() }
    refreshModels()
    refreshEngines()
    refreshResult()

    view.findViewById<View>(R.id.carSave).setOnClickListener {
        answered = true
        val car = carNow()
        prefs.edit()
            .putString(PREF_CAR_MAKE, car.make)
            .putInt(PREF_CAR_YEAR, car.year)
            .putString(PREF_CAR_MODEL, car.model)
            .putString(PREF_CAR_ENGINE, car.engine)
            .remove(PREF_LAST_PROTOCOL) // the remembered protocol may belong to a different car
            .apply()
        prefs.edit().putBoolean(PREF_CAR_ASKED, true).apply()
        updateCarSetting()
        applyRedline()
        sheet.dismiss()
        if (lastCodes != null) lastCodes?.let { renderCodes(it) } // re-explain codes for the new make
        showVin(ObdSession.state.value.vin) // an entered VIN belongs to the car it was entered for
        val after = {
            when {
                onDone != null -> onDone()
                firstRun -> toast(lt("اتحفظ. دوس «اتصال» لما تكون في العربية، أو جرّب العربية التجريبية.", "Saved. Tap Connect when you're in the car, or try the demo car."))
                else -> toast(if (ObdSession.client != null) lt("اتحفظ. افصل ووصّل تاني عشان تستخدمه.", "Saved. Disconnect and connect again to use it.") else lt("اتحفظ. دوس «اتصال» عشان تجرّب تاني.", "Saved. Tap Connect to try again."))
            }
        }
        // What may not work with this car, before anything else happens.
        if (!showExpectations(car, after)) after()
    }
    view.findViewById<View>(R.id.carClear).setOnClickListener {
        answered = true
        prefs.edit().remove(PREF_CAR_MAKE).remove(PREF_CAR_YEAR).remove(PREF_CAR_MODEL).remove(PREF_CAR_ENGINE)
            .putBoolean(PREF_CAR_ASKED, true).apply()
        updateCarSetting()
        applyRedline()
        sheet.dismiss()
        onDone?.invoke()
    }

    sheet.setContentView(view)
    sheet.behavior.state = BottomSheetBehavior.STATE_EXPANDED
    sheet.behavior.skipCollapsed = true
    sheet.show()
}
/**
 * A popup listing the readings and features that may not work with [car], each with why.
 * Returns false (and shows nothing) when there's nothing to warn about. [onClose] runs when
 * it's closed.
 */
internal fun MainActivity.showExpectations(car: VehicleCatalog.Car, onClose: (() -> Unit)? = null): Boolean {
    val items = CarSupport.expectations(car)
    if (items.isEmpty()) return false
    val pad = dp(24f).toInt()
    val list = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, dp(4f).toInt(), pad, dp(8f).toInt())
    }
    list.addView(TextView(this).apply {
        text = lt("على حسب اللي عربيات زي عربيتك بتبلّغ عنه عادة. لما توصّل، التطبيق بيسأل عربيتك وبيورّي كل اللي بتبلّغ عنه فعلًا.", "Based on what cars like yours usually report. When you connect, the app asks your car and shows everything it does report.")
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(themeColor(R.attr.obdTextSecondary))
    })
    items.forEach { item ->
        val colour = when (item.level) {
            CarSupport.Level.UNLIKELY -> themeColor(R.attr.obdDangerText)
            CarSupport.Level.MAYBE -> themeColor(R.attr.obdWarnText)
            CarSupport.Level.LIMITED -> themeColor(R.attr.obdTextSecondary)
        }
        list.addView(TextView(this).apply {
            text = item.name
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = uiTypeface(600)
            setTextColor(themeColor(R.attr.obdTextPrimary))
            setPadding(0, dp(18f).toInt(), 0, 0)
        })
        list.addView(TextView(this).apply {
            text = item.level.label
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = uiTypeface(600)
            setTextColor(colour)
            setPadding(0, dp(2f).toInt(), 0, dp(2f).toInt())
        })
        list.addView(TextView(this).apply {
            text = item.reason
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(themeColor(R.attr.obdTextSecondary))
            setLineSpacing(0f, 1.15f)
        })
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(lt("اللي ممكن ميشتغلش مع ${car.label} بتاعتك", "What may not work with your ${car.label}"))
        .setView(android.widget.ScrollView(this).apply { addView(list) })
        .setPositiveButton(lt("تمام", "Got it"), null)
        .setOnDismissListener { onClose?.invoke() }
        .show()
    return true
}
/** The protocol setting, and while connected on Automatic, the protocol it found: one name everywhere. */
internal fun MainActivity.updateProtocolSetting() {
    val chosen = prefs.getString(PREF_PROTOCOL, ObdProtocols.AUTO)
    val forced = ObdProtocols.byCode(chosen)
    val inUse = ObdSession.state.value.takeIf { it.isConnected }?.protocolCode?.let { ObdProtocols.byCode(it) }
    protocolSetting.text = when {
        forced != null -> forced.name
        inUse != null -> getString(R.string.protocol_auto_using, inUse.name)
        else -> getString(R.string.protocol_auto)
    }
}
internal fun MainActivity.showProtocolPicker() {
    val options = listOf<Pair<String, String>>(ObdProtocols.AUTO to getString(R.string.protocol_auto_detail)) +
        ObdProtocols.ALL.map { it.code to "${it.name}\n${it.hint}" }
    val current = prefs.getString(PREF_PROTOCOL, ObdProtocols.AUTO)
    val checked = options.indexOfFirst { it.first == current }.coerceAtLeast(0)
    choiceSheet(getString(R.string.protocol)) { body, sheet ->
        sheetOptions(body, options.map { it.second }, checked) { which ->
            prefs.edit().putString(PREF_PROTOCOL, options[which].first).apply()
            updateProtocolSetting()
            sheet.dismiss()
            if (ObdSession.client != null) toast(lt("افصل ووصّل تاني عشان تستخدم البروتوكول الجديد", "Disconnect and connect again to use the new protocol"))
        }
    }
}
/** The check-engine banner: [state] ON turns it amber, OK marks it green. */
internal fun MainActivity.setDtcStatus(title: String, sub: String = "", state: MilBannerView.State = MilBannerView.State.NONE) {
    milBanner.state = state
    val ink = milBanner.inkColor(themeColor(R.attr.obdTextPrimary))
    val inkSub = milBanner.inkColor(themeColor(R.attr.obdTextSecondary))
    dtcStatus.text = title
    dtcStatus.setTextColor(ink)
    dtcSub.text = sub
    dtcSub.setTextColor(inkSub)
    dtcSub.visibility = if (sub.isEmpty()) View.GONE else View.VISIBLE
    val lamp = findViewById<ImageView>(R.id.milLamp)
    lamp.imageTintList = ColorStateList.valueOf(
        when (state) {
            MilBannerView.State.ON -> if (dash == DashLayout.COCKPIT) themeColor(R.attr.obdWarn) else ink
            MilBannerView.State.OK -> themeColor(R.attr.obdOk)
            MilBannerView.State.NONE -> themeColor(R.attr.obdTextSecondary)
        },
    )
}
/**
 * One trouble code: its plate and name, then (tap to open) how urgent it is, what it means,
 * what you might notice, common causes and what to check first.
 */
internal fun MainActivity.addDtcRow(code: String, pending: Boolean) {
    val info = DtcLibrary.lookup(code, ObdSession.carMake(this), ObdSession.carYear(this), ObdSession.carModel(this), ObdSession.carEngine(this))
    val pad = dp(14f).toInt()
    val card = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = panelBackground()
        setPadding(pad, pad, pad, pad)
        isClickable = true
        isFocusable = true
    }
    val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
    val names = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(14f).toInt(), 0, dp(6f).toInt(), 0)
        addView(TextView(context).apply {
            text = info.title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = uiTypeface(500)
            setTextColor(context.themeColor(R.attr.obdTextPrimary))
        })
        addView(TextView(context).apply {
            text = (if (pending) lt("لسه مش مؤكد", "Pending, not yet confirmed") else lt("متخزّن، لمبة فحص الموتور منوّرة", "Stored, check-engine light on")) + ". " + info.severity.label + "."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(context.themeColor(R.attr.obdTextSecondary))
            setPadding(0, dp(2f).toInt(), 0, 0)
        })
    }
    val chevron = ImageView(this).apply {
        setImageResource(R.drawable.ic_chevron_right)
        imageTintList = ColorStateList.valueOf(themeColor(R.attr.obdTextSecondary))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    head.addView(PlateView(this, code, stored = !pending))
    head.addView(names, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    head.addView(chevron, LinearLayout.LayoutParams(dp(22f).toInt(), dp(22f).toInt()))
    card.addView(head)

    val details = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(0, dp(12f).toInt(), 0, 0)
        visibility = View.GONE
    }
    val severityColour = when (info.severity) {
        DtcLibrary.Severity.HIGH -> themeColor(R.attr.obdDanger)
        DtcLibrary.Severity.MEDIUM -> themeColor(R.attr.obdWarn)
        DtcLibrary.Severity.LOW -> themeColor(R.attr.obdOk)
        DtcLibrary.Severity.UNKNOWN -> themeColor(R.attr.obdTextSecondary)
    }
    details.addView(TextView(this).apply {
        text = info.severity.label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        typeface = uiTypeface(600)
        // Amber text is darker on the light styles; the tag's tint stays the plain status colour.
        setTextColor(when (info.severity) { DtcLibrary.Severity.MEDIUM -> themeColor(R.attr.obdWarnText); DtcLibrary.Severity.HIGH -> themeColor(R.attr.obdDangerText); DtcLibrary.Severity.LOW -> themeColor(R.attr.obdOkText); else -> severityColour })
        background = GradientDrawable().apply {
            cornerRadius = dp(4f)
            setColor(androidx.core.graphics.ColorUtils.setAlphaComponent(severityColour, 40))
        }
        setPadding(dp(10f).toInt(), dp(4f).toInt(), dp(10f).toInt(), dp(4f).toInt())
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    fun para(text: String, secondary: Boolean = true) = details.addView(TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setLineSpacing(0f, 1.15f)
        setTextColor(themeColor(if (secondary) R.attr.obdTextSecondary else R.attr.obdTextPrimary))
        setPadding(0, dp(6f).toInt(), 0, 0)
    })
    fun heading(text: String) = details.addView(TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = uiTypeface(600)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        setPadding(0, dp(14f).toInt(), 0, 0)
    })
    para(info.severity.advice)
    heading(lt("معناه إيه", "What it means"))
    para(info.meaning, secondary = false)
    if (info.symptoms.isNotEmpty()) { heading(lt("ممكن تلاحظ", "You might notice")); para(info.symptoms.joinToString("\n") { "•  $it" }) }
    if (info.causes.isNotEmpty()) { heading(lt("أسباب شائعة", "Common causes")); para(info.causes.joinToString("\n") { "•  $it" }) }
    if (info.checks.isNotEmpty()) { heading(lt("تفحص إيه", "What to check")); para(info.checks.mapIndexed { i, c -> "${i + 1}.  $c" }.joinToString("\n")) }
    // The engine's snapshot from the moment this code was set, if the car kept one for it.
    lastCodes?.freezeFrame?.takeIf { it.code == code && !pending }?.let { frame ->
        heading(lt("لما اتسجّل (لقطة التجميد)", "When it was set (freeze frame)"))
        para(frame.lines().joinToString("\n"), secondary = false)
        para(lt("لقطة العربية نفسها للموتور لما الكود ده اتخزّن. ورّيها للميكانيكي بتاعك: بتقول الموتور كان بيعمل إيه لما العطل حصل.", "The car's own snapshot of the engine when this code was stored. Show it to your mechanic: it says what the engine was doing when the fault happened."))
    }
    if (info.system.isNotEmpty()) para("$code: ${info.system}.")
    card.addView(details)

    fun setOpen(open: Boolean) {
        details.visibility = if (open) View.VISIBLE else View.GONE
        chevron.rotation = if (open) 90f else 0f
        card.contentDescription = "$code, ${info.title}. ${if (open) lt("دوس عشان تخفي التفاصيل", "Tap to hide details") else lt("دوس عشان التفاصيل", "Tap for details")}"
    }
    setOpen(dtcContainer.childCount == 0) // the first code opens straight away
    card.setOnClickListener { setOpen(details.visibility != View.VISIBLE) }
    dtcContainer.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
        topMargin = dp(8f).toInt()
    })
}

/**
 * The model list in the car choice: filters by any word of a model's name, as a plain list does,
 * and also by the other names it's sold under, so typing "Azkarra" shows "Atlas / Boyue (sold as
 * Azkarra)". Picking a row always puts the car list's own name in the box.
 */
internal class ModelAdapter(context: android.content.Context, private val make: String, private val names: List<String>) :
    ArrayAdapter<ModelAdapter.Row>(context, android.R.layout.simple_list_item_1, names.map { ModelAdapter.Row(it, it) }.toMutableList()) {

    /** A row: the model's [name] (what goes in the box) and the [label] shown in the list. */
    class Row(val name: String, val label: String) {
        override fun toString() = name
    }

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        super.getView(position, convertView, parent).also { (it as? TextView)?.text = getItem(position)?.label }

    override fun getFilter(): android.widget.Filter = object : android.widget.Filter() {
        override fun performFiltering(constraint: CharSequence?): FilterResults {
            val q = constraint?.toString().orEmpty()
            val rows = names.mapNotNull { n ->
                VehicleCatalog.modelMatch(make, n, q)?.let { other ->
                    Row(n, if (other.isEmpty()) n else context.getString(R.string.car_model_sold_as, n, other))
                }
            }
            return FilterResults().apply { values = rows; count = rows.size }
        }

        @Suppress("UNCHECKED_CAST")
        override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
            setNotifyOnChange(false)
            clear()
            addAll((results?.values as? List<Row>).orEmpty())
            notifyDataSetChanged()
        }

        override fun convertResultToString(resultValue: Any?): CharSequence = (resultValue as? Row)?.name ?: ""
    }
}
