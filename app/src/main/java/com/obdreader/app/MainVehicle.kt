package com.obdreader.app

import android.content.Intent
import android.view.View
import android.widget.Button
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.obd.*
import com.obdreader.app.session.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private fun t(ar: String, en: String) = AppLanguage.t(ar, en)
private fun date(ms: Long) = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(ms))
private fun number(v: Double?) = v?.let { String.format(Locale.US, "%.1f", it) } ?: "—"

internal fun MainActivity.vehicleTools() {
    val state = ObdSession.state.value
    val now = android.os.SystemClock.elapsedRealtime()
    if (state.isConnected && !state.isDemo && (state.readings["0D"] ?: 0.0) > 0) {
        toast(t("توقف أولاً", "Park before opening details"))
        return
    }
    choiceSheet(t("تفاصيل السيارة", "Vehicle details")) { body, sheet ->
        fun action(text: String, run: () -> Unit) {
            body.addView(Button(this).apply {
                this.text = text
                isAllCaps = false
                minimumHeight = dp(48f).toInt()
                setOnClickListener { sheet.dismiss(); run() }
            })
        }
        if (!ObdSession.isActive) {
            sheetNote(body, t("اختر المحول. البلوتوث للأجهزة المقترنة، والموقع اختياري للمسار والسرعة.",
                "Choose the paired adapter. Bluetooth access lets the phone connect. Route and GPS speed are optional."))
            action(t("اختيار محول", "Choose adapter")) { showConnectSheet() }
            action(t("تجربة رحلة", "Preview sample drive")) { findViewById<View>(R.id.demoButton).performClick() }
        }
        val report = buildString {
            appendLine(when {
                state.isDemo -> t("بيانات تجريبية", "Sample drive")
                state.isConnected -> t("المحول متصل", "Adapter connected")
                else -> t("غير متصل", "Disconnected")
            })
            for ((pid, unit) in listOf("0D" to "km/h", "0C" to "rpm", "05" to "°C", "5C" to "°C")) {
                val age = state.sampledAt[pid]?.let { (now - it) / 1000 }
                val last = state.readings[pid]
                val value = when {
                    !state.isConnected -> t("غير متصل", "Disconnected")
                    pid in state.unsupported -> t("غير مدعوم", "Unsupported")
                    last == null || age == null -> t("بانتظار القراءة", "Waiting")
                    age > 15 -> t("آخر قراءة", "Last seen") + " " + number(last) + " " + unit + " · " + age + " s"
                    else -> number(last) + " " + unit + " · " + age + " s"
                }
                val source = state.standIns[pid] ?: pid
                val name = when (pid) {
                    "05" -> t("مياه التبريد", "Coolant")
                    "5C" -> t("حرارة زيت المحرك", "Engine oil temperature")
                    else -> ""
                }
                appendLine(name + " \u2066ECU " + source + "\u2069 · " + value)
            }
            appendLine(t("حرارة زيت الفتيس CVT", "CVT fluid temperature") + " · " +
                (ObdSession.freshCvt()?.let { number(it) + " °C" } ?: t("غير متاحة", "Unavailable")))
            appendLine(t("تقدير الوقود · آخر تفويلة كاملة", "Calculated fuel · last full fill") + " " +
                (ZrvStore.fillUps(prefs).lastOrNull { it.fullTank }?.let { date(it.atMs) } ?: "—"))
            append(t("أعد فتح التفاصيل لتحديث القراءات", "Reopen for updated readings"))
        }
        if (!state.isConnected) VehicleSnapshot.parse(prefs.getString(VehicleSnapshot.KEY,null))?.let { v ->
            fun value(x: Double?,unit: String) = if (x == null) "—" else "\u2066" + number(x) + " " + unit + "\u2069"
            sheetNote(body, listOf(
                t("آخر قراءات محفوظة · ","Last saved readings · ") + date(v.time),
                t("مياه التبريد","Coolant") + "  " + value(v.coolant,"°C"),
                t("زيت الفتيس CVT","CVT fluid") + "  " + value(v.cvt,"°C"),
                t("زيت المحرك","Engine oil") + "  " + value(v.oil,"°C"),
                value(v.volts,"V") + "   ·   " + value(v.speed,"km/h") + "   ·   " + value(v.rpm,"RPM")
            ).joinToString("\n"))
        }
        action(t("صحة اتصال الأدابتر","Adapter connection health")) {
            val info = android.widget.TextView(this).apply { textSize=16f; setPadding(48,24,48,24) }
            val dialog = MaterialAlertDialogBuilder(this).setTitle(t("اتصال الأدابتر","Adapter connection"))
                .setView(info).setPositiveButton(android.R.string.ok,null).show()
            val job = lifecycleScope.launch {
                while (dialog.isShowing) {
                    val s = ObdSession.state.value
                    val stats = ObdSession.replies.stats()
                    info.text = buildString {
                        appendLine(if(s.isConnected) s.adapterName ?: t("متصل","Connected") else t("غير متصل","Disconnected"))
                        if (s.isConnected) {
                            appendLine(t("قراءات في الثانية  ","Readings/s  ")+number(s.rate))
                            if (stats!=null) {
                                appendLine(t("دورات القراءة الأخيرة  ","Recent rounds  ")+stats.count)
                                appendLine(t("متوسط الدورة  ","Mean round  ")+number(stats.average)+" ms")
                                appendLine(t("الردود المتاحة  ","Requests answered  ")+number(stats.percent)+"%")
                                appendLine(t("دورات أطول من ثانيتين  ","Rounds over 2 s  ")+stats.slow)
                            }
                            appendLine()
                            appendLine(t("منذ آخر قراءة","Time since last reading"))
                            for ((pid,name) in listOf("0D" to t("سرعة","Speed"),"0C" to "RPM","10" to "MAF","05" to t("مياه","Coolant"),"5C" to t("زيت المحرك","Oil"))) {
                                val last = s.sampledAt[pid]?.takeIf { s.readings[pid]!=null }
                                appendLine(name+"   "+(last?.let { number((android.os.SystemClock.elapsedRealtime()-it)/1000.0)+" s" } ?: "—"))
                            }
                        }
                        appendLine(t("دفعات في الانتظار  ","Pending uploads  ")+ZrvTelemetry.pendingCount(this@vehicleTools))
                        append(t("دفعات مرفوضة  ","Rejected uploads  ")+ZrvTelemetry.rejectedCount(this@vehicleTools))
                    }
                    kotlinx.coroutines.delay(1000)
                }
            }
            dialog.setOnDismissListener { job.cancel() }
        }
        sheetNote(body, report)
        action(t("التقرير الأسبوعي","Weekly report")) { weeklyReport() }
        action(t("فحص حرارة زيت المحرك · هوندا", "Honda engine oil temperature test")) { oilTemperatureTest() }
        action(t("ضبط مدى التابلوه بالكيلومتر","Set dashboard range in km")) { zrvRangeDialog() }
        action(t("سجل الوقود", "Fuel journal")) { fuelJournal() }
        val odo = ZrvStore.odometer(prefs)
        val due = Maintenance.nextDue(ZrvStore.maintItems(prefs), System.currentTimeMillis(), odo?.currentKm)
        val key = "snooze_" + prefs.getString(CarProfiles.ACTIVE, "default") + "_" + due?.item?.id
        if (due != null && prefs.getLong(key, 0) <= System.currentTimeMillis()) {
            sheetNote(body, due.item.id.label + " · " + zrvDueText(due))
            action(t("تأجيل التذكير ٧ أيام", "Snooze here for 7 days")) {
                prefs.edit().putLong(key, System.currentTimeMillis() + 604800000L).apply()
            }
        }
        sheetNote(body, t("تعديل العداد اليدوي", "Manual mileage correction") + " · " +
            (odo?.let { date(it.baseAtMs) + " · " + number(it.baseKm) + " km" } ?: "—") + "\n" +
            t("تقديرات الزيت والفتيس تعتمد على الرحلات المسجلة فقط.", "Oil and CVT estimates use recorded trips only."))
        action(t("سجل الصيانة", "Service timeline")) { zrvMaintenanceSheet() }
        action(t("معاينة تقرير الورشة", "Preview workshop report")) { workshopPreview() }
        val trip = ZrvStore.trips(prefs).maxByOrNull { it.endedAt }
        if (trip != null) action(t("ملخص آخر رحلة", "Last drive receipt")) { driveReceipt(trip) }
        action(t("معاينة شاشة السيارة", "Car screen preview")) {
            val fuel = ZrvStore.snapshot(prefs)
            val range = fuel?.ranges?.usableRangeKm
            val fresh = state.readings["0D"]?.takeIf { state.isConnected && state.sampledAt["0D"]?.let { now - it in 0L..15000L } == true }
            MaterialAlertDialogBuilder(this).setTitle(t("معاينة القيم", "Value preview"))
                .setMessage(number(fresh) + " km/h\n" + getString(R.string.vehicle_reserve) + " · " + number(range))
                .setPositiveButton(android.R.string.ok, null).show()
        }
    }
}

