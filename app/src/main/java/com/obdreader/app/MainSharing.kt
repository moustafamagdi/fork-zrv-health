package com.obdreader.app

import android.widget.TextView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.TelemetryJob
import com.obdreader.app.session.Updater
import com.obdreader.app.session.ZrvTelemetry

internal fun MainActivity.bindSharing(button: TextView) {
    fun t(ar: String,en: String) = AppLanguage.t(ar,en)
    if (Updater.isPrivateBeta(this)) {
        button.text = t("المزامنة غير متاحة في النسخة التجريبية","Sync unavailable in beta")
        return
    }
    fun refresh() {
        val state = when {
            ZrvTelemetry.enabled(this) -> t("مفعّلة · إدارة","On · Manage")
            ZrvTelemetry.hasGrant(this) -> t("متوقفة · راجع الموافقة السابقة","Paused · Review previous consent")
            else -> t("متوقفة · تفعيل","Off · Enable")
        }
        val label = archiveState()+"\n"+fuelSyncState()+"\n"+t("مزامنة ملخصات الرحلات","Cloud trip summaries") + " · " + state +
            (if (ZrvTelemetry.hasGrant(this)) "\n" + t("معلّق","Pending") + " " + ZrvTelemetry.pendingCount(this) +
                " · " + t("محفوظ محليًا فقط","Held locally") + " " + ZrvTelemetry.rejectedCount(this) else "") +
            ZrvTelemetry.lastSent(this).takeIf { it > 0 }?.let {
                "\n" + t("آخر رفع","Last upload") + " " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))
            }.orEmpty()
        button.text = label
        findViewById<TextView>(R.id.telemetryToggleStrip)?.text = label
    }
    if ((ZrvTelemetry.enabled(this) && ZrvTelemetry.pendingCount(this)>0) || com.obdreader.app.session.ArchiveSync.fuelCounts(this).first>0) TelemetryJob.schedule(this)
    refresh()
    button.minimumHeight = dp(48f).toInt()
    button.isFocusable = true
    fun summaries() {
        refresh()
        val active = ZrvTelemetry.enabled(this)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(t("مزامنة ملخصات الرحلات","Cloud trip summaries"))
            .setMessage(t(
                "ارفع ملخصات الرحلات الجديدة والمعلّقة إلى خادم التطبيق على Cloudflare بمعرّف عشوائي لهذا الجهاز. تشمل اليوم، المسافة، المدد، متوسط وأقصى سرعة، الوقود التقديري ومدد السخونة. لا نرفع المسار أو رقم الهيكل أو الفواتير أو الفحص الخام. الرفع في اتجاه واحد. تُحذف الملخصات بعد 30 يومًا في دورة التنظيف اليومية. الإيقاف يحذف قائمة الانتظار المحلية فقط ويترك رحلاتك على الهاتف.",
                "Upload new and pending trip summaries to the app’s Cloudflare server with a random device ID. Includes day, distance, durations, average and top speeds, estimated fuel and heat counters. No routes, VIN, receipts or raw diagnostics. One-way upload. Daily cleanup removes summaries older than 30 days. Stopping discards the local queue and keeps your trips."))
            .setNegativeButton(android.R.string.cancel,null)
        if (ZrvTelemetry.hasGrant(this)) dialog.setNeutralButton(t("إلغاء وحذف المعلّق","Revoke and discard pending")) { _,_ ->
            if (!ZrvTelemetry.setEnabled(this,false)) toast(t("تعذّر حفظ الاختيار","Could not save choice"))
            refresh()
        }
        dialog.setPositiveButton(if (active) t("إعادة المحاولة","Retry") else t("تفعيل المزامنة","Enable sync")) { _,_ ->
            if (active) TelemetryJob.schedule(this)
            else if (!ZrvTelemetry.setEnabled(this,true)) toast(t("تعذّر حفظ الاختيار","Could not save choice"))
            refresh()
        }.show()
    }
    button.setOnClickListener {
        refresh()
        MaterialAlertDialogBuilder(this).setTitle(t("المزامنة السحابية","Cloud sync"))
            .setItems(arrayOf(archiveState(),t("إدارة ملخصات الرحلات","Manage trip summaries"),fuelSyncState())) { _,i ->
                when(i) { 0 -> archiveSettings(::refresh); 1 -> summaries(); 2 -> fuelSyncSettings(::refresh) }
            }.show()
    }
}
