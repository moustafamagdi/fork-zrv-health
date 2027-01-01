package com.obdreader.app

import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.obd.FillUp
import com.obdreader.app.obd.FuelAverages
import com.obdreader.app.obd.FuelMath
import com.obdreader.app.obd.Maintenance
import com.obdreader.app.obd.OdometerEstimate
import com.obdreader.app.obd.OilLife
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.DriveScorer
import com.obdreader.app.session.ObdSession
import com.obdreader.app.session.ZrvStore
import com.obdreader.app.ui.panelBackground
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.titleTypeface
import com.obdreader.app.ui.uiTypeface
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// ZR-V Health v2: estimated fuel use + maintenance center, Arabic cards on the Diagnostics page.
// Estimates are always labelled تقديري; the odometer is user-entered and advanced by recorded
// trips (the car does not report one), and service intervals are editable placeholders, not
// Honda factory specifications.

private fun zt(ar: String, en: String) = AppLanguage.t(ar, en)
private fun fmt(v: Double, digits: Int = 1): String = FuelAverages.fmt(v, digits)
private fun fmtKm(v: Double): String = String.format(Locale.US, "%,.0f", v)

internal fun MainActivity.setupZrvV2() {
    findViewById<View>(R.id.fuelFillButton)?.setOnClickListener { zrvFillUpDialog() }
    findViewById<View>(R.id.fuelPriceButton)?.setOnClickListener { zrvPriceDialog() }
    findViewById<android.widget.Button>(R.id.fuelReserveButton)?.apply {
        text = zt("الاحتياطي", "Reserve")
        setOnClickListener { zrvReserveDialog() }
    }
    findViewById<View>(R.id.maintOpenButton)?.setOnClickListener { zrvMaintenanceSheet() }
    findViewById<View>(R.id.odoButton)?.setOnClickListener { zrvOdometerDialog() }
    showZrvV2Cards()
}

