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
    private var gpx = false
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
            val asGpx = gpx
            a.lifecycleScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        requireNotNull(a.contentResolver.openOutputStream(uri,"wt")).bufferedWriter().use { trip.export(it,asGpx) }
                    }.isSuccess
                }
                a.toast(if (ok) t("تم حفظ المسار", "Route saved") else t("تعذر الحفظ", "Export failed"))
            }
        }
    }
    private fun export(trip: TripReplay, file: File) {
        pause()
        MaterialAlertDialogBuilder(a).setTitle(t("تصدير إحداثيات المسار", "Export route coordinates"))
            .setMessage(t("الملف يحتوي على موقعك على طول الرحلة. اختار مكان الحفظ بعناية.",
                "The file includes location coordinates along your route. Choose a trusted destination."))
            .setPositiveButton("GPX") { _, _ -> write(trip,file,true) }
            .setNeutralButton("KML") { _, _ -> write(trip,file,false) }
            .setNegativeButton(android.R.string.cancel,null).show()
    }
    private fun write(trip: TripReplay, file: File, asGpx: Boolean) {
        gpx = asGpx
        exportTrip = trip
        val ext = if (gpx) ".gpx" else ".kml"
        save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (gpx) "application/gpx+xml" else "application/vnd.google-earth.kml+xml"
            putExtra(Intent.EXTRA_TITLE, file.nameWithoutExtension + ext)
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
        controls.action(t("تحديث", "Refresh"),primary=true) { show(true) }
        body.label(t("افتح تسجيل لعرض المسار والقراءات. فعّل حفظ المسار قبل الرحلة لحفظ إحداثياتها.",
            "Open a recording for replay. Turn on route saving before a drive to include its GPS track."),14)
        val setting = body.row().action("",primary=true) {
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
            val files = withContext(Dispatchers.IO) {
                LogRecorder.saved(a).map { file ->
                    file to runCatching { file.bufferedReader().use { BackupFile.routeColumn(it.readLine().orEmpty()) >= 0 } }.getOrDefault(false)
                }
            }
            if (files.isEmpty()) body.label(t("مفيش تسجيلات لسه. ابدأ تسجيل من لوحة القيادة بعد الاتصال.",
                "No recordings yet. Connect and start recording from the dashboard."),18,true)
            for ((file, gps) in files) {
                val card = column().apply {
                    background = a.panelBackground()
                    setPadding(dp(9),dp(8),dp(9),dp(8))
                }
                body.addView(card, LinearLayout.LayoutParams(-1,-2).apply { topMargin = dp(10) })
                card.label(a.driveLabel(file),18,true)
                card.label((if (gps) t("بيانات موقع", "GPS columns") else t("قراءات فقط", "Sensors only")) +
                    "   ·   " + format(file.length()/1024.0) + " KB")
                val row = card.row()
                row.action(t("عرض الرحلة", "View trip"),2f,true) { open(file) }
                row.action(t("خيارات", "Options")) { a.showDriveActions(file) }
            }
            while (isActive) {
                val label = if (a.routeSaving()) t("حفظ المسار مفعّل", "Route saving on") else t("حفظ المسار متوقف", "Route saving off")
                if (setting.text != label) setting.text = label
                delay(1000)
            }
        }
    }
    fun back(): Boolean {
        if (!detail) return false
        show(true)
        return true
    }
    fun open(file: File) {
        if (LogRecorder.active.value?.file == file) {
            a.toast(t("وقّف التسجيل الأول", "Stop recording first"))
            return
        }
        clear()
        detail = true
        val body = content()
        val title = body.row()
        title.action(t("رجوع", "Back")) { back() }
        title.label(a.driveLabel(file),15,true,2.5f)
        val loading = body.label(t("جاري قراءة الرحلة…", "Reading recording…"))
        readJob = a.lifecycleScope.launch {
            val data = withContext(Dispatchers.IO) {
                try { file.useLines { TripReplay.read(it) } }
                catch (e: java.io.IOException) { null }
                catch (e: IllegalArgumentException) { null }
                catch (e: OutOfMemoryError) { null }
            }
            if (data == null) loading.text = t("تعذر قراءة التسجيل. تأكد من وجود بيانات.", "Recording empty, too large or unreadable.")
            else {
                body.removeView(loading)
                render(body,data,file)
            }
        }
    }

    private fun render(body: LinearLayout, trip: TripReplay, file: File) {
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
            if (trip.segments.any { it.size >= 2 }) controls.action(t("تصدير", "Export"),1.6f) { export(trip,file) }
            body.addView(map,-1,dp(266))
            val attribution = body.label("© OpenStreetMap contributors",12)
            attribution.visibility = View.GONE
            attribution.setOnClickListener { a.startActivity(Intent(Intent.ACTION_VIEW,"https://www.openstreetmap.org/copyright".toUri())) }
            map.onOnline = { on ->
                attribution.visibility = if (on) View.VISIBLE else View.GONE
                streets.text = if (on) t("إخفاء", "Hide map") else t("الشوارع", "Streets")
            }
            map.onFailure = { attribution.setText(R.string.trip_map_error) }
            val legend = body.row().apply { layoutDirection = View.LAYOUT_DIRECTION_LTR }
            for ((name,shade) in listOf("● 0–39" to "#21D6BD","● 40–79" to "#FFBC42","● 80+ km/h" to "#FF5858"))
                legend.label(ltr(name),13,true,1f).apply { setTextColor(shade.toColorInt()); gravity = Gravity.CENTER }
            legend.setBackgroundColor(0xff17242d.toInt())
            body.label(a.getString(R.string.trip_key),13).gravity = Gravity.CENTER
        } else body.label(t("مفيش نقاط GPS صالحة في التسجيل ده. تقدر تعيد تشغيل القراءات.",
            "No valid GPS fixes in this recording. Sensor replay is available."),16,true)

        val stamp = body.label("",14,true)
        stamp.gravity = Gravity.CENTER
        val seek = SeekBar(a).apply { max = 100000; contentDescription = t("وقت الرحلة", "Trip time") }
        body.addView(seek,-1,dp(48))
        val player = body.row()
        val values = body.label("",16,true).apply { gravity = Gravity.CENTER; background = a.panelBackground() }
        val fuel = body.label("",14).apply { gravity = Gravity.CENTER }
        var elapsed = 0.0
        var rate = 1
        var last = -1
        fun seekTo(seconds: Double) {
            elapsed = seconds.coerceIn(0.0,trip.duration)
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
            values.text = a.getString(R.string.trip_metrics, ltr(format(row?.speed) + " km/h     " + format(row?.rpm) + " RPM"),
                ltr(format(row?.coolant) + " °C"), ltr("CVT " + format(row?.cvt) + " °C"))
            fuel.text = a.getString(R.string.trip_estimate,
                ltr(format(row?.litres,3) + " L   ·   " + format(row?.flow,2) + " L/h   ·   " +
                    format(FuelMath.instantL100(row?.flow,row?.speed),1) + " L/100 km"))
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
                        seekTo(elapsed + (now-tick)*rate/1000.0)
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
        body.label(t("ملخص الرحلة","Trip summary"),19,true)
        body.label(ltr(format(trip.distanceKm.takeIf { trip.top != null },1) + " km") + "   ·   " + t("أقصى سرعة ", "Peak ") +
            ltr(format(trip.top) + " km/h   ·   " + format(trip.frames.last().litres,2) + " L"))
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
