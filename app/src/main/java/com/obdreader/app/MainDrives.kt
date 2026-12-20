package com.obdreader.app

import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.obd.DriveTrack
import com.obdreader.app.obd.TripSummary
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.Exports
import com.obdreader.app.session.LogRecorder
import com.obdreader.app.session.ObdSession
import com.obdreader.app.session.OverlayExporter
import com.obdreader.app.ui.SkewButton
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.uiTypeface
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Recording drives, saved drives and the video overlay.
// Split out of MainActivity to keep it a readable size. These are MainActivity's own functions,
// unchanged apart from being written as extensions, so they run on the activity exactly as before.

/** Graphs' Record drive before connecting: greyed out, as Material dims a disabled button (its colours are set by hand). */
private const val DISABLED_ALPHA = 0.38f

internal fun MainActivity.renderRecording(r: LogRecorder.Recording?) {
    recordBtn.isEnabled = r != null || ObdSession.state.value.isConnected
    showRecordGroup(ObdSession.state.value.isConnected)
    recordBtn.text = getString(if (r == null) R.string.record_drive else R.string.stop_recording)
    recordBtn.kind = if (r == null) SkewButton.Kind.PRIMARY else SkewButton.Kind.DANGER
    graphRecordBtn.isEnabled = recordBtn.isEnabled
    graphRecordBtn.alpha = if (recordBtn.isEnabled) 1f else DISABLED_ALPHA
    graphRecordBtn.text = recordBtn.text
    // While recording it's a stop button, in the danger colour like the Dashboard's red one.
    val graphColour = themeColor(if (r == null) R.attr.obdAccentText else R.attr.obdDangerText)
    graphRecordBtn.setIconResource(if (r == null) R.drawable.ic_record else R.drawable.ic_stop)
    graphRecordBtn.setTextColor(graphColour)
    graphRecordBtn.iconTint = android.content.res.ColorStateList.valueOf(if (r == null) themeColor(R.attr.obdAccent) else graphColour)
    recordStatus.text = if (r == null) getString(R.string.record_hint) else {
        val secs = (System.currentTimeMillis() - r.startedMs) / 1000
        String.format(
            Locale.US,
            AppLanguage.t("جارٍ التسجيل \u2066%d:%02d\u2069، %,d صف%s. اتحفظ باسم %s", "Recording %d:%02d, %,d rows%s. Saved as %s"),
            secs / 60, secs % 60, r.rows,
            if (r.withLocation) AppLanguage.t("، مع المسار", ", with route") else "", r.file.name,
        )
    }
}
/**
 * Record drive lives on the Dashboard, shown only while connected (or recording, so it can be
 * stopped). On the Graphs tab, under Saved drives, it's always there, so it can be found before
 * connecting (hidden, it looked as if it had gone): greyed out until connected.
 */
