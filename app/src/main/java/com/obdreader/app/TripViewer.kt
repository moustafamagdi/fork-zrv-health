package com.obdreader.app

import android.content.Intent
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.obd.*
import com.obdreader.app.session.*
import com.obdreader.app.ui.*
import kotlinx.coroutines.*
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

/** The replay is an isolated reader. It never feeds samples to ObdSession or DriveScorer. */
internal class TripViewer(private val a: MainActivity) {
    private val page get() = a.findViewById<FrameLayout>(R.id.pageTrips)
    private var readJob: Job? = null
    private var playing: Job? = null
    private var playButton: TextView? = null
    private var exportTrip: TripReplay? = null
    private var extension = "csv"
    var detail = false
        private set

    private fun t(ar: String, en: String) = AppLanguage.t(ar, en)
    private fun dp(n: Int) = (a.resources.displayMetrics.density*n).roundToInt()
    private fun color(attr: Int) = a.themeColor(attr)
    private fun ltr(text: String) = "\u2066" + text + "\u2069"
    private fun clock(seconds: Double): String {
        val s = seconds.toInt()
        return String.format(Locale.US,"%02d:%02d:%02d",s/3600,s/60%60,s%60)
    }
    private fun format(value: Double?, decimals: Int = 0) =
        value?.let { String.format(Locale.US, "%." + decimals + "f", it) } ?: "—"