internal fun MainActivity.showZrvV2Cards() {
    val fuelCard = findViewById<View>(R.id.fuelCard) ?: return
    fuelCard.background = panelBackground()
    findViewById<View>(R.id.maintCard)?.background = panelBackground()
    val price = ZrvStore.fuelPrice(prefs)
    val calibration = ZrvStore.calibration(prefs)
    val assessment = ZrvStore.assessment(prefs)
    val live = DriveScorer.liveFuel.value
    val state = ObdSession.state.value
    val speed = state.freshReading("0D", android.os.SystemClock.elapsedRealtime())
    val flow = DriveScorer.freshFlow().takeIf { state.isConnected }
    val lines = mutableListOf<String>()
    if (live != null && flow != null) {
        val instant = FuelMath.instantL100(flow, speed)
        lines += if (instant != null) zt("دلوقتي: ${fmt(instant)} لتر/100كم","Now: ${fmt(instant)} L/100 km")
        else if (speed == null) zt("دلوقتي (السرعة غير متاحة): ${fmt(flow, 2)} لتر/ساعة","Now (speed unavailable): ${fmt(flow, 2)} L/h")
        else zt("دلوقتي: ${fmt(flow, 2)} لتر/ساعة","Now: ${fmt(flow, 2)} L/h")
        lines += zt("الرحلة دي: ${fmt(live.tripLitres, 2)} لتر","This trip: ${fmt(live.tripLitres, 2)} L") +
            (live.tripAvgL100?.let { zt(" · متوسط ${fmt(it)} لتر/100كم"," · average ${fmt(it)} L/100 km") } ?: "") +
            (price?.let { zt(" · حوالي ${fmt(live.tripLitres * it, 0)} ريال"," · about ${fmt(live.tripLitres * it, 0)} SAR") } ?: "")
        live.coveragePct?.let { pct -> lines += zt("تغطية قراءات الرحلة: $pct% (تقدير)", "Trip paired-data coverage: $pct% (estimated)") }
        state.sampleSource["10"]?.let { source -> lines += zt("مصدر حساس الهواء: PID ${source.substringAfterLast(':')}", "Airflow source: PID ${source.substringAfterLast(':')}") }
        if (live.idleLitres >= 0.05) lines += zt("منها وانت واقف والموتور شغال: ${fmt(live.idleLitres, 2)} لتر","Of that, while idling: ${fmt(live.idleLitres, 2)} L")
    } else {
        lines += if (state.isConnected) zt("قراءة الوقود الحالية غير متاحة", "Current fuel reading unavailable")
        else zt("وصّل الـadapter وشغّل العربية","Connect the adapter and start the car")
    }
    ZrvStore.dashEstimate(prefs)?.km?.let {
        lines += zt("مدى تقديري من التابلوه · ${fmt(it,0)} كم","Dash-based estimate · ${fmt(it,0)} km")
    }
    val coveredAverage = ZrvStore.recentCoveredL100(prefs)
    coveredAverage?.let {
        lines += zt("متوسط الرحلات ذات التغطية الكافية: ${fmt(it)} لتر/100كم (تقديري)","Average of sufficiently covered trips: ${fmt(it)} L/100 km (estimated)")
    } ?: run {
        lines += zt("لا توجد رحلات V3 بتغطية كافية لتقدير المدى بعد","No sufficiently covered V3 trips for a range estimate yet")
    }
    val proof = ZrvStore.evidence(prefs)
    val confidence = when {
        calibration == null -> zt("غير معاير","Uncalibrated")
        proof.errors.isEmpty() -> zt("أولية","Preliminary")
        proof.errors.size < 3 -> zt("محدودة","Limited")
        else -> zt("متعددة الفترات","Multiple intervals")
    }
    lines += zt("فترات مؤهلة","Eligible intervals")+" "+proof.intervals+" · "+zt("الثقة حسب عدد الفترات","Evidence by count")+" "+confidence
    if (proof.errors.isNotEmpty()) lines += zt("خطأ التوقع قبل كل تفويلة لاحقة","Prior prediction errors")+
        " "+proof.errors.takeLast(5).joinToString(" / ") { fmt(it,1)+"%" }
    lines += when (assessment.state) {
        com.obdreader.app.obd.FuelCalibration.State.ACCEPTED ->
            zt("معايرة التفويلة: مقبولة (×${fmt(calibration!!.factor, 2)})", "Fill calibration: accepted (×${fmt(calibration!!.factor, 2)})")
        com.obdreader.app.obd.FuelCalibration.State.INCOMPLETE_COVERAGE ->
            zt("المعايرة غير معتمدة: تسجيل الرحلات غير مكتمل", "Calibration not applied: incomplete recorded distance")
        com.obdreader.app.obd.FuelCalibration.State.OUT_OF_RANGE ->
            zt("المعايرة غير معتمدة: فرق الاستهلاك كبير، راجع اللترات والقراءات", "Calibration not applied: large fuel mismatch; check receipts and readings")
        com.obdreader.app.obd.FuelCalibration.State.NEED_PUMP_LITRES ->
            zt("المعايرة تحتاج لترات الطلمبة الفعلية وليس اللترات المحسوبة من المبلغ", "Calibration requires actual pump litres rather than a payment-derived estimate")
        com.obdreader.app.obd.FuelCalibration.State.NEED_ACTUAL_ODOMETER ->
            zt("المعايرة غير مؤكدة: سجّل العداد الفعلي عند تفويلتين كاملتين", "Calibration unverified: enter actual odometer at two full fills")
        else -> zt("المعايرة غير مؤكدة: يلزم تفويلتان كاملتان وبيانات كافية", "Calibration unverified: two full fills and sufficient data required")
    }
    lines += zt("المستوى والمدى تقدير من الرحلات المسجلة فقط؛ راجع تابلوه العربية", "Fuel level and range are estimates from recorded driving only; check the car dashboard.")
    // Prediction validation: litres a full fill should take now vs what the pump delivers.
    val level = ZrvStore.fuelLevel(prefs, ZrvStore.recentCoveredL100(prefs))
    if (level == null && ZrvStore.needsFuelAnchor(prefs))
        lines += zt("بيانات البنزين السابقة محفوظة؛ سجّل تفويلة كاملة أو مستوى العداد لإعادة تحديد المستوى.", "Previous fuel records are preserved; enter a full fill or dashboard level to re-anchor the estimate.")
    if (level != null) {
        val toFull = com.obdreader.app.obd.FuelPrediction.litresToFull(level.litres)
        lines += zt("البنزين: ${fmt(level.litres)} لتر · التفويلة الجاية ≈ ${fmt(toFull)} لتر","Fuel: ${fmt(level.litres)} L · next fill ≈ ${fmt(toFull)} L")
        coveredAverage?.let { avgL100 ->
            com.obdreader.app.obd.FuelReserve.ranges(level.litres, avgL100, ZrvStore.reserveBars(prefs))
        }?.let { r ->
            lines += zt("المدى الكامل على التنك: حوالي ${fmt(r.fullRangeKm, 0)} كم · المدى قبل الاحتياطي: حوالي ${fmt(r.usableRangeKm, 0)} كم (الاحتياطي ${r.reserveBars} شرطة = ${fmt(r.reserveLitres)} لتر ≈ ${fmt(r.reserveRangeKm, 0)} كم، للتنبيه فقط)",
                "Estimated range to empty: about ${fmt(r.fullRangeKm, 0)} km · usable before reserve: about ${fmt(r.usableRangeKm, 0)} km (reserve ${r.reserveBars} bars = ${fmt(r.reserveLitres)} L ≈ ${fmt(r.reserveRangeKm, 0)} km, for alerts only)")
            when (r.state) {
                com.obdreader.app.obd.FuelReserve.State.IN_RESERVE ->
                    lines += zt("⚠ دخلت الاحتياطي — فول دلوقتي عشان تحافظ عليه","⚠ You are into the reserve — refuel now to protect it")
                com.obdreader.app.obd.FuelReserve.State.APPROACHING ->
                    lines += zt("⚠ فول قبل الاحتياطي: فاضل حوالي ${fmt(r.usableRangeKm, 0)} كم وتدخل الاحتياطي","⚠ Refuel before the reserve: about ${fmt(r.usableRangeKm, 0)} km until you touch it")
                com.obdreader.app.obd.FuelReserve.State.OK -> {}
            }
        }
    }
    val checks = com.obdreader.app.obd.FuelPrediction.history(ZrvStore.fillUps(prefs))
    checks.lastOrNull()?.let { c ->
        lines += zt("آخر تفويلة: توقعنا ${fmt(c.predicted)} لتر والمسجل ${fmt(c.actual)} لتر — توافق التوقع ${fmt(c.accuracyPct, 0)}% (الخطأ ${fmt(c.errorPct)}%)","Last fill: predicted ${fmt(c.predicted)} L, entered ${fmt(c.actual)} L — prediction agreement ${fmt(c.accuracyPct, 0)}% (error ${fmt(c.errorPct)}%)")
    }
    if (checks.size > 1) {
        com.obdreader.app.obd.FuelPrediction.meanAccuracyPct(ZrvStore.fillUps(prefs))?.let { mean ->
            lines += zt("متوسط توافق تقدير التفويلة: ${fmt(mean, 0)}% من ${checks.size} تفويلات كاملة","Mean fill prediction agreement: ${fmt(mean, 0)}% over ${checks.size} full fills")
        }
        lines += checks.takeLast(3).joinToString(" · ") { c ->
            zt("توقع ${fmt(c.predicted)}/فعلي ${fmt(c.actual)} (${fmt(c.accuracyPct, 0)}%)","pred ${fmt(c.predicted)}/actual ${fmt(c.actual)} (${fmt(c.accuracyPct, 0)}%)")
        }
    }
    price?.let { lines += zt("سعر اللتر المدخّل: ${fmt(it, 2)} ريال","Entered fuel price: ${fmt(it, 2)} SAR/L") }
    findViewById<TextView>(R.id.fuelSummary)?.let { setCardSummary(it, lines.joinToString("\n")) }

    val odo = ZrvStore.odometer(prefs)
    val items = ZrvStore.maintItems(prefs)
    val now = System.currentTimeMillis()
    val mLines = mutableListOf<String>()
    if (odo == null) {
        mLines += zt("دخّل عداد العربية الحالي من «تعديل العداد» عشان نبدأ المتابعة (العداد مش بييجي من العربية، بنزوّده من الرحلات المسجلة)","Enter the current odometer under Edit odometer to start tracking (the car does not report it; we advance it from recorded trips)")
    } else {
        mLines += zt("العداد التقديري: ${fmtKm(odo.currentKm)} كم","Estimated odometer: ${fmtKm(odo.currentKm)} km")
        val oil = items.first { it.id == Maintenance.ItemId.OIL }
        val tripsSince = ZrvStore.trips(prefs).filter { oil.lastDoneMs == null || it.startedAt >= oil.lastDoneMs }
        val oilLife = OilLife.estimate(oil, now, odo.currentKm, tripsSince, ZrvStore.oilCalibration(prefs))
        if (oilLife == null) mLines += zt("عمر الزيت: بيانات غير كافية — دخّل آخر تغيير زيت من مركز الصيانات","Oil life: not enough data — enter the last oil change in the maintenance center")
        else {
            mLines += zt("عمر الزيت التقديري المتبقي: ${oilLife.remainingPct}%","Estimated oil life remaining: ${oilLife.remainingPct}%") +
                (oilLife.estimatedKmLeft?.let { zt(" · حوالي ${fmtKm(it.toDouble())} كم"," · about ${fmtKm(it.toDouble())} km") } ?: "")
            oilLife.reasonsAr.forEach { mLines += "· $it" }
        }
        val cvt = items.first { it.id == Maintenance.ItemId.CVT_FLUID }
        val cvtTrips = ZrvStore.trips(prefs).filter { cvt.lastDoneMs == null || it.startedAt >= cvt.lastDoneMs }
        com.obdreader.app.obd.CvtLife.estimate(cvt, now, odo.currentKm, cvtTrips)?.let { c ->
            mLines += zt("عمر زيت الفتيس التقديري المتبقي: ${c.remainingPct}%","Estimated CVT fluid life remaining: ${c.remainingPct}%") +
                (c.estimatedKmLeft?.let { zt(" · حوالي ${fmtKm(it.toDouble())} كم"," · about ${fmtKm(it.toDouble())} km") } ?: "")
            c.reasons.forEach { mLines += "· $it" }
        }
        Maintenance.nextDue(items, now, odo.currentKm)?.let { d ->
            mLines += zt("أقرب صيانة: ${d.item.id.label} — ${zrvDueText(d)}","Next service: ${d.item.id.label} — ${zrvDueText(d)}")
        }
    }
    findViewById<TextView>(R.id.maintSummary)?.let { setCardSummary(it, mLines.joinToString("\n")) }
}

