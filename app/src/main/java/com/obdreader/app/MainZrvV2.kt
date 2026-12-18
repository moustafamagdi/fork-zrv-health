package com.obdreader.app

import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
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
    val live = DriveScorer.liveFuel.value
    val speed = ObdSession.state.value.readings["0D"]
    val lines = mutableListOf<String>()
    if (live?.flowLph != null) {
        val instant = FuelMath.instantL100(live.flowLph, speed)
        lines += if (instant != null) zt("دلوقتي: ${fmt(instant)} لتر/100كم","Now: ${fmt(instant)} L/100 km")
        else zt("دلوقتي (واقف): ${fmt(live.flowLph, 2)} لتر/ساعة","Now (stationary): ${fmt(live.flowLph, 2)} L/h")
        lines += zt("الرحلة دي: ${fmt(live.tripLitres, 2)} لتر","This trip: ${fmt(live.tripLitres, 2)} L") +
            (live.tripAvgL100?.let { zt(" · متوسط ${fmt(it)} لتر/100كم"," · average ${fmt(it)} L/100 km") } ?: "") +
            (price?.let { zt(" · حوالي ${fmt(live.tripLitres * it, 0)} ريال"," · about ${fmt(live.tripLitres * it, 0)} SAR") } ?: "")
        if (live.idleLitres >= 0.05) lines += zt("منها وانت واقف والموتور شغال: ${fmt(live.idleLitres, 2)} لتر","Of that, while idling: ${fmt(live.idleLitres, 2)} L")
    } else {
        lines += zt("محسوب من حساس الهواء MAF وlambda — وصّل الـadapter وشغّل العربية عشان يبدأ الحساب","Calculated from the MAF sensor and lambda — connect the adapter and start the car to begin")
    }
    FuelAverages.recentL100(tripHistory())?.let {
        lines += zt("متوسط آخر رحلات مسجلة: ${fmt(it)} لتر/100كم (تقديري)","Average of recent recorded trips: ${fmt(it)} L/100 km (estimated)")
    }
    lines += if (calibration != null)
        zt("المعايرة: معاير على تفويلات كاملة (معامل تصحيح ${fmt(calibration.factor, 2)})","Calibration: calibrated on full fill-ups (correction factor ${fmt(calibration.factor, 2)})")
    else
        zt("المعايرة: غير معاير — سجّل تفويلتين على تنك مليان عشان نظبط الرقم على عربيتك","Calibration: not calibrated — record two full-tank fill-ups to tune it to your car")
    price?.let { lines += zt("سعر اللتر المدخّل: ${fmt(it, 2)} ريال","Entered fuel price: ${fmt(it, 2)} SAR/L") }
    findViewById<TextView>(R.id.fuelSummary)?.let { if (it.text.toString() != lines.joinToString("\n")) it.text = lines.joinToString("\n") }

    val odo = ZrvStore.odometer(prefs)
    val items = ZrvStore.maintItems(prefs)
    val now = System.currentTimeMillis()
    val mLines = mutableListOf<String>()
    if (odo == null) {
        mLines += zt("دخّل عداد العربية الحالي من «تعديل العداد» عشان نبدأ المتابعة (العداد مش بييجي من العربية، بنزوّده من الرحلات المسجلة)","Enter the current odometer under Edit odometer to start tracking (the car does not report it; we advance it from recorded trips)")
    } else {
        mLines += zt("العداد التقديري: ${fmtKm(odo.currentKm)} كم","Estimated odometer: ${fmtKm(odo.currentKm)} km")
        val oil = items.first { it.id == Maintenance.ItemId.OIL }
        val tripsSince = tripHistory().filter { oil.lastDoneMs == null || it.startedAt >= oil.lastDoneMs }
        val oilLife = OilLife.estimate(oil, now, odo.currentKm, tripsSince)
        if (oilLife == null) mLines += zt("عمر الزيت: بيانات غير كافية — دخّل آخر تغيير زيت من مركز الصيانات","Oil life: not enough data — enter the last oil change in the maintenance center")
        else {
            mLines += zt("عمر الزيت التقديري المتبقي: ${oilLife.remainingPct}%","Estimated oil life remaining: ${oilLife.remainingPct}%") +
                (oilLife.estimatedKmLeft?.let { zt(" · حوالي ${fmtKm(it.toDouble())} كم"," · about ${fmtKm(it.toDouble())} km") } ?: "")
            oilLife.reasonsAr.forEach { mLines += "· $it" }
        }
        Maintenance.nextDue(items, now, odo.currentKm)?.let { d ->
            mLines += zt("أقرب صيانة: ${d.item.id.label} — ${zrvDueText(d)}","Next service: ${d.item.id.label} — ${zrvDueText(d)}")
        }
    }
    findViewById<TextView>(R.id.maintSummary)?.let { if (it.text.toString() != mLines.joinToString("\n")) it.text = mLines.joinToString("\n") }
}

