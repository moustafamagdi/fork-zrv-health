package com.obdreader.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.obdreader.app.obd.ZrvProbe
import com.obdreader.app.session.AppPrefs
import com.obdreader.app.session.Exports
import com.obdreader.app.session.ObdSession
import com.obdreader.app.session.ZrvTelemetry
import android.widget.Switch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.obdreader.app.ui.panelBackground
import com.obdreader.app.ui.themeColor
import com.obdreader.app.ui.titleTypeface
import com.obdreader.app.ui.uiTypeface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

// ZR-V Health experimental Honda enhanced-PID probe (تجريبي): a parked-car, read-only pass
// over Honda's manufacturer readings (odometer, fuel litres, CVT temperature, misfires…)
// to learn which ones this car + adapter actually answer. Raw hex is always shown and the
// full log can be shared; decoded values are candidates until compared with the dash.

internal fun MainActivity.setupZrvProbe() {
    findViewById<View>(R.id.probeOpenButton)?.setOnClickListener { zrvProbeSheet() }
    showZrvProbeCard()
}

internal fun MainActivity.showZrvProbeCard() {
    val card = findViewById<View>(R.id.probeCard) ?: return
    card.background = panelBackground()
    val at = prefs.getLong(AppPrefs.ZRV_PROBE_AT, 0L)
    val summary = findViewById<TextView>(R.id.probeSummary) ?: return
    summary.text = if (at > 0L) {
        val when_ = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(at))
        "آخر فحص: $when_ — افتح وضع الفحص عشان تشوف النتائج أو تشارك السجل أو تعيد الفحص. العربية واقفة وانت بتشغّله."
    } else {
        "فحص قراءة فقط لقراءات هوندا الخاصة: العداد، البنزين باللتر، حرارة الـCVT وغيرها. العربية واقفة وانت بتشغّله."
    }
}

private fun MainActivity.zrvProbeContext(): String {
    val s = ObdSession.state.value
    val rpm = s.readings["0C"]?.let { String.format(Locale.US, "%,.0f", it) } ?: "—"
    val coolant = (s.readings["05"] ?: s.readings["67"])?.let { String.format(Locale.US, "%.0f", it) } ?: "—"
    val speed = s.readings["0D"]?.let { String.format(Locale.US, "%.0f", it) } ?: "—"
    val volts = s.readings["42"]?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
    return "السياق وقت الفحص: RPM $rpm · حرارة المية $coolant °C · السرعة $speed كم/س · فولت PID 42 ‏$volts V" +
        (s.summary?.let { " · $it" } ?: "")
}