internal fun zrvDueText(d: Maintenance.Due): String {
    val parts = mutableListOf<String>()
    d.remainingKm?.let { parts += if (it < 0) zt("عدّت بـ${fmtKm(-it)} كم","${fmtKm(-it)} km overdue") else zt("فاضل ${fmtKm(it)} كم","${fmtKm(it)} km left") }
    d.remainingDays?.let { parts += if (it < 0) zt("عدّت بـ${-it} يوم","${-it} days overdue") else zt("فاضل $it يوم","$it days left") }
    val status = when (d.status) {
        Maintenance.Status.OVERDUE -> zt("مستحقة دلوقتي","Due now")
        Maintenance.Status.SOON -> zt("قربت","Due soon")
        Maintenance.Status.OK -> zt("تمام","OK")
        Maintenance.Status.UNKNOWN -> zt("مش معروف آخر مرة","Last done unknown")
    }
    return status + if (parts.isEmpty()) "" else " (${parts.joinToString(" · ")})"
}

private fun MainActivity.zrvField(hint: String, value: String = "", decimal: Boolean = true): EditText =
    EditText(this).apply {
        this.hint = hint
        keyListener = android.text.method.DigitsKeyListener.getInstance("0123456789٠١٢٣٤٥٦٧٨٩۰۱۲۳۴۵۶۷۸۹.,٫٬- ")
        setRawInputType(InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
        minimumHeight = dp(48f).toInt()
        setText(value)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        setHintTextColor(themeColor(R.attr.obdTextSecondary))
    }

private fun MainActivity.zrvForm(vararg views: View): ScrollView {
    val pad = dp(20f).toInt()
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8f).toInt(), pad, dp(8f).toInt()) }
    views.forEach { body.addView(it) }
    return ScrollView(this).apply { addView(body) }
}