private fun zrvDueText(d: Maintenance.Due): String {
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
        setText(value)
        inputType = InputType.TYPE_CLASS_NUMBER or if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0
        setTextColor(themeColor(R.attr.obdTextPrimary))
        setHintTextColor(themeColor(R.attr.obdTextSecondary))
    }

private fun MainActivity.zrvForm(vararg views: View): ScrollView {
    val pad = dp(20f).toInt()
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8f).toInt(), pad, dp(8f).toInt()) }
    views.forEach { body.addView(it) }
    return ScrollView(this).apply { addView(body) }
}

private fun EditText.num(): Double? = text.toString().trim().replace(',', '.').toDoubleOrNull()

internal fun MainActivity.zrvFillUpDialog() {
    val litres = zrvField(zt("اللترات اللي فوّلتها","Litres filled"))
    val odo = zrvField(zt("عداد العربية دلوقتي (كم)","Current odometer (km)"), ZrvStore.odometer(prefs)?.currentKm?.roundToInt()?.toString() ?: "")
    val price = zrvField(zt("سعر اللتر (ريال، اختياري)","Fuel price (SAR/L, optional)"), ZrvStore.fuelPrice(prefs)?.toString() ?: "")
    val full = CheckBox(this).apply { text = zt("التنك اتملى على الآخر","Tank filled completely"); setTextColor(themeColor(R.attr.obdTextPrimary)) }
    MaterialAlertDialogBuilder(this)
        .setTitle(zt("تسجيل تفويلة","Record fill-up"))
        .setMessage(zt("المعايرة بتتحسب من تفويلتين على تنك مليان: اللترات اللي فوّلتها مقابل اللي البرنامج قدّره بينهم.","Calibration is calculated from two full-tank fill-ups: litres you added versus what the app estimated between them."))
        .setView(zrvForm(litres, odo, price, full))
        .setPositiveButton(zt("حفظ","Save")) { _, _ ->
            val l = litres.num()
            if (l == null || l <= 0 || l >= 200) { toast(zt("دخّل عدد لترات صحيح","Enter a valid number of litres")); return@setPositiveButton }
            val p = price.num()?.takeIf { it > 0 }
            if (p != null) ZrvStore.setFuelPrice(prefs, p)
            ZrvStore.addFillUp(prefs, FillUp(System.currentTimeMillis(), l, odo.num(), full.isChecked, p, ZrvStore.estTotalRaw(prefs)))
            // A fill-up odometer is also a good moment to rebase the estimated odometer.
            odo.num()?.takeIf { it > 0 }?.let { ZrvStore.setOdometer(prefs, OdometerEstimate(it, System.currentTimeMillis())) }
            val cal = ZrvStore.calibration(prefs)
            toast(if (cal != null) zt("اتسجلت، والاستهلاك بقى معاير (معامل ${fmt(cal.factor, 2)})","Recorded, and consumption is now calibrated (factor ${fmt(cal.factor, 2)})") else zt("اتسجلت التفويلة","Fill-up recorded"))
            showZrvV2Cards()
        }
        .setNegativeButton(zt("إلغاء","Cancel"), null)
        .show()
}

