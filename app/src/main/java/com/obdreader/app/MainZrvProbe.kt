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
import com.obdreader.app.session.AppLanguage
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
    setCardSummary(summary, if (at > 0L) {
        val when_ = SimpleDateFormat("d MMM, h:mm a", Locale.getDefault()).format(Date(at))
        AppLanguage.t("آخر فحص: $when_\nالنتائج والمشاركة وإعادة الفحص من زر الفحص، والعربية واقفة.","Last probe: $when_\nResults, sharing and re-running are behind the probe button; keep the car stationary.")
    } else {
        AppLanguage.t("قراءات هوندا الخاصة، قراءة فقط.\nالعداد والبنزين باللتر وحرارة CVT وغيرها؛ العربية واقفة.","Honda-specific readings, read-only.\nOdometer, fuel litres, CVT temperature and more; keep the car stationary.")
    })
}

private fun MainActivity.zrvProbeContext(): String {
    val s = ObdSession.state.value
    val rpm = s.readings["0C"]?.let { String.format(Locale.US, "%,.0f", it) } ?: "—"
    val coolant = (s.readings["05"] ?: s.readings["67"])?.let { String.format(Locale.US, "%.0f", it) } ?: "—"
    val speed = s.readings["0D"]?.let { String.format(Locale.US, "%.0f", it) } ?: "—"
    val volts = s.readings["42"]?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
    return AppLanguage.t("السياق وقت الفحص: RPM $rpm · حرارة المية $coolant °C · السرعة $speed كم/س · فولت PID 42 ‏$volts V","Context at probe time: RPM $rpm · coolant $coolant °C · speed $speed km/h · PID 42 voltage $volts V") +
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
        text = AppLanguage.t("فحص Honda PIDs (تجريبي)","Honda PID probe (experimental)")
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f); typeface = titleTypeface()
        setTextColor(themeColor(R.attr.obdTextPrimary))
    })
    body.addView(text(
        AppLanguage.t("قبل ما تبدأ: العربية واقفة على فرامل اليد، الموتور شغال وسخن أو الكونتاكت مفتوح، وانت موصّل الـadapter. " +
            "الفحص قراءة فقط (مش بيكتب حاجة على العربية) وبياخد دقيقة أو اتنين، والقراءات الحية هتقف مؤقتًا وترجع لوحدها. " +
            "لو ظهرت لمبة تحذير أو حاجة غريبة، دوس إيقاف. بعد الفحص قارن العداد والبنزين بالتابلوه وابعت السجل.",
            "Before you start: car stationary with handbrake on, engine running warm or ignition on, adapter connected. " +
            "The probe is read-only (it writes nothing to the car), takes a minute or two, and live readings pause then resume by themselves. " +
            "If a warning light or anything odd appears, tap Stop. Afterwards compare odometer and fuel with the dash and send the log."),
        13f, R.attr.obdTextSecondary, topPad = 6f))
    val contextLine = text(zrvProbeContext(), 13f, R.attr.obdTextSecondary, topPad = 8f)
    body.addView(contextLine)

    val telemetrySwitch = Switch(this).apply {
        text = AppLanguage.t("مشاركة قراءات مجهولة لتحسين البرنامج (اختياري)","Share anonymous readings to improve the app (optional)")
        isChecked = ZrvTelemetry.enabled(this@zrvProbeSheet)
        setTextColor(themeColor(R.attr.obdTextPrimary))
        setPadding(0, dp(12f).toInt(), 0, 0)
        setOnCheckedChangeListener { _, on ->
            ZrvTelemetry.setEnabled(this@zrvProbeSheet, on)
            toast(if (on) AppLanguage.t("اتفعّلت المشاركة المجهولة","Anonymous sharing enabled") else AppLanguage.t("اتوقفت المشاركة","Sharing stopped"))
        }
    }
    body.addView(telemetrySwitch)
    body.addView(text(
        AppLanguage.t("لو فعّلتها: كل فحص وجلسة قراءات حية بيتسجلوا (قراءات العربية والـPIDs المرشحة بس، بمعرّف عشوائي مجهول لكل تثبيت) " +
            "وبيترفعوا لما يكون فيه نت عشان نحسّن فهم قراءات هوندا. مفيش رقم شاسيه ولا موقع ولا اسم. مقفولة افتراضيًا، وتقدر تقفلها أي وقت. " +
            "جلسات مستنية الرفع: ${ZrvTelemetry.pendingCount(this)}",
            "If enabled: every probe and live-data session is recorded (car readings and candidate PIDs only, with a random anonymous per-install ID) " +
            "and uploaded when online to improve understanding of Honda readings. No VIN, location or name. Off by default; you can turn it off any time. " +
            "Sessions waiting to upload: ${ZrvTelemetry.pendingCount(this)}"),
        12f, R.attr.obdTextSecondary, topPad = 4f))

    val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12f).toInt(), 0, 0) }
    body.addView(rows)

    var job: Job? = null
    var lastLog: String? = prefs.getString(AppPrefs.ZRV_PROBE_LOG, null)

    // Cards are built once and updated in place: rebuilding all 18 cards (backgrounds,
    // selectable raw text) on every result froze scrolling while the probe ran.
    class ProbeCard(val status: TextView, val raw: TextView)
    val cards = ZrvProbe.PROBES.map { probe ->
        val status = text("", 13f, R.attr.obdTextSecondary, topPad = 4f)
        val raw = TextView(this).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            typeface = android.graphics.Typeface.MONOSPACE
            setTextColor(themeColor(R.attr.obdTextSecondary))
            setPadding(0, dp(4f).toInt(), 0, 0)
            visibility = View.GONE
        }
        rows.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBackground()
            setPadding(dp(14f).toInt(), dp(10f).toInt(), dp(14f).toInt(), dp(10f).toInt())
            addView(text(probe.name, 15f, R.attr.obdTextPrimary, bold = true))
            addView(status); addView(raw)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { bottomMargin = dp(8f).toInt() })
        ProbeCard(status, raw)
    }
    var renderedCount = -1
    fun render(results: List<ZrvProbe.Result>) {
        if (results.size == renderedCount && results.isNotEmpty()) return
        renderedCount = results.size
        val byId = results.associateBy { it.probeId }
        ZrvProbe.PROBES.forEachIndexed { i, probe ->
            val r = byId[probe.id]; val card = cards[i]
            val statusText = when {
                r == null -> AppLanguage.t("لسه — المتوقع: ${probe.expect}","Pending — expected: ${probe.expect}")
                r.status == ZrvProbe.Status.OK -> "✓ ${r.status.label}: ${r.decoded ?: ""}"
                else -> "✗ ${r.status.label}" + (r.detail?.let { " — $it" } ?: "") + AppLanguage.t("\nالمتوقع: ${probe.expect}","\nExpected: ${probe.expect}")
            }
            if (card.status.text.toString() != statusText) {
                card.status.text = statusText
                card.status.setTextColor(themeColor(if (r?.status == ZrvProbe.Status.OK) R.attr.obdTextPrimary else R.attr.obdTextSecondary))
            }
            val rawText = r?.raw.orEmpty()
            if (card.raw.text.toString() != rawText) card.raw.text = rawText
            card.raw.visibility = if (rawText.isEmpty()) View.GONE else View.VISIBLE
        }
    }
    render(emptyList())

    val runButton = Button(this).apply { text = AppLanguage.t("بدء الفحص","Start probe") }
    val shareButton = Button(this).apply {
        text = AppLanguage.t("مشاركة سجل الفحص","Share probe log")
        isEnabled = lastLog != null
    }
    val copyButton = Button(this).apply {
        text = AppLanguage.t("نسخ السجل","Copy log")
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
        toast(AppLanguage.t("اتنسخ سجل الفحص","Probe log copied"))
    }

    runButton.setOnClickListener {
        if (job?.isActive == true) {
            job?.cancel()
            runButton.text = AppLanguage.t("بيوقف…","Stopping…")
            return@setOnClickListener
        }
        if (ObdSession.client == null) {
            toast(AppLanguage.t("وصّل الـadapter الأول وبعدين شغّل الفحص","Connect the adapter first, then run the probe"))
            return@setOnClickListener
        }
        val speed = ObdSession.state.value.readings["0D"]
        if (speed != null && speed > 0.5) {
            toast(AppLanguage.t("العربية بتتحرك — وقّف على جنب الأول، الفحص ده والعربية واقفة بس","Car is moving — pull over first; this probe is stationary-only"))
            return@setOnClickListener
        }
        contextLine.text = zrvProbeContext()
        val contextAr = zrvProbeContext()
        runButton.text = AppLanguage.t("إيقاف الفحص","Stop probe")
        render(emptyList())
        job = lifecycleScope.launch {
            try {
                val results = ObdSession.runHondaProbe { soFar -> render(soFar) }
                val atMs = System.currentTimeMillis()
                lastLog = ZrvProbe.logText(contextAr, results, atMs)
                prefs.edit().putString(AppPrefs.ZRV_PROBE_LOG, lastLog).putLong(AppPrefs.ZRV_PROBE_AT, atMs).apply()
                val telemetryNote = ZrvTelemetry.recordProbeSession(
                    this@zrvProbeSheet, results, ObdSession.state.value.readings.mapNotNull { (k, v) -> v?.let { k to it } }.toMap(),
                    packageManager.getPackageInfo(packageName, 0).versionName ?: "unknown", AppPrefs.savedCar(prefs)?.label, atMs, ObdSession.state.value)
                if (telemetryNote != null) {
                    val (sent, remaining) = withContext(Dispatchers.IO) { ZrvTelemetry.uploadQueued(this@zrvProbeSheet) }
                    toast(AppLanguage.t("$telemetryNote · اترفع $sent، مستني $remaining","$telemetryNote · uploaded $sent, waiting $remaining"))
                }
                shareButton.isEnabled = true
                copyButton.isEnabled = true
                showZrvProbeCard()
                val ok = results.count { it.status == ZrvProbe.Status.OK }
                toast(AppLanguage.t("خلص الفحص: $ok من ${results.size} قراءة ردّت. قارن العداد والبنزين بالتابلوه وشارك السجل","Probe finished: $ok of ${results.size} readings answered. Compare odometer and fuel with the dash and share the log"))
            } catch (e: CancellationException) {
                toast(AppLanguage.t("اتوقف الفحص، والقراءات الحية رجعت","Probe stopped; live readings resumed"))
                throw e
            } catch (e: Exception) {
                toast(AppLanguage.t("الفحص مكملش: ${e.message ?: "الـadapter مردش"}","Probe did not finish: ${e.message ?: "adapter did not answer"}"))
            } finally {
                runButton.text = AppLanguage.t("بدء الفحص","Start probe")
            }
        }
    }

    sheet.setContentView(ScrollView(this).apply {
        isNestedScrollingEnabled = true
        isFillViewport = true
        addView(body)
    })
    sheet.behavior.isFitToContents = false
    sheet.behavior.state = com.google.android.material.bottomsheet.BottomSheetBehavior.STATE_EXPANDED
    sheet.show()
}