private fun MainActivity.oilTemperatureTest() {
    val s = ObdSession.state.value
    if (!s.isConnected || s.isDemo) {
        toast(t("وصّل محول العربية أولًا. الفحص غير متاح في الوضع التجريبي.",
            "Connect the vehicle adapter first. This check is unavailable in demo mode."))
        return
    }
    if (s.readings["0D"] != 0.0) {
        toast(t("الفحص محتاج قراءة سرعة صفر والعربية واقفة", "Park and wait for a zero speed reading"))
        return
    }
    val title = t("حرارة زيت المحرك", "Engine oil temperature")
    val hint = t("القراءة القياسية 015C فقط تظهر في الرحلات. قيم هوندا d11 وd14 تجريبية وغير مؤكدة.",
        "Only standard 015C readings appear in trips. Honda d11 and d14 are unverified candidates.")
    MaterialAlertDialogBuilder(this).setTitle(title)
        .setMessage(t("اركن العربية وشد فرامل اليد. الفحص للقراءة فقط، والقراءات الحية هتتوقف مؤقتًا.",
            "Park and apply the parking brake. This read-only check pauses live readings briefly.") + "\n\n" + hint)
        .setNegativeButton(android.R.string.cancel,null)
        .setPositiveButton(t("بدء الفحص","Start test")) { _,_ ->
            val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setMessage(hint)
                .setNegativeButton(t("إيقاف","Stop"),null).show()
            val job = lifecycleScope.launch {
                try {
                    val report = ObdSession.checkEngineOil { dialog.setMessage(it) }
                    dialog.setMessage(report + "\n\n" + hint)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    dialog.setMessage(t("الفحص اتوقف. راجع الاتصال وسرعة السيارة وتأكد إن مفيش فحص تاني شغال.",
                        "Test stopped. Check the connection, vehicle speed and other active scans."))
                } finally {
                    dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).text = t("إغلاق","Close")
                }
            }
            dialog.setOnDismissListener { job.cancel() }
        }.show()
}