private fun EditText.num() = com.obdreader.app.obd.VehicleInput.parse(text.toString())

private fun EditText.validNumber(max: Double, required: Boolean = false, positive: Boolean = false, whole: Boolean = false): Boolean {
    if (!required && text.isBlank()) return true
    val n = num()
    if (n != null && n <= max && (!positive || n > 0) && (!whole || n % 1.0 == 0.0)) return true
    error = context.getString(R.string.vehicle_invalid)
    requestFocus()
    return false
}

private fun MainActivity.saveForm(builder: MaterialAlertDialogBuilder, valid: () -> Boolean,
    review: () -> Boolean = { false }, save: () -> Unit) {
    val form = builder.setPositiveButton(R.string.vehicle_save, null)
        .setNegativeButton(R.string.vehicle_cancel, null).show()
    form.getButton(-1).setOnClickListener {
        if (!valid()) return@setOnClickListener
        fun commit() {
            if (!form.isShowing) return
            form.dismiss()
            val keys = listOf(com.obdreader.app.obd.DashRange.KEY, "zrv_fillups", "zrv_fill_revisions", "zrv_last_fill_anchor", "zrv_fuel_price", "zrv_fuel_level_base", "zrv_fuel_level_anchor_est", "zrv_odometer", "active_car")
            fun capture() = keys.associateWith { prefs.getString(it, null) }
            val before = capture()
            save()
            val after = capture()
            com.google.android.material.snackbar.Snackbar.make(findViewById<View>(R.id.root),
                R.string.vehicle_saved, com.google.android.material.snackbar.Snackbar.LENGTH_LONG)
                .setAction(R.string.vehicle_undo) {
                    if (capture() == after) {
                        val undo = prefs.edit()
                        before.filterKeys { it != "active_car" }.forEach { (key, value) -> undo.putString(key, value) }
                        undo.apply()
                        showZrvV2Cards()
                    }
                }.show()
        }
        if (!review()) commit() else MaterialAlertDialogBuilder(this)
            .setTitle(R.string.vehicle_review).setMessage(R.string.vehicle_review_detail)
            .setNegativeButton(R.string.vehicle_cancel, null)
            .setPositiveButton(R.string.vehicle_save) { _, _ -> commit() }.show()
    }
}

