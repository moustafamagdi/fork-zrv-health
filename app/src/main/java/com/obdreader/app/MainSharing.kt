package com.obdreader.app

import android.widget.CheckBox
import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.ZrvTelemetry

internal fun MainActivity.bindSharing(button: TextView) {
    fun t(ar: String, en: String) = AppLanguage.t(ar, en)
    fun refresh() {
        val label = getString(R.string.vehicle_privacy) + " · " + if (!ZrvTelemetry.networkAvailable)
            t("المشاركة متوقفة مؤقتًا · السجلات على هاتفك", "Sharing paused · Records remain on your phone") +
                (if (ZrvTelemetry.enabled(this)) "\n" + t("إلغاء الموافقة وحذف المعلّق", "Revoke consent and discard pending") else "")
        else if (ZrvTelemetry.enabled(this))
            t("المشاركة مفعّلة · إيقاف وحذف المعلّق", "Sharing on · Stop and discard pending") +
                "\n" + t("معلّق", "Pending") + " " + ZrvTelemetry.pendingCount(this) +
                " · " + t("مرفوض", "Rejected") + " " + ZrvTelemetry.rejectedCount(this) +
                ZrvTelemetry.lastSent(this).takeIf { it > 0 }?.let {
                    "\n" + t("آخر رفع", "Last sent") + " " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))
                }.orEmpty()
        else t("المشاركة متوقفة · مراجعة الخيارات", "Sharing off · Review options")
        button.text = label
        findViewById<TextView>(R.id.telemetryToggleStrip)?.text = label
    }
    if (ZrvTelemetry.enabled(this) && ZrvTelemetry.pendingCount(this) > 0)
        com.obdreader.app.session.TelemetryJob.schedule(this)
    refresh()
    button.minimumHeight = dp(48f).toInt()
    button.isFocusable = true
    button.setOnClickListener {
        if (ZrvTelemetry.enabled(this)) {
            ZrvTelemetry.setEnabled(this, false)
            refresh()
            toast(t("المشاركة توقفت. البيانات المرسلة سابقًا تظل على الخادم.", "Sharing stopped. Previously sent data remains on the server."))
            return@setOnClickListener
        }
        if (!ZrvTelemetry.networkAvailable) {
            toast(t("المشاركة عن بُعد غير مفعلة في النسخة التجريبية", "Remote sharing is unavailable in this review build"))
            return@setOnClickListener
        }
        val personal = CheckBox(this).apply {
            isChecked = false
            text = t("اختياري · مشاركة ملخصات الرحلات وسجل الوقود والصيانة والتكاليف والعداد",
                "Optional · Also share trip summaries, fuel and service history, costs and odometer")
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(t("مراجعة المشاركة", "Review data sharing"))
            .setMessage(t(
                "لتحسين تشخيص هوندا، يتم إرسال القراءات والسرعات وأكواد الأعطال ونتائج الفحص الخام وإعدادات التطبيق وأحداث Android Auto ونوع السيارة والتوقيت بمعرّف عشوائي إلى خادم التطبيق. لا نرسل إحداثيات المسار. لا توجد مدة حذف تلقائي محددة. إيقاف المشاركة يحذف المعلّق فقط ولا يسحب ما تم إرساله.",
                "To improve Honda diagnostics, the app sends sensor values, speeds, fault codes, raw probe results, settings, Android Auto events, vehicle profile and timestamps to the app server with a random ID. Route coordinates are excluded. No automatic deletion period is specified. Stopping discards pending uploads. It cannot recall data already sent."))
            .setView(personal)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(t("تفعيل المشاركة", "Enable sharing")) { _, _ ->
                ZrvTelemetry.setEnabled(this, true, personal.isChecked)
                refresh()
                if (!ZrvTelemetry.enabled(this)) toast(t("تعذر حفظ الاختيار", "Could not save choice"))
            }.show()
    }
}