internal fun MainActivity.showRecordGroup(connected: Boolean) {
    graphRecordBtn.alpha = if (graphRecordBtn.isEnabled) 1f else DISABLED_ALPHA
    val show = connected || LogRecorder.active.value != null
    val want = if (show && advancedUi()) View.VISIBLE else View.GONE
    findViewById<View>(R.id.recordGroup).let { if (it.visibility != want) it.visibility = want }
    if (graphRecordBtn.visibility != View.VISIBLE) graphRecordBtn.visibility = View.VISIBLE
}
/** Lists recorded drives: tap one to share it, or delete it. */
internal fun MainActivity.showSavedDrives() {
    val files = LogRecorder.saved(this)
    if (files.isEmpty()) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.saved_drives)
            .setMessage(AppLanguage.t(
                "لسه مافيش مشاوير متسجلة. اتصل، وبعدين دوس تسجيل مشوار هنا أو من لوحة القيادة.",
                "No drives recorded yet. Connect, then tap Record drive here or on the Dashboard.",
            ))
            .setPositiveButton(android.R.string.ok, null)
            .show()
        return
    }
    val names = files.map { f ->
        val kb = (f.length() + 1023) / 1024
        AppLanguage.t("${driveLabel(f)}، $kb كيلوبايت", "${driveLabel(f)}, $kb KB")
    }.toTypedArray()
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.saved_drives)
        .setItems(names) { _, i -> showDriveActions(files[i]) }
        .setNegativeButton(AppLanguage.t("إغلاق", "Close"), null)
        .show()
}
/** "19 Oct 2026, 10:37 pm" from a recording's file name (OBD2Reader_2026-10-19_223705.csv). */
internal fun MainActivity.driveLabel(f: java.io.File): String {
    val stamp = f.nameWithoutExtension.removePrefix("OBD2Reader_")
    val parsed = listOf("yyyy-MM-dd_HHmmss", "yyyy-MM-dd_HHmm").firstNotNullOfOrNull { pattern ->
        try { java.text.SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }.parse(stamp) } catch (e: java.text.ParseException) { null }
    }
    return parsed?.let { java.text.SimpleDateFormat("d MMM yyyy, h:mm a", Locale.getDefault()).format(it) } ?: stamp.replace('_', ' ')
}
internal fun MainActivity.showDriveActions(file: java.io.File) {
    val actions = listOf(
        AppLanguage.t("عرض الرحلة والمسار", "View trip and route") to {
            bottomNav.selectedItemId = R.id.nav_trips
            tripViewer.open(file)
        },
        AppLanguage.t("عمل طبقة فيديو", "Make a video overlay") to { showOverlayOptions(file) },
        AppLanguage.t("مشاركة البيانات (CSV)", "Share the data (CSV)") to {
            Exports.share(this, file, "text/csv", AppLanguage.t("مشوار OBD2 Reader ${file.nameWithoutExtension}", "OBD2 Reader drive ${file.nameWithoutExtension}"))
        },
        getString(R.string.history_delete) to {
            if (LogRecorder.active.value?.file == file) {
                toast(AppLanguage.t("المشوار ده لسه بيتسجل. وقّف التسجيل الأول.", "This drive is still recording. Stop recording first."))
            } else {
                // Deleting always asks first (style guide): a recorded drive can't be got back.
                MaterialAlertDialogBuilder(this)
                    .setTitle(R.string.saved_drive_delete_title)
                    .setMessage(R.string.saved_drive_delete_text)
                    .setPositiveButton(R.string.history_delete) { _, _ ->
                        if (!file.delete()) { toast(AppLanguage.t("تعذر حذف الملف", "Could not delete recording")); return@setPositiveButton }
                        if (bottomNav.selectedItemId == R.id.nav_trips) tripViewer.show(true)
                        // Its route outline for "same route" goes with it.
                        java.io.File(file.parentFile, com.obdreader.app.obd.RouteOutline.nameFor(file.name)).delete()
                        toast(getString(R.string.saved_drive_deleted))
                    }
                    .setNegativeButton(android.R.string.cancel, null).show()
            }
        },
    )
    MaterialAlertDialogBuilder(this)
        .setTitle(driveLabel(file))
        .setItems(actions.map { it.first }.toTypedArray()) { _, i -> actions[i].second() }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}
