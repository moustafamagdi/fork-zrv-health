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
        lines += if (instant != null) "دلوقتي: ${fmt(instant)} لتر/100كم"
        else "دلوقتي (واقف): ${fmt(live.flowLph, 2)} لتر/ساعة"
        lines += "الرحلة دي: ${fmt(live.tripLitres, 2)} لتر" +
            (live.tripAvgL100?.let { " · متوسط ${fmt(it)} لتر/100كم" } ?: "") +
            (price?.let { " · حوالي ${fmt(live.tripLitres * it, 0)} ريال" } ?: "")
        if (live.idleLitres >= 0.05) lines += "منها وانت واقف والموتور شغال: ${fmt(live.idleLitres, 2)} لتر"
    } else {
        lines += "محسوب من حساس الهواء MAF وlambda — وصّل الـadapter وشغّل العربية عشان يبدأ الحساب"
    }
    FuelAverages.recentL100(tripHistory())?.let {
        lines += "متوسط آخر رحلات مسجلة: ${fmt(it)} لتر/100كم (تقديري)"
    }
    lines += if (calibration != null)
        "المعايرة: معاير على تفويلات كاملة (معامل تصحيح ${fmt(calibration.factor, 2)})"
    else
        "المعايرة: غير معاير — سجّل تفويلتين على تنك مليان عشان نظبط الرقم على عربيتك"
    price?.let { lines += "سعر اللتر المدخّل: ${fmt(it, 2)} ريال" }
    findViewById<TextView>(R.id.fuelSummary)?.let { if (it.text.toString() != lines.joinToString("\n")) it.text = lines.joinToString("\n") }

    val odo = ZrvStore.odometer(prefs)
    val items = ZrvStore.maintItems(prefs)
    val now = System.currentTimeMillis()
    val mLines = mutableListOf<String>()
    if (odo == null) {
        mLines += "دخّل عداد العربية الحالي من «تعديل العداد» عشان نبدأ المتابعة (العداد مش بييجي من العربية، بنزوّده من الرحلات المسجلة)"
    } else {
        mLines += "العداد التقديري: ${fmtKm(odo.currentKm)} كم"
        val oil = items.first { it.id == Maintenance.ItemId.OIL }
        val tripsSince = tripHistory().filter { oil.lastDoneMs == null || it.startedAt >= oil.lastDoneMs }
        val oilLife = OilLife.estimate(oil, now, odo.currentKm, tripsSince)
        if (oilLife == null) mLines += "عمر الزيت: بيانات غير كافية — دخّل آخر تغيير زيت من مركز الصيانات"
        else {
            mLines += "عمر الزيت التقديري المتبقي: ${oilLife.remainingPct}%" +
                (oilLife.estimatedKmLeft?.let { " · حوالي ${fmtKm(it.toDouble())} كم" } ?: "")
            oilLife.reasonsAr.forEach { mLines += "· $it" }
        }
        Maintenance.nextDue(items, now, odo.currentKm)?.let { d ->
            mLines += "أقرب صيانة: ${d.item.id.labelAr} — ${zrvDueText(d)}"
        }
    }
    findViewById<TextView>(R.id.maintSummary)?.let { if (it.text.toString() != mLines.joinToString("\n")) it.text = mLines.joinToString("\n") }
}