internal fun MainActivity.zrvPriceDialog() {
    val price = zrvField(zt("سعر اللتر (ريال)","Fuel price (SAR/L)"), ZrvStore.fuelPrice(prefs)?.toString() ?: "")
    MaterialAlertDialogBuilder(this)
        .setTitle(zt("سعر لتر البنزين","Fuel price per litre"))
        .setMessage(zt("بيستخدم في تقدير تكلفة الرحلة بس، وانت اللي بتحدّثه.","Used only to estimate trip cost, and you update it yourself."))
        .setView(zrvForm(price))
        .setPositiveButton(zt("حفظ","Save")) { _, _ ->
            val p = price.num()
            if (p == null || p <= 0) { toast(zt("دخّل سعر صحيح","Enter a valid price")); return@setPositiveButton }
            ZrvStore.setFuelPrice(prefs, p); showZrvV2Cards()
        }
        .setNegativeButton(zt("إلغاء","Cancel"), null)
        .show()
}

internal fun MainActivity.zrvOdometerDialog() {
    val current = ZrvStore.odometer(prefs)
    val odo = zrvField(zt("عداد العربية الحالي (كم)","Current odometer (km)"), current?.currentKm?.roundToInt()?.toString() ?: "", decimal = false)
    MaterialAlertDialogBuilder(this)
        .setTitle(zt("عداد العربية","Car odometer"))
        .setMessage(zt("العداد مش بييجي من العربية (مفيش قراءة عداد في الـOBD عندك). دخّله زي ما هو في التابلوه، والبرنامج هيزوّده بمسافة الرحلات المسجلة، وصحّحه أي وقت.","The car does not report the odometer over OBD. Enter it as shown on the dash; the app advances it by recorded trip distance, and you can correct it any time."))
        .setView(zrvForm(odo))
        .setPositiveButton(zt("حفظ","Save")) { _, _ ->
            val km = odo.num()
            if (km == null || km < 0) { toast(zt("دخّل عداد صحيح","Enter a valid odometer")); return@setPositiveButton }
            ZrvStore.setOdometer(prefs, OdometerEstimate(km, System.currentTimeMillis()))
            showZrvV2Cards()
        }
        .setNegativeButton(zt("إلغاء","Cancel"), null)
        .show()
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
    val note = EditText(this).apply {
        hint = zt("ملاحظة (اختياري)","Note (optional)")
        setTextColor(themeColor(R.attr.obdTextPrimary)); setHintTextColor(themeColor(R.attr.obdTextSecondary))
    }
    fun save(markDone: Boolean) {
        val now = System.currentTimeMillis()
        val odoNow = ZrvStore.odometer(prefs)?.currentKm
        val updated = item.copy(
            intervalKm = intervalKm.num()?.toInt()?.coerceIn(0, 500_000) ?: item.intervalKm,
            intervalMonths = intervalMo.num()?.toInt()?.coerceIn(0, 240) ?: item.intervalMonths,
            lastDoneMs = if (markDone) now else daysAgo.num()?.let { now - (it * 86_400_000.0).toLong() } ?: item.lastDoneMs,
            lastDoneOdoKm = if (markDone) (lastOdo.num() ?: odoNow) else lastOdo.num() ?: item.lastDoneOdoKm,
        )
        ZrvStore.setMaintItems(prefs, ZrvStore.maintItems(prefs).map { if (it.id == item.id) updated else it })
        if (markDone) {
            ZrvStore.addMaintHistory(prefs, Maintenance.HistoryEntry(
                item.id, now, updated.lastDoneOdoKm, cost.num()?.takeIf { it > 0 },
                note.text.toString().trim().ifEmpty { null }))
            toast(zt("اتسجلت: ${item.id.label}","Recorded: ${item.id.label}"))
        }
        showZrvV2Cards()
        zrvMaintenanceSheet()
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(item.id.label)
        .setMessage(zt("الفترة قابلة للتعديل حسب كتيب العربية/الوكيل، مش مواصفة هوندا رسمية.","The interval is editable per the owner manual/dealer; it is not an official Honda specification."))
        .setView(zrvForm(intervalKm, intervalMo, lastOdo, daysAgo, cost, note))
        .setPositiveButton(zt("تم عملها النهارده","Done today")) { _, _ -> save(markDone = true) }
        .setNeutralButton(zt("حفظ التعديلات","Save changes")) { _, _ -> save(markDone = false) }
        .setNegativeButton(zt("إلغاء","Cancel"), null)
        .show()
}