/** Background and size for the overlay video, then makes it. */
/** Reads the drive in the background (a long one can be several megabytes), then offers the video choices. */
internal fun MainActivity.showOverlayOptions(file: java.io.File) {
    if (LogRecorder.active.value?.file == file) {
        toast(AppLanguage.t("المشوار ده لسه بيتسجل. وقّف التسجيل الأول.", "This drive is still recording. Stop recording first.")); return
    }
    if (readingDrive) return
    readingDrive = true
    lifecycleScope.launch {
        val done = readingNotice()
        val read: Result<DriveTrack?> = try {
            withContext(Dispatchers.IO) { runCatching { DriveTrack.parse(file.readLines()) } }
        } finally { readingDrive = false; done() }
        when (val e = read.exceptionOrNull()) {
            null -> {}
            is OutOfMemoryError -> { toast(AppLanguage.t("المشوار ده طويل أوي لعمل فيديو على التليفون ده.", "This drive is too long to make a video on this phone.")); return@launch }
            is java.io.IOException -> { toast(AppLanguage.t("مش قادر أقرأ المشوار ده. يمكن اتمسح.", "Couldn't read this drive. It may have been deleted.")); return@launch }
            else -> throw e
        }
        val drive = read.getOrNull()
        if (drive == null || drive.duration < 2.0) { toast(AppLanguage.t("المشوار ده قصير أوي لعمل فيديو.", "This drive is too short to make a video.")); return@launch }
        showOverlayChoices(file, drive)
    }
}
internal fun MainActivity.showOverlayChoices(file: java.io.File, drive: DriveTrack) {
    val backgrounds = listOf(
        Triple(
            AppLanguage.t("شاشة خضرا", "Green screen"),
            AppLanguage.t("شيلها بمفتاح الكروما في برنامج المونتاج بتاعك (CapCut أو Premiere أو DaVinci Resolve…)", "Remove it with your editor's chroma key (CapCut, Premiere, DaVinci Resolve…)"),
            android.graphics.Color.rgb(0, 255, 0),
        ),
        Triple(
            AppLanguage.t("أسود", "Black"),
            AppLanguage.t("استخدم وضع مزج Screen عشان تشيل الأسود", "Use the Screen blend mode to drop the black"),
            android.graphics.Color.BLACK,
        ),
    )
    var bg = 0
    var size = 0
    val view = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24f).toInt(), dp(8f).toInt(), dp(24f).toInt(), 0) }
    view.addView(TextView(this).apply {
        text = AppLanguage.t(
            "قراءاتك كفيديو تحطه فوق تصوير كاميرا العربية أو GoPro: اللفات والسرعة وأضواء النقل وبوابة الهواء ورسم 30 ثانية، بألوان الستايل بتاعك. مدته ${TripSummary.duration(drive.duration.toInt())}، و30 إطار في الثانية.",
            "Your readings as a video to lay over dashcam or GoPro footage: rpm, speed, shift lights, throttle body and a 30-second trace, in your style's colours. ${TripSummary.duration(drive.duration.toInt())} long, 30 frames a second.",
        )
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); setTextColor(themeColor(R.attr.obdTextSecondary)); setLineSpacing(0f, 1.15f)
    })
    fun group(title: String, options: List<Pair<String, String?>>, onPick: (Int) -> Unit) {
        view.addView(TextView(this).apply {
            text = title; setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f); typeface = uiTypeface(600); setTextColor(themeColor(R.attr.obdTextPrimary))
            setPadding(0, dp(16f).toInt(), 0, dp(2f).toInt())
        })
        val radios = android.widget.RadioGroup(this)
        options.forEachIndexed { i, (name, hint) ->
            radios.addView(com.google.android.material.radiobutton.MaterialRadioButton(this).apply {
                id = View.generateViewId()
                text = if (hint == null) name else "$name\n$hint"
                isChecked = i == 0
                setOnCheckedChangeListener { _, on -> if (on) onPick(i) }
            })
        }
        view.addView(radios)
    }
    group(AppLanguage.t("الخلفية", "Background"), backgrounds.map { it.first to it.second }) { bg = it }
    group(
        AppLanguage.t("المقاس", "Size"),
        OverlayExporter.Size.values().map {
            (if (it == OverlayExporter.Size.HD720) AppLanguage.t("720p (1280 × 720)، أسرع", it.label) else it.label) to null
        },
    ) { size = it }
    MaterialAlertDialogBuilder(this)
        .setTitle(AppLanguage.t("طبقة فيديو", "Video overlay"))
        .setView(androidx.core.widget.NestedScrollView(this).apply { addView(view) })
        .setPositiveButton(AppLanguage.t("عمل الفيديو", "Make video")) { _, _ -> makeOverlay(file, drive, backgrounds[bg].third, OverlayExporter.Size.values()[size]) }
        .setNegativeButton(android.R.string.cancel, null)
        .show()
}
internal fun MainActivity.makeOverlay(file: java.io.File, drive: DriveTrack, background: Int, size: OverlayExporter.Size) {
    val out = Exports.exportFile(this, file.nameWithoutExtension + "_overlay.mp4")
    val progress = com.google.android.material.progressindicator.LinearProgressIndicator(this).apply { max = 1000; isIndeterminate = false }
    val label = TextView(this).apply { text = AppLanguage.t("جارٍ البدء…", "Starting…"); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setTextColor(themeColor(R.attr.obdTextSecondary)) }
    val box = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; setPadding(dp(24f).toInt(), dp(12f).toInt(), dp(24f).toInt(), 0)
        addView(progress); addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8f).toInt() })
    }
    val dialog = MaterialAlertDialogBuilder(this)
        .setTitle(AppLanguage.t("جارٍ عمل الفيديو بتاعك", "Making your video"))
        .setView(box)
        .setCancelable(false)
        .setNegativeButton(android.R.string.cancel) { _, _ -> overlayJob?.cancel() }
        .show()
    val started = android.os.SystemClock.elapsedRealtime()
    overlayJob = lifecycleScope.launch {
        try {
            OverlayExporter.export(this@makeOverlay, drive, out, background, size, redline, rpmMax) { f ->
                progress.progress = (f * 1000).toInt()
                val spent = (android.os.SystemClock.elapsedRealtime() - started) / 1000.0
                val left = if (f > 0.02f) (spent / f * (1 - f)).toInt() else null
                label.text = "\u2066${(f * 100).toInt()}%\u2069" +
                    (left?.let { AppLanguage.t(" · فاضل حوالي ${TripSummary.duration(it.coerceAtLeast(1))}", " · about ${TripSummary.duration(it.coerceAtLeast(1))} left") } ?: "")
            }
            dialog.dismiss()
            val saved = OverlayExporter.saveToMovies(this@makeOverlay, out)
            MaterialAlertDialogBuilder(this@makeOverlay)
                .setTitle(AppLanguage.t("الفيديو جاهز", "Video ready"))
                .setMessage(
                    if (saved != null) AppLanguage.t("اتحفظ في Movies › OBD2 Reader، حيث برنامج المونتاج بتاعك يقدر يلاقيه.", "Saved to Movies › OBD2 Reader, where your video editor can find it.")
                    else AppLanguage.t("شاركه مع برنامج المونتاج أو Drive أو Files عشان تحتفظ بيه.", "Share it to your video editor, Drive or Files to keep it."),
                )
                .setPositiveButton(R.string.share) { _, _ ->
                    Exports.share(this@makeOverlay, out, "video/mp4", AppLanguage.t("طبقة فيديو OBD2 Reader", "OBD2 Reader video overlay"))
                }
                .setNegativeButton(R.string.done, null)
                .show()
        } catch (e: kotlinx.coroutines.CancellationException) {
            dialog.dismiss(); out.delete()
            throw e
        } catch (e: Exception) {
            dialog.dismiss(); out.delete()
            MaterialAlertDialogBuilder(this@makeOverlay)
                .setTitle(AppLanguage.t("مش قادر أعمل الفيديو", "Couldn't make the video"))
                .setMessage(AppLanguage.t(
                    "مشفّر الفيديو في التليفون ده رفض الشغلانة (${e.message ?: e.javaClass.simpleName}). جرّب مقاس 720p.",
                    "This phone's video encoder refused the job (${e.message ?: e.javaClass.simpleName}). Try the 720p size.",
                ))
                .setPositiveButton(R.string.done, null)
                .show()
        } finally {
        }
    }
}