internal fun MainActivity.zrvFillUpDialog() {
    val predicted = ZrvStore.fuelLevel(prefs, null)?.let { com.obdreader.app.obd.FuelPrediction.litresToFull(it.litres) }
    val litres = zrvField(zt("لترات الإيصال الفعلية","Actual pump litres"))
    val amount = zrvField(zt("المبلغ المدفوع للبنزين فقط (ريال)","Fuel-only amount paid (SAR)"))
    val odo = zrvField(zt("العداد الفعلي من التابلوه (كم)","Actual dashboard odometer (km)"))
    val price = zrvField(zt("سعر اللتر (ريال، اختياري)","Fuel price (SAR/L, optional)"), ZrvStore.fuelPrice(prefs)?.toString() ?: "")
    val full = CheckBox(this).apply { minimumHeight = dp(48f).toInt(); text = zt("التنك اتملى على الآخر","Tank filled completely"); setTextColor(themeColor(R.attr.obdTextPrimary)) }
    val builder = MaterialAlertDialogBuilder(this)
        .setTitle(zt("تسجيل تفويلة","Record fill-up"))
        .setMessage(zt("اكتب لترات الطلمبة. المبلغ والسعر للمرجعية فقط، والعداد الفعلي مش التقديري. المعايرة تحتاج تفويلتين كاملتين وتسجيل معظم المسافة بينهم. لو اللترات والمبلغ مختلفين، اللترات اللي مكتوبة في الإيصال هي المعتمدة.","Enter pump litres. Payment and unit price are for reference only, plus actual dashboard odometer. Calibration requires two full fills and nearly complete recorded distance. If the amount differs, the receipt's litres are authoritative.") +
            (predicted?.let { zt("\nالتوقع الحالي: التفويلة على الآخر تاخد حوالي ${fmt(it)} لتر — هيتسجل التوقع ده ويتقارن بالفعلي.","\nCurrent prediction: a full fill should take about ${fmt(it)} L — this prediction is recorded and compared with the actual.") } ?: ""))
        .setView(zrvForm(litres, amount, odo, price, full))
    fun selectedLitres() = litres.num()?.takeIf { it in 0.01..57.0 }
    saveForm(builder, {
        litres.validNumber(199.99, positive = true) && amount.validNumber(99999.0, positive = true) &&
            price.validNumber(9999.0, positive = true) && odo.validNumber(9999999.0) && (!full.isChecked || (odo.num() ?: 0.0)>0) && selectedLitres() != null
    }, { com.obdreader.app.obd.FuelReceipt.inconsistent(litres.num(), amount.num(), price.num()) ||
        com.obdreader.app.obd.VehicleInput.needsReview(selectedLitres(), odo.num(), ZrvStore.odometer(prefs)?.currentKm) }) {
            val l = requireNotNull(selectedLitres())
            val p = price.num()?.takeIf { it > 0 }
            val last=ZrvStore.fillUps(prefs).lastOrNull()
            if(last!=null && full.isChecked && last.fullTank && last.odometerKm==odo.num() && last.litres==l &&
                System.currentTimeMillis()-last.atMs in 0L..600000L) {
                toast(zt("التفويلة دي اتسجلت بالفعل","Full fill already recorded"))
                return@saveForm
            }
            if (!ZrvStore.addFillUp(prefs, FillUp(System.currentTimeMillis(), l, odo.num(), full.isChecked, p, ZrvStore.estTotalRaw(prefs), predicted, ZrvStore.pairedKm(prefs), paidSar = amount.num(), litresSource = if (litres.num() != null) "pump" else "amount"))) {
                toast(zt("تعذر حفظ التفويلة؛ تحقق من مساحة الهاتف", "Could not save the refuel; check phone storage"))
                return@saveForm
            }
            com.obdreader.app.session.ArchiveSync.fuelChanged(this)
            val cal = ZrvStore.calibration(prefs)
            val receipts=ZrvStore.fillUps(prefs)
            val check = com.obdreader.app.obd.FuelPrediction.history(receipts).lastOrNull()
                ?.takeIf { it.atMs==receipts.maxOfOrNull { r -> r.atMs } }
            toast(when {
                full.isChecked && check != null -> zt("اتسجلت: توقعنا ${fmt(check.predicted)} لتر والفعلي ${fmt(check.actual)} — خطأ التوقع ${fmt(check.errorPct)}%","Recorded: predicted ${fmt(check.predicted)} L vs entered ${fmt(check.actual)} L — prediction error ${fmt(check.errorPct)}%")
                cal != null -> zt("اتسجلت، والاستهلاك بقى معاير (معامل ${fmt(cal.factor, 2)})","Recorded, and consumption is now calibrated (factor ${fmt(cal.factor, 2)})")
                else -> zt("اتسجلت التفويلة","Fill-up recorded")
            })
            showZrvV2Cards()
        }

}

internal fun MainActivity.correctReceipt(row: FillUp) {
    val litres = zrvField(zt("اللترات", "Litres"), row.litres.toString())
    val builder = MaterialAlertDialogBuilder(this).setTitle(zt("تصحيح آخر تفويلة", "Correct last fill-up"))
        .setView(zrvForm(litres))
    saveForm(builder, { litres.validNumber(199.99, true, true) },
        { com.obdreader.app.obd.VehicleInput.needsReview(litres.num(), null, null) }) {
        if (ZrvStore.correctLastFill(prefs, row, requireNotNull(litres.num()))) {
            com.obdreader.app.session.ArchiveSync.fuelChanged(this)
            showZrvV2Cards()
        }
    }
}

internal fun MainActivity.zrvPriceDialog() {
    val price = zrvField(zt("سعر اللتر (ريال)","Fuel price (SAR/L)"), ZrvStore.fuelPrice(prefs)?.toString() ?: "")
    val builder = MaterialAlertDialogBuilder(this)
        .setTitle(zt("سعر لتر البنزين","Fuel price per litre"))
        .setMessage(zt("بيستخدم في تقدير تكلفة الرحلة بس، وانت اللي بتحدّثه.","Used only to estimate trip cost, and you update it yourself."))
        .setView(zrvForm(price))
    saveForm(builder, { price.validNumber(9999.0, true, true) }) {
            val p = price.num()
            ZrvStore.setFuelPrice(prefs, p); showZrvV2Cards()
        }

}

internal fun MainActivity.zrvOdometerDialog() {
    val current = ZrvStore.odometer(prefs)
    val odo = zrvField(zt("عداد العربية الحالي (كم)","Current odometer (km)"), current?.currentKm?.roundToInt()?.toString() ?: "", decimal = false)
    val builder = MaterialAlertDialogBuilder(this)
        .setTitle(zt("عداد العربية","Car odometer"))
        .setMessage(zt("العداد مش بييجي من العربية (مفيش قراءة عداد في الـOBD عندك). دخّله زي ما هو في التابلوه، والبرنامج هيزوّده بمسافة الرحلات المسجلة، وصحّحه أي وقت.","The car does not report the odometer over OBD. Enter it as shown on the dash; the app advances it by recorded trip distance, and you can correct it any time."))
        .setView(zrvForm(odo))
    saveForm(builder, { odo.validNumber(9999999.0, true, whole = true) }, { com.obdreader.app.obd.VehicleInput.needsReview(null, odo.num(), ZrvStore.odometer(prefs)?.currentKm) }) {
            val km = requireNotNull(odo.num())
            ZrvStore.setOdometer(prefs, OdometerEstimate(km, System.currentTimeMillis()))
            showZrvV2Cards()
        }

}