internal fun MainActivity.zrvProbeSheet() {
    val sheet = BottomSheetDialog(this)
    val pad = dp(20f).toInt()
    val body = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(pad, dp(8f).toInt(), pad, dp(24f).toInt())
    }
    fun text(txt: String, size: Float, color: Int, bold: Boolean = false, topPad: Float = 0f) = TextView(this).apply {
        text = txt
        setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
        if (bold) typeface = uiTypeface(600)
        setTextColor(themeColor(color))
        setLineSpacing(0f, 1.3f)
        setPadding(0, dp(topPad).toInt(), 0, 0)
    }
    body.addView(TextView(this).apply {
        text = "فحص Honda PIDs (تجريبي)"
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f); typeface = titleTypeface()
        setTextColor(themeColor(R.attr.obdTextPrimary))
    })
    body.addView(text(
        "قبل ما تبدأ: العربية واقفة على فرامل اليد، الموتور شغال وسخن أو الكونتاكت مفتوح، وانت موصّل الـadapter. " +
            "الفحص قراءة فقط (مش بيكتب حاجة على العربية) وبياخد دقيقة أو اتنين، والقراءات الحية هتقف مؤقتًا وترجع لوحدها. " +
            "لو ظهرت لمبة تحذير أو حاجة غريبة، دوس إيقاف. بعد الفحص قارن العداد والبنزين بالتابلوه وابعت السجل.",
        13f, R.attr.obdTextSecondary, topPad = 6f))
    val contextLine = text(zrvProbeContext(), 13f, R.attr.obdTextSecondary, topPad = 8f)
    body.addView(contextLine)

    val telemetrySwitch = Switch(this).apply {
        text = "مشاركة قراءات مجهولة لتحسين البرنامج (اختياري)"
        isChecked = ZrvTelemetry.enabled(this@zrvProbeSheet)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        setPadding(0, dp(12f).toInt(), 0, 0)
        setOnCheckedChangeListener { _, on ->
            ZrvTelemetry.setEnabled(this@zrvProbeSheet, on)
            toast(if (on) "اتفعّلت المشاركة المجهولة" else "اتوقفت المشاركة")
        }
    }
    body.addView(telemetrySwitch)
    body.addView(text(
        "لو فعّلتها: كل فحص بيتسجل كجلسة (قراءات العربية والـPIDs المرشحة بس، بمعرّف عشوائي مجهول لكل تثبيت) " +
            "وبيترفع لما يكون فيه نت عشان نحسّن فهم قراءات هوندا. مفيش رقم شاسيه ولا موقع ولا اسم. مقفولة افتراضيًا، وتقدر تقفلها أي وقت. " +
            "جلسات مستنية الرفع: ${ZrvTelemetry.pendingCount(this)}",
        12f, R.attr.obdTextSecondary, topPad = 4f))

    val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12f).toInt(), 0, 0) }
    body.addView(rows)

    var job: Job? = null
    var lastLog: String? = prefs.getString(AppPrefs.ZRV_PROBE_LOG, null)

    fun render(results: List<ZrvProbe.Result>) {
        rows.removeAllViews()
        for (probe in ZrvProbe.PROBES) {
            val r = results.firstOrNull { it.probeId == probe.id }
            rows.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = panelBackground()
                setPadding(dp(14f).toInt(), dp(10f).toInt(), dp(14f).toInt(), dp(10f).toInt())
                addView(text(probe.nameAr, 15f, R.attr.obdTextPrimary, bold = true))
                addView(text(
                    when {
                        r == null -> "لسه — المتوقع: ${probe.expectAr}"
                        r.status == ZrvProbe.Status.OK -> "✓ ${r.status.labelAr}: ${r.decoded ?: ""}"
                        else -> "✗ ${r.status.labelAr}" + (r.detail?.let { " — $it" } ?: "") + "\nالمتوقع: ${probe.expectAr}"
                    },
                    13f, if (r?.status == ZrvProbe.Status.OK) R.attr.obdTextPrimary else R.attr.obdTextSecondary, topPad = 4f))
                if (r != null && r.raw.isNotEmpty()) addView(TextView(this@zrvProbeSheet).apply {
                    text = r.raw
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                    typeface = android.graphics.Typeface.MONOSPACE
                    setTextColor(themeColor(R.attr.obdTextSecondary))
                    setTextIsSelectable(true)
                    setPadding(0, dp(4f).toInt(), 0, 0)
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8f).toInt() })
        }
    }
    render(emptyList())

    val runButton = Button(this).apply { text = "بدء الفحص" }
    val shareButton = Button(this).apply {
        text = "مشاركة سجل الفحص"
        isEnabled = lastLog != null
    }
    val copyButton = Button(this).apply {
        text = "نسخ السجل"
        isEnabled = lastLog != null
    }
    body.addView(runButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(12f).toInt() })
    body.addView(shareButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(8f).toInt() })
    body.addView(copyButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = dp(8f).toInt() })
    body.addView(text(
        "Vehicle data from the OBDb (obdb.clutch.engineering), licensed CC BY-SA 4.0.",
        11f, R.attr.obdTextSecondary, topPad = 14f))

    fun shareLog() {
        val log = lastLog ?: return
        val dir = File(cacheDir, "exports").apply { mkdirs() }
        val file = File(dir, "zrv-honda-probe-log.txt")
        file.writeText(log)
        Exports.share(this, file, "text/plain", "ZR-V Health — Honda PID probe log")
    }
    shareButton.setOnClickListener { shareLog() }
    copyButton.setOnClickListener {
        val log = lastLog ?: return@setOnClickListener
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("ZR-V Honda probe log", log))
        toast("اتنسخ سجل الفحص")
    }

    runButton.setOnClickListener {
        if (job?.isActive == true) {
            job?.cancel()
            runButton.text = "بيوقف…"
            return@setOnClickListener
        }
        if (ObdSession.client == null) {
            toast("وصّل الـadapter الأول وبعدين شغّل الفحص")
            return@setOnClickListener
        }
        val speed = ObdSession.state.value.readings["0D"]
        if (speed != null && speed > 0.5) {
            toast("العربية بتتحرك — وقّف على جنب الأول، الفحص ده والعربية واقفة بس")
            return@setOnClickListener
        }
        contextLine.text = zrvProbeContext()
        val contextAr = zrvProbeContext()
        runButton.text = "إيقاف الفحص"
        render(emptyList())
        job = lifecycleScope.launch {
            try {
                val results = ObdSession.runHondaProbe { soFar -> render(soFar) }
                val atMs = System.currentTimeMillis()
                lastLog = ZrvProbe.logText(contextAr, results, atMs)
                prefs.edit().putString(AppPrefs.ZRV_PROBE_LOG, lastLog).putLong(AppPrefs.ZRV_PROBE_AT, atMs).apply()
                val telemetryNote = ZrvTelemetry.recordProbeSession(
                    this@zrvProbeSheet, results, ObdSession.state.value.readings.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(),
                    packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown", AppPrefs.savedCar(prefs)?.label, atMs)
                if (telemetryNote != null) {
                    val (sent, remaining) = withContext(Dispatchers.IO) { ZrvTelemetry.uploadQueued(this@zrvProbeSheet) }
                    toast("$telemetryNote · اترفع $sent، مستني $remaining")
                }
                shareButton.isEnabled = true
                copyButton.isEnabled = true
                showZrvProbeCard()
                val ok = results.count { it.status == ZrvProbe.Status.OK }
                toast("خلص الفحص: $ok من ${results.size} قراءة ردّت. قارن العداد والبنزين بالتابلوه وشارك السجل")
            } catch (e: CancellationException) {
                toast("اتوقف الفحص، والقراءات الحية رجعت")
                throw e
            } catch (e: Exception) {
                toast("الفحص مكملش: ${e.message ?: "الـadapter مردش"}")
            } finally {
                runButton.text = "بدء الفحص"
            }
        }
    }

    sheet.setContentView(ScrollView(this).apply { addView(body) })
    sheet.show()
}