private fun MainActivity.fuelJournal() {
    val rows = ZrvStore.fillUps(prefs)
    val stats = VehicleJournal.stats(rows)
    choiceSheet(t("سجل الوقود", "Fuel journal")) { body, sheet ->
        sheetButtons(body, t("إضافة تفويلة", "Record fill-up") to { sheet.dismiss(); zrvFillUpDialog() })
        sheetButtons(body, fuelSyncState() to { sheet.dismiss(); fuelSyncSettings { fuelJournal() } })
        sheetNote(body, t("وسيط الخطأ المطلق", "Median absolute error") + " · " +
            number(stats.medianError) + " L (n=" + stats.samples + ")\n" + number(stats.cost100) + " SAR/100 km")
        if (stats.cost100 == null) sheetNote(body, t("يلزم تفويلتان كاملتان مع العداد وأسعار كل التفويلات بينهما.",
            "Cost requires two full fills with increasing mileage and a price for each refill since the first."))
        rows.lastOrNull()?.let { last ->
            sheetButtons(body, t("تصحيح آخر تفويلة", "Correct last fill-up") to { sheet.dismiss(); correctReceipt(last) })
        }
        val revisions = FillUp.parse(prefs.getString("zrv_fill_revisions", null))
        rows.asReversed().forEach { row ->
            val earlier = revisions.filter { it.atMs == row.atMs }
            if (earlier.isNotEmpty()) sheetNote(body, t("قبل التصحيح", "Previously") + " · " +
                earlier.joinToString { number(it.litres) + " L" })
            val diff = row.predictedLitres?.takeIf { row.fullTank }?.let { row.litres - it }
            sheetNote(body, date(row.atMs) + " · " + (if (row.fullTank) t("كامل", "Full") else t("جزئي", "Partial")) +
                " · " + number(row.litres) + " L · " + number(row.odometerKm) + " km\n" +
                number(row.pricePerLitre?.times(row.litres)) + " SAR · Δ " + number(diff) + " L")
        }
    }
}