internal fun MainActivity.zrvMaintenanceSheet() {
    val sheet = BottomSheetDialog(this)
    val pad = dp(20f).toInt()
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8f).toInt(), pad, dp(24f).toInt()) }
    body.addView(TextView(this).apply {
        text = zt("مركز الصيانات","Maintenance center")
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f); typeface = titleTypeface(); setTextColor(themeColor(R.attr.obdTextPrimary))
    })
    body.addView(TextView(this).apply {
        text = zt("الفترات دي قيم افتراضية قابلة للتعديل، مش مواصفات هوندا الرسمية — امشِ على كتيب العربية والوكيل. دوس على أي بند لتعديله أو تسجيل إنه اتعمل.","These intervals are editable defaults, not official Honda specifications — follow the owner manual and dealer. Tap any item to edit it or record it as done.")
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setTextColor(themeColor(R.attr.obdTextSecondary))
        setPadding(0, dp(6f).toInt(), 0, dp(10f).toInt())
    })
    // Maintenance profile: Gulf/hot (default, oil 10,000 km or 6 months) vs normal
    // countries (oil 10,000 km or 12 months). Selecting one applies its intervals.
    body.addView(TextView(this).apply {
        text = zt("بروفايل الصيانة: ","Maintenance profile: ") + ZrvStore.maintProfile(prefs).label +
            zt(" — زيت الموتور كل 10,000 كم أو "," — engine oil every 10,000 km or ") +
            if (ZrvStore.maintProfile(prefs) == Maintenance.Profile.GULF_HOT) zt("6 شهور","6 months") else zt("12 شهر","12 months")
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = uiTypeface(600)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        setPadding(0, 0, 0, dp(6f).toInt())
    })
    body.addView(LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        for (profile in Maintenance.Profile.values()) {
            addView(Button(this@zrvMaintenanceSheet).apply {
                text = profile.label
                isEnabled = profile != ZrvStore.maintProfile(prefs)
                setOnClickListener {
                    if (!ZrvStore.setMaintProfile(prefs, profile)) {
                        toast(zt("تعذر حفظ خطة الصيانة","Could not save maintenance profile"))
                        return@setOnClickListener
                    }
                    sheet.dismiss(); zrvMaintenanceSheet(); showZrvV2Cards()
                }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(6f).toInt() })
        }
    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10f).toInt() })
    val now = System.currentTimeMillis()
    val odoKm = ZrvStore.odometer(prefs)?.currentKm
    for (item in ZrvStore.maintItems(prefs)) {
        val due = Maintenance.due(item, now, odoKm)
        body.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(14f).toInt(), dp(12f).toInt(), dp(14f).toInt(), dp(12f).toInt())
            addView(TextView(this@zrvMaintenanceSheet).apply {
                text = item.id.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); typeface = uiTypeface(600)
                setTextColor(themeColor(if (due.status == Maintenance.Status.OVERDUE) R.attr.obdWarn else R.attr.obdTextPrimary))
            })
            addView(TextView(this@zrvMaintenanceSheet).apply {
                val interval = listOfNotNull(
                    item.intervalKm.takeIf { it > 0 }?.let { zt("كل ${fmtKm(it.toDouble())} كم","Every ${fmtKm(it.toDouble())} km") },
                    item.intervalMonths.takeIf { it > 0 }?.let { zt("أو $it شهر","or $it months") },
                ).joinToString(" ")
                val last = if (item.lastDoneMs == null && item.lastDoneOdoKm == null) zt("آخر مرة: مش مسجلة","Last done: not recorded")
                else zt("آخر مرة: ","Last done: ") + listOfNotNull(
                    item.lastDoneOdoKm?.let { zt("عند ${fmtKm(it)} كم","at ${fmtKm(it)} km") },
                    item.lastDoneMs?.let { SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(it)) },
                ).joinToString(" · ")
                text = "$interval\n$last\n${zrvDueText(due)}"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setTextColor(themeColor(R.attr.obdTextSecondary))
                setLineSpacing(0f, 1.2f)
            })
            setOnClickListener { sheet.dismiss(); zrvMaintItemDialog(item) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(8f).toInt() })
    }
    val history = ZrvStore.maintHistory(prefs).take(10)
    if (history.isNotEmpty()) {
        body.addView(TextView(this).apply {
            text = zt("سجل الصيانات","Service history")
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); typeface = uiTypeface(600); setTextColor(themeColor(R.attr.obdTextPrimary))
            setPadding(0, dp(10f).toInt(), 0, dp(6f).toInt())
        })
        val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        body.addView(TextView(this).apply {
            text = history.joinToString("\n") { h ->
                "· ${h.id.label} — ${day.format(Date(h.atMs))}" +
                    (h.odometerKm?.let { zt(" · ${fmtKm(it)} كم"," · ${fmtKm(it)} km") } ?: "") +
                    (h.costSar?.let { zt(" · ${fmt(it, 0)} ريال"," · ${fmt(it, 0)} SAR") } ?: "") +
                    (h.note?.let { " · $it" } ?: "")
            }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setTextColor(themeColor(R.attr.obdTextSecondary))
            setLineSpacing(0f, 1.3f)
        })
    }
    sheet.setContentView(ScrollView(this).apply { addView(body) })
    sheet.show()
}