    private val save = a.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val trip = exportTrip
        exportTrip = null
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null && trip != null) {
            val format = extension
            a.lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        requireNotNull(a.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { if (format == "csv") trip.csv(it) else trip.export(it,format == "gpx") }
                    }.isSuccess
                }
                a.toast(if (ok) t("تم حفظ المسار", "Route saved") else t("تعذر الحفظ", "Export failed"))
            }
        }
    }
    private fun export(trip: TripReplay, file: File) {
        pause()
        val formats = if (trip.segments.any { it.size >= 2 }) arrayOf("GPX","KML","CSV") else arrayOf("CSV")
        MaterialAlertDialogBuilder(a).setTitle(t("تصدير الرحلة · الملف يتضمن الموقع إن وُجد", "Export trip including any recorded locations"))
            .setItems(formats) { _, i -> write(trip,file,formats[i].lowercase(Locale.US)) }
            .setNegativeButton(android.R.string.cancel,null).show()
    }
    private fun write(trip: TripReplay, file: File, ext: String) {
        extension = ext
        exportTrip = trip
        save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = when (ext) {
                "gpx" -> "application/gpx+xml"
                "csv" -> "text/csv"
                else -> "application/vnd.google-earth.kml+xml"
            }
            putExtra(Intent.EXTRA_TITLE, file.nameWithoutExtension + "_replay." + ext)
        })
    }

    private fun column() = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private fun LinearLayout.row() = LinearLayout(a).also { it.gravity = Gravity.CENTER_VERTICAL; addView(it, -1, -2) }
    private fun LinearLayout.label(value: String, size: Int = 15, bold: Boolean = false, weight: Float = 0f): TextView {
        val v = TextView(a).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color(if (bold) R.attr.obdTextPrimary else R.attr.obdTextSecondary))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(dp(6),dp(5),dp(6),dp(5))
        }
        addView(v, LinearLayout.LayoutParams(if (weight > 0) 0 else -1,-2,weight))
        return v
    }
    private fun LinearLayout.action(value: String, weight: Float = 1f, primary: Boolean = false, click: () -> Unit): TextView {
        val v = label(value,15,true,weight)
        v.gravity = Gravity.CENTER
        v.minimumHeight = dp(48)
        v.isFocusable = true
        v.background = a.panelBackground()
        if (primary) v.setTextColor(color(R.attr.obdAccentText))
        v.setOnClickListener { click() }
        (v.layoutParams as LinearLayout.LayoutParams).setMargins(dp(2),dp(3),dp(2),dp(3))
        return v
    }
    private fun content(): LinearLayout {
        page.removeAllViews()
        val body = column().apply { setPadding(dp(12),dp(12),dp(12),dp(28)) }
        page.addView(ScrollView(a).apply { addView(body,-1,-2) },-1,-1)
        return body
    }
    fun pause() {
        playing?.cancel()
        playing = null
        playButton?.text = t("تشغيل", "Play")
    }
    private fun clear() {
        pause()
        playButton = null
        readJob?.cancel()
        page.removeAllViews()
        detail = false
    }
    fun show(visible: Boolean) {
        clear()
        page.visibility = if (visible) View.VISIBLE else View.GONE
        if (!visible) return
        val body = content()
        body.label(a.getString(R.string.nav_trips),28,true)
        body.label(t("تسجيلات على الموبايل · الأحدث أولاً", "Local recordings · Newest first"))
        val controls = body.row()
        controls.action(t("سجل الرحلات", "History")) { a.showHistory() }
        controls.action(t("تقرير أسبوعي","Weekly report")) { a.weeklyReport() }
        controls.action(t("تحديث", "Refresh"),primary=true) { show(true) }
        body.label(t("افتح تسجيل لعرض المسار والقراءات. فعّل حفظ المسار قبل الرحلة لحفظ إحداثياتها.",
            "Open a recording for replay. Turn on route saving before a drive to include its GPS track."),14)
        val today=java.util.Calendar.getInstance()
        val end=today.timeInMillis+1
        today.set(java.util.Calendar.HOUR_OF_DAY,0)
        today.set(java.util.Calendar.MINUTE,0)
        today.set(java.util.Calendar.SECOND,0)
        today.set(java.util.Calendar.MILLISECOND,0)
        today.add(java.util.Calendar.DAY_OF_MONTH,-6)
        val week=DriveWeek(ZrvStore.trips(AppPrefs.of(a)),today.timeInMillis,end)
        if(week.count>0) {
            body.label(t("آخر ٧ أيام · سجل القيادة","Last 7 days · Drive history")+"  ·  "+week.count,16,true)
            body.label(ltr(format(week.km,1)+" km   ·   "+format(week.average,1)+" L/100 km")+
                "\n"+t("مسافة ببيانات وقود ","Fuel coverage ")+ltr(format(week.measuredKm,1)+" km")+
                "\n"+t("وقت ارتفاع الحرارة بالثواني · التبريد ","High temperature seconds · coolant ")+week.coolantHot+
                "   CVT "+(if(week.cvtSeconds>0) week.cvtHot.toString() else "—"))
        }
        val history=LinkJournal.history(a).lines().mapNotNull { line ->
            val ms=line.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
            val event=LinkEvent.entries.firstOrNull { it.name==line.substringAfter(' ') } ?: return@mapNotNull null
            val stamp=java.text.SimpleDateFormat("dd/MM HH:mm:ss",Locale.US).format(java.util.Date(ms))
            ltr(stamp)+"   "+t(event.ar,event.en)
        }
        if(history.isNotEmpty()) body.row().action(t("سجل الاتصال الأخير","Recent connection history")) {
            MaterialAlertDialogBuilder(a).setTitle(t("أحداث الاتصال","Connection events"))
                .setMessage(history.asReversed().take(32).joinToString("\n"))
                .setPositiveButton(android.R.string.ok,null).show()
        }
        body.row().action(t("استرجاع أرشيف Cloudflare من ZIP","Restore Cloudflare ZIP")) {
            if (ObdSession.isActive || LogRecorder.active.value!=null) a.toast(a.getString(R.string.restore_disconnect_first))
            else a.cloudRestoreLauncher.launch(arrayOf("application/zip","application/x-zip-compressed","application/octet-stream"))
        }
        val setting = body.row().action(if (a.routeSaving()) t("حفظ المسار مفعّل", "Route saving on") else t("حفظ المسار متوقف", "Route saving off"),primary=true) {
            val enabled = a.routeSaving()
            MaterialAlertDialogBuilder(a)
                .setTitle(if (enabled) t("إيقاف حفظ المسار؟", "Stop saving routes?") else t("حفظ المسار؟", "Save routes?"))
                .setMessage(if (enabled) t("إيقاف حفظ المسار بيوقف التسجيل الحالي لو فيه موقع.", "This stops any current recording with location.")
                    else a.getString(R.string.route_message))
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    if (a.routeSaving() == enabled) a.findViewById<View>(R.id.routeRow).performClick()
                }.setNegativeButton(android.R.string.cancel,null).show()
        }
        readJob = a.lifecycleScope.launch {
            libraryView(body)
            while (isActive) {
                val label: String = if (a.routeSaving()) t("حفظ المسار مفعّل", "Route saving on") else t("حفظ المسار متوقف", "Route saving off")
                if (setting.text != label) setting.text = label
                delay(1000)
            }
        }
    }
    private val library by lazy { TripLibrary(a) }

    private fun change(before: List<TripPlan>, after: List<TripPlan>) {
        if (!library.change(before,after)) a.toast(t("التسجيلات اتغيرت، حاول تاني","Recordings changed, try again"))
        show(true)
    }

    private fun limits() {
        val fields = column()
        fun number(label: String, current: Int): EditText {
            fields.label(label)
            return EditText(a).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setText(current.toString())
                fields.addView(this)
            }
        }
        fields.setPadding(dp(20),0,dp(20),0)
        val time = number(t("أقل من كام دقيقة؟","Gap in minutes, below"),library.minutes)
        val distance = number(t("أقل من كام متر؟","Distance in metres, below"),library.metres)
        MaterialAlertDialogBuilder(a).setTitle(t("اقتراحات لنفس السيارة","Same-car suggestions"))
            .setView(fields).setPositiveButton(android.R.string.ok) { _,_ ->
                val m = time.text.toString().toIntOrNull()
                val d = distance.text.toString().toIntOrNull()
                if (m == null || d == null || m < 1 || d < 1) a.toast(t("اكتب أرقام موجبة","Enter positive numbers"))
                else {
                    library.prefs.edit().putInt("minutes",m).putInt("metres",d).apply()
                    show(true)
                }
            }.setNegativeButton(android.R.string.cancel,null).show()
    }

    private fun describe(plan: TripPlan, files: Map<String,File>): String {
        val p = plan.pieces.first()
        val date = a.driveLabel(files.getValue(p.name))
        return when {
            plan.original -> date
            plan.pieces.size > 1 -> date + t(" · دمج ×"," · Merged ×") + plan.pieces.size
            else -> date + t(" · جزء من "," · Part from ") + ltr(clock(p.offset))
        }
    }

    private suspend fun libraryView(body: LinearLayout) {
        val files = withContext(Dispatchers.IO) { library.files() }
        val gps = withContext(Dispatchers.IO) {
            files.filterValues { file ->
                runCatching { file.bufferedReader().use { BackupFile.routeColumn(it.readLine().orEmpty()) >= 0 } }.getOrDefault(false)
            }.keys
        }
        val plans = library.plans(files)
        val available = plans.filter { LogRecorder.active.value?.file?.name !in it.names }
        val controls = body.row()
        val suggestions = column()
        val edges = mutableMapOf<String,TripPlan.Edge>()
        val times = files.mapValues { library.start(it.value) }
        fun preview(selection: List<TripPlan>) {
            if (selection.size < 2) return a.toast(t("اختار رحلتين على الأقل","Select at least two trips"))
            val plan = TripPlan.merge(selection,times)
            val owners = plan.names.map { edges[it]?.owner }
            if (owners.filterNotNull().distinct().size > 1)
                return a.toast(t("الرحلات لسيارات مختلفة","Different vehicles"))
            a.lifecycleScope.launch {
                val trip = withContext(Dispatchers.IO) { runCatching { library.read(plan) }.getOrNull() }
                if (!body.isAttachedToWindow) return@launch
                if (trip == null) {
                    a.toast(t("التسجيلات متداخلة أو غير قابلة للقراءة","Overlapping or unreadable recordings"))
                    return@launch
                }
                val note = if (owners.any { it.isNullOrBlank() })
                    t("السيارة مش معروفة لكل التسجيلات. اتأكد إنهم لنفس السيارة.\n","Unknown vehicle for some drives. Confirm they belong to the same car.\n") else ""
                MaterialAlertDialogBuilder(a).setTitle(t("مراجعة الدمج","Review merge"))
                    .setMessage(note + selection.sortedBy { times[it.pieces.first().name] }.joinToString("\n") { describe(it,files) } +
                        "\n\n" + ltr(format(trip.distanceKm,2) + " km  ·  " + format(trip.frames.last().litres,2) + " L") +
                        "\n" + t("وقت التسجيل ","Recorded ") + clock(trip.recorded) +
                        "\n" + t("فواصل مستبعدة ","Excluded gaps ") + clock(trip.duration-trip.recorded) +
                        "\n" + t("التسجيلات الأصلية هتفضل محفوظة.","Original recordings are preserved."))
                    .setPositiveButton(t("دمج","Merge")) { _,_ -> change(selection,listOf(plan)) }
                    .setNegativeButton(android.R.string.cancel,null).show()
            }
        }
        val manual = controls.action(t("دمج يدوي","Manual merge"),primary=true) {
            val checked = BooleanArray(available.size)
            MaterialAlertDialogBuilder(a).setTitle(t("اختار الرحلات","Select trips"))
                .setMultiChoiceItems(available.map { describe(it,files) }.toTypedArray(),checked) { _,i,on -> checked[i] = on }
                .setPositiveButton(t("مراجعة","Review")) { _,_ -> preview(available.filterIndexed { i,_ -> checked[i] }) }
                .setNegativeButton(android.R.string.cancel,null).show()
        }
        manual.isEnabled = false
        controls.action(t("ضبط الدمج الذكي","Smart settings")) { limits() }
        if (library.prefs.contains("undo")) controls.action(t("تراجع","Undo")) { library.undo(); show(true) }
        body.addView(suggestions)
        if (plans.isEmpty()) body.label(t("مفيش تسجيلات لسه. ابدأ تسجيل من لوحة القيادة بعد الاتصال.",
            "No recordings yet. Connect and start recording from the dashboard."),18,true)
        for (plan in plans) {
            val file = files.getValue(plan.pieces.first().name)
            val card = column().apply {
                background = a.panelBackground()
                setPadding(dp(9),dp(8),dp(9),dp(8))
            }
            body.addView(card, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(10) })
            card.label(describe(plan,files),17,true)
            if (plan.original) card.label((if (file.name in gps) t("بيانات موقع","GPS columns") else t("قراءات فقط","Sensors only")) +
                "   ·   " + ltr(format(file.length()/1024.0) + " KB"),13)
            if (plan.original) card.label(archiveLabel(file),13)
            val row = card.row()
            row.action(t("عرض الرحلة","View trip"),2f,true) { open(file,plan) }
            if (plan.original) row.action(t("خيارات","Options")) { a.showDriveActions(file) }
            else if (plan.pieces.size > 1) row.action(t("فك الدمج","Unmerge")) {
                change(listOf(plan),plan.pieces.map { TripPlan(listOf(it)) })
            }
        }
        if (available.size < 2) {
            controls.removeView(manual)
            return
        }
        suggestions.label(t("نفس السيارة · أقل من ","Same vehicle · Under ") + library.minutes +
            t(" دقيقة و"," min and ") + library.metres + t(" متر"," m"),13)
        val loading = suggestions.label(t("فحص اقتراحات الدمج…","Checking nearby recordings…"))
        edges.putAll(withContext(Dispatchers.IO) {
            files.values.mapNotNull { file ->
                ensureActive()
                runCatching { library.edge(file) }.getOrNull()?.let { file.name to it }
            }.toMap()
        })
        manual.isEnabled = true
        suggestions.removeView(loading)
        for ((left,right) in plans.asReversed().zipWithNext()) {
            if (!left.original || !right.original) continue
            val start = edges[left.names.single()] ?: continue
            val end = edges[right.names.single()] ?: continue
            if (start.suggests(end,library.minutes,library.metres)) {
                val gap = clock((end.firstMs-start.lastMs)/1000.0)
                val distance = format(Route.metres(start.end!!,end.start!!))
                suggestions.row().action(t("دمج ذكي · ","Smart merge · ") + ltr("$gap  ·  $distance m") +
                    "\n" + describe(left,files),primary=true) { preview(listOf(left,right)) }
            }
        }
    }

    fun back(): Boolean {
        if (!detail) return false
        show(true)
        return true
    }
    fun open(file: File) = open(file,TripPlan.original(file.name))

    private fun open(file: File, plan: TripPlan) {
        if (LogRecorder.active.value?.file == file) {
            a.toast(t("وقّف التسجيل الأول", "Stop recording first"))
            return
        }
        clear()
        detail = true
        val body = content()
        val title = body.row()
        title.action(t("رجوع", "Back")) { back() }
        title.label(describe(plan,mapOf(file.name to file)),15,true,2.5f)
        val loading = body.label(t("جاري قراءة الرحلة…", "Reading recording…"))
        readJob = a.lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                try { library.read(plan) }
                catch (e: NoSuchElementException) { null }
                catch (e: java.io.IOException) { null }
                catch (e: IllegalArgumentException) { null }
                catch (e: OutOfMemoryError) { null }
            }
            if (data == null) loading.text = t("تعذر قراءة التسجيل. تأكد من وجود بيانات.", "Recording empty, too large or unreadable.")
            else {
                body.removeView(loading)
                render(body,data,file,plan)
            }
        }
    }

    private fun compare(body: LinearLayout, current: TripPlan, trip: TripReplay) {
        a.lifecycleScope.launch {
            val files = withContext(Dispatchers.IO) { library.files() }
            val options = library.plans(files).filter { it != current && LogRecorder.active.value?.file?.name !in it.names }
            if (options.isEmpty()) {
                a.toast(t("محتاج رحلة تانية للمقارنة","Save another trip to compare"))
                return@launch
            }
            val start = trip.frames.firstOrNull { it.fix!=null }?.fix
            val end = trip.frames.lastOrNull { it.fix!=null }?.fix
            val nearby = withContext(Dispatchers.IO) {
                options.filter { p ->
                    if (!p.original || start == null || end == null) return@filter false
                    val edge = runCatching { library.edge(files.getValue(p.names.single())) }.getOrNull()
                    edge?.start != null && edge.end != null && Route.metres(start,edge.start) < 500 &&
                        Route.metres(end,edge.end) < 500
                }.toSet()
            }
            if (!body.isAttachedToWindow) return@launch
            val sorted = options.sortedByDescending { it in nearby }
            val labels = sorted.map {
                (if (it in nearby) t("بداية ونهاية قريبة · ","Nearby endpoints · ") else "") + describe(it,files)
            }
            MaterialAlertDialogBuilder(a).setTitle(t("اختار رحلة للمقارنة","Choose a trip to compare"))
                .setItems(labels.toTypedArray()) { _,index ->
                    a.lifecycleScope.launch comparison@{
                        val other = withContext(Dispatchers.IO) { runCatching { library.read(sorted[index]) }.getOrNull() }
                        if (!body.isAttachedToWindow) return@comparison
                        if (other == null) {
                            a.toast(t("تعذر فتح الرحلة","Cannot open trip"))
                            return@comparison
                        }
                        val grid = column().apply { setPadding(dp(12),dp(10),dp(12),dp(16)) }
                        grid.label(labels[index],14)
                        fun row(title: String, first: String, second: String) {
                            val line = grid.row()
                            line.label(title,13,false,1.4f)
                            for (v in listOf(first,second)) line.label(v,13,true,1f).gravity = Gravity.CENTER
                        }
                        row("",t("الحالية","Current"),t("المختارة","Selected"))
                        val both = listOf(trip,other)
                        fun pair(label: String, get: (TripReplay)->String) =
                            row(label,ltr(get(trip)),ltr(get(other)))
                        pair(t("المسافة","Distance")+" km") { format(it.distanceKm.takeIf { _ -> it.average != null },1) }
                        pair(t("التسجيل","Recorded")) { clock(it.recorded) }
                        pair(t("الوقود","Fuel")+" L") { format(it.frames.last().litres,2) }
                        pair("L/100 km") { format(it.consumption,1) }
                        pair(t("تغطية الوقود","Fuel coverage")) { clock(it.fuelSeconds) }
                        val stats = both.map { TripHeat(it).data }
                        for ((sensor,name) in listOf(Temperature.COOLANT to t("المياه","Coolant"),
                            Temperature.CVT to "CVT",Temperature.OIL to t("زيت المحرك","Oil"))) {
                            row(name+" °C",format(stats[0][sensor]?.mean,1),format(stats[1][sensor]?.mean,1))
                        }
                        grid.label(t("الحرارة متوسط العينات. الوقود تقديري حسب التغطية.",
                            "Temperatures are sample means. Estimated fuel depends on coverage."),13)
                        MaterialAlertDialogBuilder(a).setTitle(t("مقارنة الرحلات","Trip comparison"))
                            .setView(ScrollView(a).apply { addView(grid) }).setPositiveButton(android.R.string.ok,null).show()
                    }
                }.show()
        }
    }

    private fun commute(body: LinearLayout, file: File, trip: TripReplay) {
        if(!JourneyReview(trip).eligible) return
        val start = trip.frames.firstOrNull { it.fix!=null }?.fix ?: return
        val finish = trip.frames.lastOrNull { it.fix!=null }?.fix ?: return
        val info = body.label(t("جاري البحث عن رحلات سابقة…","Checking previous drives…"),14)
        a.lifecycleScope.launch {
            val results = withContext(Dispatchers.IO) {
                val whenMs = library.start(file)
                val owner = library.prefs.getString("car:"+file.name,null)
                library.files().values.asSequence().filter { it != file && it != LogRecorder.active.value?.file &&
                    library.start(it)<whenMs && library.prefs.getString("car:"+it.name,null)==owner }
                    .sortedByDescending { library.start(it) }.take(30).mapNotNull { previous ->
                        val edge = runCatching { library.edge(previous) }.getOrNull() ?: return@mapNotNull null
                        if (edge.start==null || edge.end==null || Route.metres(start,edge.start)>500 ||
                            Route.metres(finish,edge.end)>500) return@mapNotNull null
                        val data = runCatching { library.read(TripPlan.original(previous.name)) }.getOrNull()
                            ?: return@mapNotNull null
                        if (trip.distanceKm<1 || data.distanceKm/trip.distanceKm !in .8..1.2 ||
                            !JourneyReview(data).eligible) return@mapNotNull null
                        JourneyTrend.from(data)
                    }.take(5).toList()
            }
            if (!body.isAttachedToWindow) return@launch
            val avg = results.mapNotNull { it.fuel }.average().takeIf { it.isFinite() }
            val change=JourneyTrend.from(trip).changes(results)
            val notices=listOfNotNull(
                change.fuel?.let { t("تغير الاستهلاك ","Consumption change ")+ltr(format(it,1)+"%") },
                change.coolant?.let { t("فرق أقصى تبريد ","Peak coolant change ")+ltr(format(it,1)+" °C") },
                change.cvt?.let { t("فرق أقصى CVT ","Peak CVT change ")+ltr(format(it,1)+" °C") }
            )
            info.text = if (results.isEmpty()) t("لا توجد رحلات سابقة مماثلة بتغطية كافية","No comparable earlier drives with sufficient coverage")
            else t("متوسط رحلات بنفس اتجاه المسار تقريبًا","Previous drives with similar endpoints")+
                " ("+results.size+")\n"+ltr(clock(results.map { it.seconds }.average())+"   ·   "+format(avg,1)+" L/100 km")+
                "\n"+t("الحالية  ","Current  ")+ltr(clock(trip.recorded)+"   ·   "+format(trip.consumption,1)+" L/100 km")
            if(notices.isNotEmpty()) info.append("\n"+t("فرق ملحوظ عن الوسيط، راجع ظروف القيادة","Change vs median, check driving conditions")+"\n"+notices.joinToString(" · "))
        }
    }

    private fun archiveLabel(file:File):String {
        val msg=when(ArchiveSync.status(a,file)) {
            "sent" -> t("تم استلام كل القراءات","All samples received")
            "pending" -> t("بانتظار الرفع","Queued")
            "expired" -> t("انتهت مدة الأرشيف","Archive expired")
            "invalid" -> t("ملف غير مدعوم أو تغير بعد التسجيل","Unsupported or modified recording")
            else -> t("على الهاتف فقط","Local only")
        }
        return t("القراءات · ","Readings · ")+msg
    }

    private fun review(body: LinearLayout, trip: TripReplay, plan: TripPlan, file: File) {
        val q = TripQuality(trip)
        val review=JourneyReview(trip,q)
        val report=trip.report
        body.label(t("تقرير الرحلة","Trip report"),18,true)
        body.label(t("حركة مؤكدة  ","Moving  ")+ltr(clock(report.driving))+
            t("  ·  محرك شغال  ","  ·  Engine running  ")+ltr(clock(report.running))+
            "\n"+t("وقوف والمحرك شغال  ","Idling  ")+ltr(clock(report.idle)))
        report.tailWait?.let { body.label(t("انتظار بعد آخر قراءة، خارج زمن الرحلة  ","Waiting after last sample, excluded  ")+ltr(clock(it))) }
        body.label(t("فجوات تحديث السرعة أو RPM فوق ٥ ثوانٍ  ","Speed or RPM gaps over 5 s  ")+report.gaps.size,16,true)
        report.gaps.sortedByDescending { it.to-it.from }.take(4).forEach {
            body.label(ltr(clock(it.from)+" → "+clock(it.to)+"  ·  "+format(it.to-it.from,1)+" s"),14)
        }
        body.label(t("وقت التسجيل","Recording time"),17,true)
        body.label(t("الإجمالي  ","Elapsed  ")+ltr(clock(trip.duration))+
            t("  ·  المسجّل  ","  ·  Measured  ")+ltr(clock(review.measured))+
            t("  ·  فجوات فوق ثانيتين  ","  ·  Gaps over 2 s  ")+review.gaps.size)
        review.gaps.sortedByDescending { it.second }.take(3).forEach { (at,dt) ->
            body.label(ltr(clock(at)+"  →  "+clock(at+dt)+"  ·  "+format(dt,1)+" s"),14)
        }
        if(plan.original) {
            if(trip.linkEvents.isNotEmpty()) {
                body.label(t("أحداث الاتصال","Connection events")+" · "+trip.linkEvents.size,16,true)
                body.label(trip.linkEvents.takeLast(12).joinToString("\n") { (seconds,event) ->
                    ltr(clock((seconds-trip.start).coerceAtLeast(0.0)))+"   "+t(event.ar,event.en)
                },14)
            }
            val events=File(file.path+".events")
            if(events.isFile && trip.linkEvents.isEmpty()) {
                val reasons=mapOf("BLUETOOTH" to t("البلوتوث مقفول","Bluetooth off"),"LINK" to t("انقطاع الاتصال","Link interrupted"),
                    "IGNITION" to t("انتظار تشغيل السيارة","Waiting for ignition"),
                    "CONNECTED" to t("متصل","Connected"),"ERROR" to t("خطأ اتصال","Connection error"),
                    "RECOVERED" to t("استعادة بعد توقف التطبيق","Recovered after interruption"),
                    "IDLE" to t("انتهاء الاتصال","Disconnected"))
                runCatching { events.readLines().mapNotNull { line ->
                    reasons[line.substringAfter(' ')]?.let { word -> word+" "+(line.substringBefore(' ').toDoubleOrNull()?.let { ltr(clock(it)) } ?: "") }
                }.takeLast(10) }.getOrNull()?.let { body.label(it.joinToString("  ·  "),14) }
            }
        }
        body.label(t("الخمول قبل أول حركة","Idle before first movement"),17,true)
        val move=review.move
        body.label(when {
            move==trip.frames.first() -> t("بدأ التسجيل أثناء الحركة","Recording started in motion")
            review.ready!=null -> t("ثبات عند 1000 أو أقل بعد ","Settled at or below 1000 after ")+ltr(format(review.ready,1)+" s")
            else -> t("لم يتأكد الثبات قبل الحركة","No confirmed settling before movement")
        })
        if(move!=null) body.label(ltr(format(review.first)+" → "+format(move.rpm)+" RPM  ·  "+format(move.time-trip.start,1)+" s"))
        body.label(t("تغطية الحساسات بالوقت","Sensor coverage by time"),17,true)
        fun percent(c:TripQuality.Coverage)=if(c.present) ltr(format(c.fraction*100,1)+"%") else "—"
        body.label("RPM "+percent(q.rpm)+"   MAF "+percent(q.coverage { it.maf })+"   L/h "+percent(q.flow)+
            "\n"+t("تبريد ","Coolant ")+percent(q.coverage { it.coolant })+"   CVT "+percent(q.coverage { it.cvt })+
            "\n"+t("زيت المحرك ","Engine oil ")+percent(q.coverage { it.oil })+"   "+t("مستوى الوقود ","Fuel level ")+percent(q.coverage { it.tank }))
        if(!review.eligible) body.label(t("مستبعدة من المقارنة التلقائية لقصر المسافة أو نقص التسجيل","Excluded from automatic comparisons due to short distance or incomplete data"))
        val status = if (!plan.original) t("عرض محلي معدل","Edited local view") else
            when (ZrvTelemetry.summaryStatus(a,library.start(file),library.start(file)+(trip.duration*1000).toLong())) {
                "off" -> t("مشاركة السجلات متوقفة","Record sharing off")
                "pending" -> t("في انتظار الرفع","Queued")
                "sent" -> t("تم استلام الملخص","Summary received")
                "failed" -> t("فشل حفظ أو إرسال الملخص","Save or upload failed")
                else -> t("لا يوجد تأكيد محفوظ","No saved receipt")
            }
        body.label(t("مزامنة الملخص · ","Summary sync · ")+status,14)
        if (plan.original) {
            val state=ArchiveSync.status(a,file)
            val info=body.label(archiveLabel(file),14)
            if(state!="sent" && state!="pending" && state!="expired") body.row().action(t("رفع التسجيل الأصلي","Upload original recording")) {
                if(!ArchiveSync.enabled(a)) a.archiveSettings { show(true) }
                else if (PersonalTrips.active(a)) {
                    info.text=if(ArchiveSync.enqueue(a,file)) archiveLabel(file) else t("تعذّر الإضافة","Could not queue")
                }
                else MaterialAlertDialogBuilder(a).setTitle(t("رفع القراءات؟","Upload readings?"))
                    .setMessage(if(ArchiveSync.gps(a)) t("يشمل المسار المسجل","Includes recorded route") else t("بدون إحداثيات","Without GPS"))
                    .setNegativeButton(android.R.string.cancel,null)
                    .setPositiveButton(t("رفع","Upload")) { _,_ ->
                        info.text=if(ArchiveSync.enqueue(a,file)) t("بانتظار الرفع","Queued") else t("تعذّر الإضافة","Could not queue")
                    }.show()
            }
        }
        if (trip.frames.last().litres!=null) {
            body.label(t("وقود الحركة   ","Moving fuel   ")+ltr(format(q.moving,3)+" L")+
                t("   ·   الوقوف   ","   ·   Stopped   ")+ltr(format(q.stopped,3)+" L"),15,true)
            if(q.unknown>0) body.label(t("بدون سرعة  ","No speed  ")+ltr(format(q.unknown,3)+" L"))
            body.label(t("الوقوف عند صفر كم/س · الوقود تقديري","Stopped at zero speed · estimated fuel"),13)
            report.warmFuel?.let {
                body.label(t("منه قبل أول حركة (الفترات المقاسة)  ","Of idle fuel, before first movement (measured intervals)  ")+
                    ltr(format(it,3)+" L · "+clock(report.warmSeconds)),15)
            }
        }
        val coverage = ltr(format(q.quality*100,1)+"%")
        body.label(t("تغطية السرعة والدوران والوقود  ","Speed, RPM and fuel coverage  ")+coverage,16,true)
        val sensors = buildList {
            add(t("السرعة","Speed") to q.speed)
            add("RPM" to q.rpm)
            add(t("تدفق الوقود","Fuel flow") to q.flow)
            add(t("مياه التبريد","Coolant") to q.coverage { it.coolant })
            add("CVT" to q.coverage { it.cvt })
            add(t("زيت المحرك","Engine oil") to q.coverage { it.oil })
            val names = trip.frames.first().sensors
            if (trip.frames.all { it.sensors == names }) names.forEachIndexed { i,name ->
                add(name to q.coverage { if (it.available and (1L shl i)!=0L) 1.0 else null })
            }
        }
        body.row().action(t("تفاصيل الفجوات وإعادة الحساب","Review gaps and recalculate"),primary=true) {
            pause()
            val box = column().apply { setPadding(dp(18),dp(8),dp(18),dp(10)) }
            box.label(t("تقدير من الملف الأصلي. السجل والعداد مش هيتغيروا.","Estimate from the file. History and odometer remain unchanged."))
            box.label("OBD   "+ltr(format(trip.distanceKm.takeIf { q.speed.present },2)+" km")+
                "   GPS   "+ltr(format(q.gpsKm,2)+" km"),16,true)
            box.label(t("مسافة GPS تقريبية للأجزاء المتاحة فقط.","GPS estimates cover usable segments only."),13)
            box.label(t("الوقود التقديري  ","Estimated fuel  ")+ltr(format(trip.frames.last().litres,2)+" L"))
            val id = "meter:"+plan.encode()
            val entry = EditText(a).apply {
                inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                hint=t("مسافة الرحلة من التابلوه (كم)","Dashboard trip distance (km)")
                setText(library.prefs.getString(id,""))
            }
            box.addView(entry)
            val diff = box.label("")
            fun refresh() {
                val km = entry.text.toString().replace('٫','.').replace(',','.').toDoubleOrNull()?.takeIf { it in 0.01..99999.0 }
                diff.text = if (km==null) "" else t("فرق المسافة عن التابلوه","Difference vs dashboard")+
                    "   OBD "+ltr(format(if(q.speed.present) trip.distanceKm-km else null,2)+" km")+
                    "   GPS "+ltr(format(q.gpsKm?.minus(km),2)+" km")
            }
            refresh()
            box.row().action(t("حفظ ومقارنة","Save and compare")) {
                refresh()
                if (entry.text.isBlank() || diff.text.isNotBlank()) library.prefs.edit().putString(id,entry.text.toString()).apply()
                else entry.error=t("راجع المسافة","Check distance")
            }
            box.label(t("تغطية الحساسات","Sensor coverage"),17,true)
            box.label(t("النسبة · عدد الفجوات · الوقت المفقود. الفاصل الأكبر من ثانيتين والقيم الغائبة محسوبة. الملفات القديمة قد تكرر آخر قيمة.","Coverage · gaps · missing time. Includes intervals over 2 s and absent values. Older files may repeat readings."),13)
            for ((name,c) in sensors) {
                box.label(name,14,true)
                box.label(if (!c.present) t("غير مسجل","Not recorded") else
                    ltr(format(c.fraction*100,1)+"%   ·   "+c.gaps+"   ·   "+format(c.missing,1)+" s"),14)
            }
            MaterialAlertDialogBuilder(a).setTitle(t("مراجعة الرحلة","Trip review"))
                .setView(ScrollView(a).apply { addView(box) }).setPositiveButton(android.R.string.ok,null).show()
        }
    }

    private fun render(body: LinearLayout, trip: TripReplay, file: File, plan: TripPlan) {
        val map = if (trip.segments.isNotEmpty()) TripMap(a,trip) else null
        val controls = body.row()
        if (map != null) {
            map.contentDescription = t("المسار من أ إلى ب، اضغط على نقطة للانتقال إليها", "Route A to B. Tap a point to seek.")
            val streets = controls.action(t("الشوارع", "Streets"),2f,true) {
                if (map.online) map.online = false else {
                    pause()
                    MaterialAlertDialogBuilder(a).setTitle(t("تحميل خريطة الشوارع؟", "Load street map?"))
                        .setMessage(t("طلب صور الخريطة من OpenStreetMap يكشف المنطقة المعروضة وعنوان الإنترنت. الصور بتتحفظ مؤقتًا على الموبايل. ملف الرحلة مش بيتبعت.",
                            "OpenStreetMap receives your IP and the map areas you view. Map images are cached on this phone. The recording stays local."))
                        .setPositiveButton(t("تحميل", "Load")) { _, _ -> map.online = true }
                        .setNegativeButton(android.R.string.cancel,null).show()
                }
            }
            controls.action("−") { map.scaleBy(-1.0) }.contentDescription = t("تصغير", "Zoom out")
            controls.action("+") { map.scaleBy(1.0) }.contentDescription = t("تكبير", "Zoom in")
            controls.action(t("الكل", "Fit")) { map.fit() }
            controls.action(t("تصدير", "Export"),1.6f) { export(trip,file) }
            body.addView(map,-1,dp(266))
            val attribution = body.label("© OpenStreetMap contributors",12)
            attribution.visibility = View.GONE
            attribution.setOnClickListener { a.startActivity(Intent(Intent.ACTION_VIEW,"https://www.openstreetmap.org/copyright".toUri())) }
            map.onOnline = { on ->
                attribution.visibility = if (on) View.VISIBLE else View.GONE
                streets.text = if (on) t("إخفاء", "Hide map") else t("الشوارع", "Streets")
            }
            if(trip.report.gaps.isNotEmpty()) body.label(t("! تأخر بيانات السيارة · البرتقالي في الرسم يحدد الفترة","! Delayed car data · orange bands mark gaps on charts"),14)
            map.onFailure = { attribution.setText(R.string.trip_map_error) }
            val legend = body.row().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
            val layers = listOf(t("السرعة","Speed"), t("تدفق الوقود","Fuel flow"),t("المياه","Coolant"),"CVT")
            val ranges = listOf(listOf("<40","40–79","80+ km/h"),listOf("<2","2–<4","4+ L/h"),
                listOf("<70","70–<100","100+ °C"),listOf("<40","40–<60","60+ °C"))
            val buttons = body.row()
            val captions = mutableListOf<TextView>()
            fun selectLayer(index: Int) {
                map.layer=index
                legend.removeAllViews()
                for ((j,shade) in listOf("#21D6BD","#FFBC42","#FF5858").withIndex())
                    legend.label(ltr("● "+ranges[index][j]),13,true,1f).apply { setTextColor(shade.toColorInt()); gravity = Gravity.CENTER }
                captions.forEachIndexed { j,v -> v.text = (if(index==j) "✓ " else "")+layers[j] }
            }
            layers.forEachIndexed { j,name -> captions.add(buttons.action(name) { selectLayer(j) }) }
            selectLayer(0)
            body.label(t("الألوان للمقارنة فقط · الرمادي بدون قراءة","Comparison bands only · grey means no data"),12)
            legend.setBackgroundColor(0xff17242d.toInt())
            body.label(t("A البداية   ·   B النهاية   ·   اضغط على المسار لاختيار الوقت","A Start   ·   B End   ·   Tap the route to seek"),13).gravity = Gravity.CENTER
            if (trip.segments.size > 1) body.label(t("الخط المتقطع فجوة في التسجيل، مش مسار فعلي","Dashed lines indicate missing GPS, not measured travel"),13)
        } else body.label(t("مفيش نقاط GPS صالحة في التسجيل ده. تقدر تعيد تشغيل القراءات.",
            "No valid GPS fixes in this recording. Sensor replay is available."),16,true)

        if (map == null) controls.action(t("تصدير CSV","Export CSV")) { export(trip,file) }
        val stamp = body.label("",14,true)
        stamp.gravity = Gravity.CENTER
        val seek = SeekBar(a).apply { max = 100000; contentDescription = t("وقت الرحلة", "Trip time") }
        body.addView(seek,-1,dp(48))
        val player = body.row()
        fun metric(name: String, value: String = ""): TextView {
            val line = body.row()
            line.label(name,14,false,1.22f)
            return line.label(value,15,true,1f).apply { gravity = Gravity.CENTER }
        }
        val values = body.label("",16,true).apply { gravity = Gravity.CENTER; background = a.panelBackground() }
        val coolant = metric(t("حرارة مياه التبريد","Engine coolant temperature"))
        val cvt = metric(t("زيت CVT · عمر القراءة","CVT fluid · sample age"))
        val oil = metric(t("حرارة زيت المحرك","Engine oil temperature"))
        fun heat(v: Double?) = v?.let { ltr(format(it) + " °C") } ?: t("غير مسجلة","Not recorded")
        val editing = body.row()
        val used = metric(t("وقود تقديري","Estimated fuel"))
        val flow = metric(t("معدل الوقود","Fuel flow"))
        val instant = metric(t("استهلاك لحظي","Instant economy"))
        val heatData = TripHeat(trip)
        val chart = TripHeatChart(a,heatData)
        val driveChart = DriveChart(a,heatData)
        var elapsed = 0.0
        var rate = 1
        var last = -1
        fun seekTo(seconds: Double) {
            elapsed = seconds.coerceIn(0.0,trip.duration)
            chart.seconds = elapsed
            driveChart.seconds = elapsed
            seek.progress = (elapsed / maxOf(0.001,trip.duration)*seek.max).roundToInt()
            val i = trip.indexAt(elapsed)
            val f = trip.frames[i]
            val gap = elapsed + trip.start - f.time > 2
            val key = if (gap) -2 else i
            stamp.text = ltr(clock(elapsed) + "  /  " + clock(trip.duration)) +
                if (gap) t("  ·  فجوة", "  ·  Gap") else if (map != null && f.fix == null) "  ·  GPS —" else ""
            if (key == last) return
            last = key
            map?.cursor = key
            val row = f.takeUnless { gap }
            values.text = ltr(format(row?.speed) + " km/h      " + format(row?.rpm) + " RPM")
            fun reading(v:Double?,age:Long?)=heat(v)+if(v!=null && age!=null) " · "+ltr(format(age/1000.0,1)+" s") else ""
            coolant.text = reading(row?.coolant,row?.coolantAge)
            cvt.text = reading(row?.cvt,row?.cvtAge)
            oil.text = reading(row?.oil,row?.oilAge)
            used.text = ltr(format(row?.litres,3) + " L")
            flow.text = ltr(format(row?.flow,2) + " L/h")
            instant.text = ltr(format(FuelMath.instantL100(row?.flow,row?.speed),1) + " L/100 km")
        }
        map?.select = { i -> pause(); seekTo(trip.frames[i].time-trip.start) }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) = pause()
            override fun onStopTrackingTouch(bar: SeekBar) {}
            override fun onProgressChanged(bar: SeekBar, progress: Int, user: Boolean) {
                if (user) seekTo(progress.toDouble()/bar.max*trip.duration)
            }
        })
        player.action("−10 s") { seekTo(elapsed-10) }
        playButton = player.action(t("تشغيل","Play"),1.4f,true) {
            if (playing != null) pause() else if (trip.duration > 0) {
                if (elapsed >= trip.duration) seekTo(0.0)
                playButton?.text = t("إيقاف","Pause")
                playing = a.lifecycleScope.launch {
                    var tick = SystemClock.elapsedRealtime()
                    while (elapsed < trip.duration) {
                        delay(100)
                        val now = SystemClock.elapsedRealtime()
                        val next = elapsed + (now-tick)*rate/1000.0
                        val i = trip.indexAt(next)
                        val after = trip.frames.getOrNull(i+1)
                        seekTo(if (after != null && after.part != trip.frames[i].part) after.time-trip.start else next)
                        tick = now
                    }
                    pause()
                }
            }
        }
        player.action("+10 s") { seekTo(elapsed+10) }
        lateinit var speed: TextView
        speed = player.action("1×") { rate = if (rate == 16) 1 else rate*2; speed.text = a.getString(R.string.trip_rate,rate.toString()) }
        seekTo(0.0)
        body.label(t("حرارة الرحلة","Trip temperatures") + "  ·  " + ltr("°C"),19,true)
        val hasData = heatData.data.values.any { it != null }
        if (hasData) {
            val hint = t("اضغط على الرسم لاختيار الوقت. الفراغات فترات بلا قراءات.",
                "Tap to seek. Gaps indicate missing readings.")
            chart.contentDescription = hint
            chart.select = { pause(); seekTo(it) }
            body.addView(chart,-1,dp(202))
            body.label(t("أول وصول للحرارة · اضغط للانتقال","First recorded temperature milestones · tap to seek"),13)
            val milestones = TripQuality(trip)
            for ((sensor,levels) in listOf(Temperature.COOLANT to listOf(60,80), Temperature.CVT to listOf(40,50))) {
                if (heatData.data[sensor]==null) continue
                val line = body.row()
                val name = if(sensor==Temperature.CVT) "CVT" else t("مياه","Coolant")
                levels.forEach { level ->
                    val at = milestones.reached(sensor,level)
                    line.action(name+" "+level+"°\n"+(at?.let { clock(it) } ?: "—")) {
                        if (at!=null) { pause(); seekTo(at) }
                    }
                }
            }
            val current = body.label("",14,true).apply { gravity = Gravity.CENTER }
            val sensors = heatData.data.filterValues { it != null }.keys
            chart.update = { seconds ->
                val frame = trip.frames[trip.indexAt(seconds)]
                current.text = ltr(clock(seconds)) + "   ·   " + sensors.joinToString("   ·   ") {
                    val name = when(it) {
                        Temperature.COOLANT -> t("مياه","Coolant")
                        Temperature.CVT -> "CVT"
                        Temperature.OIL -> t("زيت المحرك","Oil")
                    }
                    val v = it.read(frame)?.takeIf { seconds+trip.start-frame.time <= 2 }
                    name + " " + ltr(v?.let { temp -> format(temp) + "°" } ?: "—")
                }
            }
            chart.update(0.0)
            body.label(hint,13)
            val grid = column().apply { setBackgroundColor(0xff13212c.toInt()) }
            body.addView(grid,-1,-2)
            fun tableRow(name: String, shade: Int, cells: List<String>) {
                val line = grid.row()
                line.label(name,14,true,1.55f).setTextColor(shade)
                for (cell in cells) line.label(cell,14,true,1f).apply {
                    gravity = Gravity.CENTER
                    setTextColor(0xffe5eef5.toInt())
                }
            }
            tableRow(t("الحساس","Sensor"),0xffc7d6df.toInt(),listOf(t("أقل","Min"),t("متوسط","Mean"),t("أعلى","Max")))
            for ((sensor,stats) in heatData.data) {
                val name = when (sensor) {
                    Temperature.COOLANT -> t("مياه التبريد","Coolant")
                    Temperature.CVT -> t("زيت CVT","CVT fluid")
                    Temperature.OIL -> t("زيت المحرك","Engine oil")
                }
                if (stats == null) grid.label(name + t(" · غير مسجلة"," · Not recorded"),14).setTextColor(0xffb6c2cd.toInt())
                else tableRow("● " + name,chart.shade(sensor),listOf(sensor.read(trip.frames[stats.low]),
                    stats.mean,sensor.read(trip.frames[stats.high])).map { ltr(format(it,1)) })
            }
            body.label(t("المتوسط محسوب من العينات المسجلة لكل حساس فقط.",
                "Means include only recorded samples for each sensor."),13)
        } else body.label(t("مفيش درجات حرارة مسجلة في الرحلة دي.","No temperature samples on this trip."))
        body.label(t("السرعة والدوران والوقود والحمل والخمول","Speed, RPM, flow, load and idle"),18,true)
        driveChart.contentDescription = t("اضغط لاختيار وقت الرحلة","Tap to select trip time")
        driveChart.select = { pause(); seekTo(it) }
        body.addView(driveChart,-1,dp(464))
        body.label(t("اضغط لاختيار الوقت. لكل منحنى مقياسه الخاص.","Tap to seek. Each plot has its own scale."),13)
        body.row().action(t("مقارنة برحلة أخرى","Compare another trip"),primary=true) {
            pause()
            compare(body,plan,trip)
        }
        body.label(t("ملخص الرحلة","Trip summary"),19,true)
        review(body,trip,plan,file)
        if(plan.original) commute(body,file,trip)
        editing.action(t("تقسيم عند الوقت الحالي","Split at current time"),primary=true) {
            pause()
            val at = last
            val f = trip.frames.getOrNull(at)
            if (f == null || trip.frames.getOrNull(last-1)?.part != f.part || trip.frames.getOrNull(last+1)?.part != f.part) {
                a.toast(t("اختار نقطة داخل التسجيل من الخريطة أو شريط الوقت","Pick an interior sample on the map or timeline"))
            } else {
                MaterialAlertDialogBuilder(a).setTitle(t("تقسيم الرحلة؟","Split trip?"))
                    .setMessage(t("هيظهر جزئين في رحلاتي. وقت التقسيم ","Two entries will appear in My trips. Split at ") + clock(f.time-trip.start))
                    .setPositiveButton(t("تقسيم","Split")) { _,_ -> change(listOf(plan),plan.split(trip,at)) }
                    .setNegativeButton(android.R.string.cancel,null).show()
            }
        }
        metric(t("المسافة","Distance"),ltr(format(trip.distanceKm.takeIf { trip.average != null },2) + " km"))
        metric(t("متوسط السرعة","Average speed"),ltr(format(trip.average,1) + " km/h"))
        metric(t("أقصى سرعة","Peak speed"),ltr(format(trip.top) + " km/h"))
        metric(t("مدة التسجيل","Recorded"),ltr(clock(trip.recorded)))
        for (i in trip.breaks) {
            val next = trip.frames[i]
            body.row().action(t("فاصل ","Gap ") + clock(next.time-trip.frames[i-1].time) + t(" · انتقل للجزء التالي"," · Jump to next part")) {
                pause()
                seekTo(next.time-trip.start)
                (body.parent as ScrollView).smoothScrollTo(0,0)
            }
        }
        val litres = trip.frames.last().litres
        metric(t("إجمالي الوقود التقديري","Estimated total"),ltr(format(litres,2) + " L"))
        metric(t("متوسط الاستهلاك","Mean consumption"),ltr(format(trip.consumption,1) + " L/100 km"))
        val price = ZrvStore.fuelPrice(a.prefs)
        if (price != null && litres != null)
            metric(t("التكلفة بسعر اللتر الحالي ","Cost at current price ") + format(price,2),ltr(format(price*litres,2) + " SAR"))
        else if (litres != null) body.row().action(t("تحديد سعر اللتر لحساب التكلفة","Set fuel price to estimate cost")) { pause(); a.zrvPriceDialog() }
        body.label(t("مدة توفر بيانات الوقود ", "Fuel data coverage ") + clock(trip.fuelSeconds))
        body.row().action(t("استهلاك أجزاء الرحلة", "Fuel by time segment")) {
            pause()
            val slices = trip.fuelSlices()
            MaterialAlertDialogBuilder(a).setTitle(t("استهلاك تقديري", "Estimated fuel"))
                .setItems(slices.map { clock(it.start) + "   ·   " + format(it.litres,3) + " L" }.toTypedArray()) { _, index ->
                    seekTo(slices[index].start)
                    (body.parent as ScrollView).smoothScrollTo(0,0)
                }.show()
        }
        body.label(t("أحداث القيادة", "Driving events") + "  ·  " + trip.events.size,19,true)
        body.label(t("− فرملة قوية    + تسارع قوي    ■ توقف", "− Hard braking    + Hard acceleration    ■ Stop"))
        if (trip.events.isNotEmpty()) body.row().action(t("انتقل لحدث", "Jump to event"),primary=true) {
            pause()
            val labels = trip.events.map { event ->
                clock(trip.frames[event.index].time-trip.start) + "   " + when (event.kind) {
                    TripReplay.Kind.STOP -> t("توقف","Stop")
                    TripReplay.Kind.ACCEL -> t("تسارع قوي","Hard acceleration")
                    TripReplay.Kind.BRAKE -> t("فرملة قوية","Hard braking")
                }
            }
            MaterialAlertDialogBuilder(a).setTitle(t("أحداث القيادة","Driving events"))
                .setItems(labels.toTypedArray()) { _, i ->
                    seekTo(trip.frames[trip.events[i].index].time-trip.start)
                    (body.parent as ScrollView).smoothScrollTo(0,0)
                }.show()
        }
    }
}