private fun MainActivity.workshopPreview() {
    val s = ObdSession.state.value
    val codes = s.codes?.takeIf { s.isConnected }
    if (codes == null) {
        toast(t("لا يوجد فحص مكتمل. اقرأ الأكواد من التشخيص.", "Scan unavailable. Read codes in Diagnostics first."))
        return
    }
    val preview = buildString {
        appendLine(if (s.isDemo) "DEMO · OBD" else "OBD")
        appendLine(date(codes.readAt))
        appendLine(when (VehicleJournal.coverage(codes.stored, codes.pending, codes.permanent)) {
            "partial" -> t("فحص غير مكتمل", "Partial scan")
            "reported" -> t("تم العثور على أكواد", "Codes reported")
            else -> t("لا توجد أكواد في الفحص", "No codes reported")
        })
        appendLine(t("كمبيوتر المحرك فقط", "Engine module only"))
        appendLine(t("مخزنة", "Stored") + " · " + codes.stored.joinToString().ifBlank { "—" })
        appendLine(t("معلقة", "Pending") + " · " + codes.pending.joinToString().ifBlank { "—" })
        appendLine(t("دائمة", "Permanent") + " · " + (codes.permanent?.joinToString()?.ifBlank { "—" } ?: t("غير متاحة", "Unavailable")))
        codes.freezeFrame?.let { frame ->
            appendLine(t("لقطة العطل", "Freeze frame"))
            frame.lines().forEach { appendLine(it) }
            val now = android.os.SystemClock.elapsedRealtime()
            frame.readings.forEach { (item, _) ->
                val live = s.readings[item.pid]
                if (live != null && s.sampledAt[item.pid]?.let { now - it in 0L..15000L } == true)
                    appendLine(t("الآن", "Now") + " · " + item.displayLabel + " " + FreezeFrame.format(item, live))
            }
        }
    }
    MaterialAlertDialogBuilder(this).setTitle(t("تقرير الورشة", "Workshop report")).setMessage(preview)
        .setNegativeButton(R.string.vehicle_cancel, null).setPositiveButton(t("مشاركة", "Share")) { _, _ ->
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, preview)
            }, null))
        }.show()
}