internal fun MainActivity.zrvMaintItemDialog(item: Maintenance.Item) {
    val intervalKm = zrvField(zt("الفترة بالكيلومتر (0 = مش بالكم)","Interval in km (0 = not by km)"), item.intervalKm.toString(), decimal = false)
    val intervalMo = zrvField(zt("الفترة بالشهور (0 = مش بالوقت)","Interval in months (0 = not by time)"), item.intervalMonths.toString(), decimal = false)
    val lastOdo = zrvField(zt("آخر مرة اتعملت عند عداد (كم)","Last done at odometer (km)"), item.lastDoneOdoKm?.roundToInt()?.toString() ?: "", decimal = false)
    val daysAgo = zrvField(zt("آخر مرة من كام يوم؟","Last done how many days ago?"), item.lastDoneMs?.let { ((System.currentTimeMillis() - it) / 86_400_000L).toString() } ?: "", decimal = false)
    val cost = zrvField(zt("التكلفة بالريال (اختياري، عند التسجيل)","Cost in SAR (optional, when recording)"))
    val carRemainingKm = if (item.id == Maintenance.ItemId.OIL) zrvField(
        zt("كيلومترات متبقية لتغيير الزيت من شاشة العربية (للمعايرة)","Km remaining to oil change from the car's display (calibration)"),
        ZrvStore.oilCalibration(prefs)?.let { cal ->
            val odoNow = ZrvStore.odometer(prefs)?.currentKm
            if (odoNow != null) (cal.remainingKmAtEntry - (odoNow - cal.odometerAtEntry)).coerceAtLeast(0.0).roundToInt().toString() else ""
        } ?: "", decimal = false) else null
    val note = EditText(this).apply {
        hint = zt("ملاحظة (اختياري)","Note (optional)")
        setTextColor(themeColor(R.attr.obdTextPrimary)); setHintTextColor(themeColor(R.attr.obdTextSecondary))
    }
    fun save(markDone: Boolean, backdate: Boolean = false) {
        val now = System.currentTimeMillis()
        val odoNow = ZrvStore.odometer(prefs)?.currentKm
        val serviceMs = if (backdate) now - (requireNotNull(daysAgo.num()) * 86400000).toLong() else now
        val updated = item.copy(
            intervalKm = intervalKm.num()?.toInt()?.coerceIn(0, 500_000) ?: item.intervalKm,
            intervalMonths = intervalMo.num()?.toInt()?.coerceIn(0, 240) ?: item.intervalMonths,
            lastDoneMs = if (markDone) serviceMs else daysAgo.num()?.let { now - (it * 86_400_000.0).toLong() } ?: item.lastDoneMs,
            lastDoneOdoKm = if (markDone) (lastOdo.num() ?: odoNow) else lastOdo.num() ?: item.lastDoneOdoKm,
        )
        val newOil = if (!markDone && item.id == Maintenance.ItemId.OIL) {
            val rem = carRemainingKm?.num()
            val odoNow2 = ZrvStore.odometer(prefs)?.currentKm
            if (rem != null && rem >= 0 && odoNow2 != null) com.obdreader.app.obd.OilCalibration(rem, odoNow2, now) else null
        } else null
        val changeOil = item.id == Maintenance.ItemId.OIL && (markDone || newOil != null)
        val entry = if (markDone) Maintenance.HistoryEntry(item.id,serviceMs,updated.lastDoneOdoKm,
            cost.num()?.takeIf { it > 0 },note.text.toString().trim().ifEmpty { null }) else null
        if (!ZrvStore.saveMaintenance(prefs,updated,entry,changeOil,newOil)) {
            toast(zt("تعذر حفظ سجل الصيانة", "Could not save service record"))
            return
        }
        if (markDone) toast(zt("اتسجلت: ${item.id.label}","Recorded: ${item.id.label}"))
        showZrvV2Cards()
        zrvMaintenanceSheet()
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(item.id.label)
        .setMessage(zt("الفترة قابلة للتعديل حسب كتيب العربية/الوكيل، مش مواصفة هوندا رسمية.","The interval is editable per the owner manual/dealer; it is not an official Honda specification."))
        .setView(zrvForm(*listOfNotNull(intervalKm, intervalMo, lastOdo, daysAgo, carRemainingKm, cost, note).toTypedArray()))
        .setPositiveButton(zt("تم عملها النهارده","Done today"), null)
        .setNeutralButton(zt("حفظ أو تسجيل سابق","Save edits or log past service"), null)
        .setNegativeButton(R.string.vehicle_cancel, null)
        .show().also { form ->
            for (button in listOf(-1, -3)) form.getButton(button).setOnClickListener {
                if (intervalKm.validNumber(500000.0, whole = true) && intervalMo.validNumber(240.0, whole = true) &&
                    lastOdo.validNumber(9999999.0) && daysAgo.validNumber(36500.0, whole = true) &&
                    carRemainingKm?.validNumber(500000.0) != false && cost.validNumber(9999999.0)) {
                    form.dismiss()
                    if (button == -3 && daysAgo.num() != null) {
                        MaterialAlertDialogBuilder(this).setMessage(zt("تسجيل هذه الصيانة السابقة بالتكلفة؟","Log this past service with its cost?"))
                            .setNegativeButton(zt("تعديل فقط","Edit only")) { _, _ -> save(false) }
                            .setPositiveButton(zt("تسجيل","Log service")) { _, _ -> save(true, true) }.show()
                    } else save(button == -1)
                }
            }
        }
}


internal fun MainActivity.zrvRangeDialog() {
    val saved = ZrvStore.dashRange(prefs)
    val range = zrvField(zt("المدى الحالي على التابلوه (كم)","Current dashboard range (km)"), decimal=false)
    val avg = zrvField(zt("متوسط التابلوه (لتر/100 كم)","Dashboard average (L/100 km)"))
    val trip = zrvField(zt("مسافة الرحلة لنفس المتوسط (كم، اختياري)","Matching trip distance (km, optional)"))
    val intro = TextView(this).apply {
        setTextColor(themeColor(R.attr.obdTextSecondary))
        val last = saved?.let {
            val date = SimpleDateFormat("d MMM HH:mm",Locale.getDefault()).format(Date(it.atMs))
            zt("مقارنات المعايرة","Calibration intervals") + "  " + it.observations + "  ·  ×" + fmt(it.gain,2) + "\n" +
                zt("آخر إدخال","Last entry") + "  " + date + "\n\u2066" + it.km + " km  ·  " + fmt(it.l100) + " L/100 km\u2069\n\n"
        }.orEmpty()
        text = last + zt("أدخل القراءات بعد 10 كم أو أكتر لتحسين تقدير المدى. اكتب مسافة Trip A لو المتوسط لنفس الرحلة، وإلا بنفترض 100 كم كبداية. حدّث الأرقام بعد التفويل أو تصفير الرحلة أو القيادة من غير اتصال.",
            "Re-enter readings after at least 10 km to refine range. Enter Trip A distance only if its average matches. Otherwise we use a 100 km starting weight. Refresh after refuelling, trip reset or unrecorded driving.")
    }
    fun caption(field: EditText) = TextView(this).apply {
        text = field.hint
        field.hint = null
        field.id = View.generateViewId()
        labelFor = field.id
        setTextColor(themeColor(R.attr.obdTextPrimary))
        setPadding(0,dp(14f).toInt(),0,0)
    }
    val builder = MaterialAlertDialogBuilder(this).setTitle(zt("ضبط مدى التابلوه","Dashboard range"))
        .setView(zrvForm(intro,caption(range),range,caption(avg),avg,caption(trip),trip))
    if (saved != null) builder.setNeutralButton(zt("مسح","Clear")) { _,_ ->
        prefs.edit().remove(com.obdreader.app.obd.DashRange.KEY).apply()
        showZrvV2Cards()
    }
    saveForm(builder, {
        range.validNumber(3000.0,required=true,whole=true) && avg.validNumber(100.0,true,true) && trip.validNumber(999999.0,positive=true) &&
            (trip.text.isBlank() || trip.num()!! >= 0.1 || run { trip.error = getString(R.string.vehicle_invalid); false }) &&
            (avg.num()!! >= 0.1 || run { avg.error = getString(R.string.vehicle_invalid); false })
    }) {
        val estimate=ZrvStore.dashEstimate(prefs)
        val entered=range.num()!!.toInt()
        ZrvStore.setDashRange(prefs,entered,avg.num()!!,trip.num())
        val updated=ZrvStore.dashRange(prefs)
        if (saved!=null && updated!=null) {
            val learned=updated.observations>saved.observations
            val difference=if (learned && estimate!=null) "Δ "+fmt(entered-estimate.km,1)+" km · " else ""
            toast(difference+if (learned) zt("تم تحديث المعايرة","Calibration updated")
                else zt("تم حفظ المرجع فقط، الفترة غير مؤهلة للمعايرة","Reference saved only, interval not eligible"))
        }
        showZrvV2Cards()
    }
}

internal fun MainActivity.zrvReserveDialog() {
    val labels = (0..com.obdreader.app.obd.FuelReserve.MAX_BARS).map { b ->
        zt("$b شرطة (${fmt(com.obdreader.app.obd.FuelLevel.litresForBars(b))} لتر)" + if (b == ZrvStore.reserveBars(prefs)) " ✓" else "",
           "$b bars (${fmt(com.obdreader.app.obd.FuelLevel.litresForBars(b))} L)" + if (b == ZrvStore.reserveBars(prefs)) " ✓" else "")
    }.toTypedArray()
    com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
        .setTitle(zt("احتياطي التنبيه فقط", "Warning reserve only"))
        .setNeutralButton(zt("ضبط مدى التابلوه","Set dashboard range")) { _,_ -> zrvRangeDialog() }
        .setItems(labels) { _, which ->
            ZrvStore.setReserveBars(prefs, which)
            showZrvV2Cards()
            recreate()
        }.show()
}