private fun zrvDueText(d: Maintenance.Due): String {
    val parts = mutableListOf<String>()
    d.remainingKm?.let { parts += if (it < 0) "عدّت بـ${fmtKm(-it)} كم" else "فاضل ${fmtKm(it)} كم" }
    d.remainingDays?.let { parts += if (it < 0) "عدّت بـ${-it} يوم" else "فاضل $it يوم" }
    val status = when (d.status) {
        Maintenance.Status.OVERDUE -> "مستحقة دلوقتي"
        Maintenance.Status.SOON -> "قربت"
        Maintenance.Status.OK -> "تمام"
        Maintenance.Status.UNKNOWN -> "مش معروف آخر مرة"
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
    val litres = zrvField("اللترات اللي فوّلتها")
    val odo = zrvField("عداد العربية دلوقتي (كم)", ZrvStore.odometer(prefs)?.currentKm?.roundToInt()?.toString() ?: "")
    val price = zrvField("سعر اللتر (ريال، اختياري)", ZrvStore.fuelPrice(prefs)?.toString() ?: "")
    val full = CheckBox(this).apply { text = "التنك اتملى على الآخر"; setTextColor(themeColor(R.attr.obdTextPrimary)) }
    MaterialAlertDialogBuilder(this)
        .setTitle("تسجيل تفويلة")
        .setMessage("المعايرة بتتحسب من تفويلتين على تنك مليان: اللترات اللي فوّلتها مقابل اللي البرنامج قدّره بينهم.")
        .setView(zrvForm(litres, odo, price, full))
        .setPositiveButton("حفظ") { _, _ ->
            val l = litres.num()
            if (l == null || l <= 0 || l >= 200) { toast("دخّل عدد لترات صحيح"); return@setPositiveButton }
            val p = price.num()?.takeIf { it > 0 }
            if (p != null) ZrvStore.setFuelPrice(prefs, p)
            ZrvStore.addFillUp(prefs, FillUp(System.currentTimeMillis(), l, odo.num(), full.isChecked, p, ZrvStore.estTotalRaw(prefs)))
            // A fill-up odometer is also a good moment to rebase the estimated odometer.
            odo.num()?.takeIf { it > 0 }?.let { ZrvStore.setOdometer(prefs, OdometerEstimate(it, System.currentTimeMillis())) }
            val cal = ZrvStore.calibration(prefs)
            toast(if (cal != null) "اتسجلت، والاستهلاك بقى معاير (معامل ${fmt(cal.factor, 2)})" else "اتسجلت التفويلة")
            showZrvV2Cards()
        }
        .setNegativeButton("إلغاء", null)
        .show()
}

internal fun MainActivity.zrvPriceDialog() {
    val price = zrvField("سعر اللتر (ريال)", ZrvStore.fuelPrice(prefs)?.toString() ?: "")
    MaterialAlertDialogBuilder(this)
        .setTitle("سعر لتر البنزين")
        .setMessage("بيستخدم في تقدير تكلفة الرحلة بس، وانت اللي بتحدّثه.")
        .setView(zrvForm(price))
        .setPositiveButton("حفظ") { _, _ ->
            val p = price.num()
            if (p == null || p <= 0) { toast("دخّل سعر صحيح"); return@setPositiveButton }
            ZrvStore.setFuelPrice(prefs, p); showZrvV2Cards()
        }
        .setNegativeButton("إلغاء", null)
        .show()
}

internal fun MainActivity.zrvOdometerDialog() {
    val current = ZrvStore.odometer(prefs)
    val odo = zrvField("عداد العربية الحالي (كم)", current?.currentKm?.roundToInt()?.toString() ?: "", decimal = false)
    MaterialAlertDialogBuilder(this)
        .setTitle("عداد العربية")
        .setMessage("العداد مش بييجي من العربية (مفيش قراءة عداد في الـOBD عندك). دخّله زي ما هو في التابلوه، والبرنامج هيزوّده بمسافة الرحلات المسجلة، وصحّحه أي وقت.")
        .setView(zrvForm(odo))
        .setPositiveButton("حفظ") { _, _ ->
            val km = odo.num()
            if (km == null || km < 0) { toast("دخّل عداد صحيح"); return@setPositiveButton }
            ZrvStore.setOdometer(prefs, OdometerEstimate(km, System.currentTimeMillis()))
            showZrvV2Cards()
        }
        .setNegativeButton("إلغاء", null)
        .show()
}

internal fun MainActivity.zrvMaintenanceSheet() {
    val sheet = BottomSheetDialog(this)
    val pad = dp(20f).toInt()
    val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(pad, dp(8f).toInt(), pad, dp(24f).toInt()) }
    body.addView(TextView(this).apply {
        text = "مركز الصيانات"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f); typeface = titleTypeface(); setTextColor(themeColor(R.attr.obdTextPrimary))
    })
    body.addView(TextView(this).apply {
        text = "الفترات دي قيم افتراضية قابلة للتعديل، مش مواصفات هوندا الرسمية — امشِ على كتيب العربية والوكيل. دوس على أي بند لتعديله أو تسجيل إنه اتعمل."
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
                text = item.id.labelAr
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); typeface = uiTypeface(600)
                setTextColor(themeColor(if (due.status == Maintenance.Status.OVERDUE) R.attr.obdWarn else R.attr.obdTextPrimary))
            })
            addView(TextView(this@zrvMaintenanceSheet).apply {
                val interval = listOfNotNull(
                    item.intervalKm.takeIf { it > 0 }?.let { "كل ${fmtKm(it.toDouble())} كم" },
                    item.intervalMonths.takeIf { it > 0 }?.let { "أو $it شهر" },
                ).joinToString(" ")
                val last = if (item.lastDoneMs == null && item.lastDoneOdoKm == null) "آخر مرة: مش مسجلة"
                else "آخر مرة: " + listOfNotNull(
                    item.lastDoneOdoKm?.let { "عند ${fmtKm(it)} كم" },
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
            text = "سجل الصيانات"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f); typeface = uiTypeface(600); setTextColor(themeColor(R.attr.obdTextPrimary))
            setPadding(0, dp(10f).toInt(), 0, dp(6f).toInt())
        })
        val day = SimpleDateFormat("d MMM yyyy", Locale.getDefault())
        body.addView(TextView(this).apply {
            text = history.joinToString("\n") { h ->
                "· ${h.id.labelAr} — ${day.format(Date(h.atMs))}" +
                    (h.odometerKm?.let { " · ${fmtKm(it)} كم" } ?: "") +
                    (h.costSar?.let { " · ${fmt(it, 0)} ريال" } ?: "") +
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
    val intervalKm = zrvField("الفترة بالكيلومتر (0 = مش بالكم)", item.intervalKm.toString(), decimal = false)
    val intervalMo = zrvField("الفترة بالشهور (0 = مش بالوقت)", item.intervalMonths.toString(), decimal = false)
    val lastOdo = zrvField("آخر مرة اتعملت عند عداد (كم)", item.lastDoneOdoKm?.roundToInt()?.toString() ?: "", decimal = false)
    val daysAgo = zrvField("آخر مرة من كام يوم؟", item.lastDoneMs?.let { ((System.currentTimeMillis() - it) / 86_400_000L).toString() } ?: "", decimal = false)
    val cost = zrvField("التكلفة بالريال (اختياري، عند التسجيل)")
    val note = EditText(this).apply {
        hint = "ملاحظة (اختياري)"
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
            toast("اتسجلت: ${item.id.labelAr}")
        }
        showZrvV2Cards()
        zrvMaintenanceSheet()
    }
    MaterialAlertDialogBuilder(this)
        .setTitle(item.id.labelAr)
        .setMessage("الفترة قابلة للتعديل حسب كتيب العربية/الوكيل، مش مواصفة هوندا رسمية.")
        .setView(zrvForm(intervalKm, intervalMo, lastOdo, daysAgo, cost, note))
        .setPositiveButton("تم عملها النهارده") { _, _ -> save(markDone = true) }
        .setNeutralButton("حفظ التعديلات") { _, _ -> save(markDone = false) }
        .setNegativeButton("إلغاء", null)
        .show()
}