private fun MainActivity.driveReceipt(trip: TripSummary) {
    val files = tripFiles(trip)
    val message = date(trip.endedAt) + "\n" + number(trip.distanceKm) + " km · " + number(trip.fuelLitres) +
        " L\n" + t("مدة الاتصال", "Connected") + " " + trip.connectedSeconds + " s · " +
        t("ملفات التسجيل", "Recordings") + " " + files.size
    choiceSheet(t("ملخص الرحلة", "Drive receipt")) { body, sheet ->
        sheetNote(body, message)
        files.forEach { file ->
            if (file != LogRecorder.active.value?.file) {
                sheetNote(body, file.name)
                val coverage = android.widget.TextView(this)
                body.addView(coverage)
                lifecycleScope.launch {
                    val data = withContext(Dispatchers.IO) {
                        runCatching { file.useLines { VehicleJournal.recording(it) } }.getOrNull()
                    }
                    if (data != null && sheet.isShowing) coverage.text =
                        getString(R.string.vehicle_recording_gaps, number(data.seconds), data.gaps)
                }
                sheetButtons(body, t("حذف المسار فقط", "Remove route only") to {
                    MaterialAlertDialogBuilder(this).setTitle(t("حذف الموقع من الملف المحلي؟", "Remove location from this local file?"))
                        .setMessage(file.name).setNegativeButton(R.string.vehicle_cancel, null)
                        .setPositiveButton(t("حذف", "Remove")) { _, _ ->
                            sheet.dismiss()
                            lifecycleScope.launch {
                                val ok = withContext(Dispatchers.IO) {
                                    runCatching {
                                        check(file != LogRecorder.active.value?.file)
                                        VehicleJournal.removeRoute(file)
                                    }.isSuccess
                                }
                                toast(if (ok) t("تم حذف المسار", "Route removed") else t("تعذر الحذف", "Could not remove route"))
                            }
                        }.show()
                })
            }
        }
    }
}

internal fun MainActivity.weeklyReport() {
    val calendar = java.util.Calendar.getInstance()
    val end = calendar.timeInMillis+1
    calendar.set(java.util.Calendar.HOUR_OF_DAY,0)
    calendar.set(java.util.Calendar.MINUTE,0)
    calendar.set(java.util.Calendar.SECOND,0)
    calendar.set(java.util.Calendar.MILLISECOND,0)
    calendar.add(java.util.Calendar.DAY_OF_MONTH,-6)
    val start = calendar.timeInMillis
    calendar.add(java.util.Calendar.DAY_OF_MONTH,-7)
    val trips = ZrvStore.trips(prefs)
    val recent = DriveWeek(trips,start,end)
    val prior = DriveWeek(trips,calendar.timeInMillis,start)
    fun show(week: DriveWeek) = if (week.count == 0) t("مفيش رحلات محفوظة","No trips saved") else buildString {
        appendLine(t("الرحلات ","Trips ") + week.count + "   ·   " + number(week.km) + " km")
        appendLine(t("قيادة / خمول بالدقائق ","Driving / idle minutes ") + week.minutes + " / " + week.idle)
        appendLine(t("الوقود التقديري ","Estimated fuel ") + number(week.fuel) + " L")
        appendLine(t("متوسط الاستهلاك ","Average ") + number(week.average) + " L/100 km")
        appendLine(t("مسافة ببيانات وقود ","Fuel coverage ") + number(week.measuredKm) + " km")
        appendLine(t("تشغيل بارد ","Cold starts ") + week.cold)
        appendLine(t("مياه التبريد عند 100° أو أعلى ","Coolant at or above 100°C ") + week.coolantHot + " s")
        append(t("زيت CVT عند 100° أو أعلى ","CVT at or above 100°C ") +
            if (week.cvtSeconds > 0) week.cvtHot.toString()+" s" else t("غير مسجل","No data"))
    }
    val report = t("آخر 7 أيام حتى الآن","Last 7 days so far") + "\n" + show(recent) +
        "\n\n" + t("السبعة أيام السابقة","Previous 7 days") + "\n" + show(prior) +
        "\n\n" + t("من سجل السيارة الحالية فقط. غياب القراءات لا يؤكد سلامة السيارة.",
            "Based on this vehicle’s recorded trips. Missing samples cannot establish vehicle health.")
    MaterialAlertDialogBuilder(this).setTitle(t("التقرير الأسبوعي","Weekly report"))
        .setMessage(report).setPositiveButton(android.R.string.ok,null).show()
}
