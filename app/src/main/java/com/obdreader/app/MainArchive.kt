package com.obdreader.app

import android.text.InputType
import android.view.View
import android.widget.*
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.session.AppLanguage
import com.obdreader.app.session.ArchiveSync

internal fun MainActivity.archiveState():String {
    fun t(ar:String,en:String)=AppLanguage.t(ar,en)
    val state=when {
        !ArchiveSync.enabled(this)->t("متوقف","Off")
        ArchiveSync.denied(this)->t("راجع كود الربط","Check pairing code")
        ArchiveSync.pairing(this)->t("بانتظار الربط","Pairing pending")
        ArchiveSync.gps(this)->t("مفعّل بالموقع","On with GPS")
        else->t("مفعّل بدون موقع","On without GPS")
    }
    return t("أرشيف القراءات","Full readings")+" · "+state+" · "+t("معلّق ","Pending ")+ArchiveSync.count(this)
}

internal fun MainActivity.archiveSettings(refresh:()->Unit) {
    fun t(ar:String,en:String)=AppLanguage.t(ar,en)
    val linked=ArchiveSync.enabled(this) && !ArchiveSync.pairing(this)
    val box=LinearLayout(this).apply {
        orientation=LinearLayout.VERTICAL
        val pad=dp(20f).toInt()
        setPadding(pad,pad,pad,pad)
    }
    box.addView(TextView(this).apply {
        text=t("يرفع التطبيق التسجيلات الجديدة تلقائيًا بعد إغلاقها إلى حساب مالك التطبيق على Cloudflare لتحليلها. تشمل كل العينات وتوقيتها ومصادرها، لمدة 90 يومًا، وملخصًا لمدة 180 يومًا. اختَر التسجيلات السابقة من عارض الرحلة. الإيقاف يلغي المعلّق ويحتاج كودًا جديدًا عند الربط مجددًا. ما سبق رفعه يظل حتى انتهاء مدته.",
            "After recording ends, new files upload to the app owner’s Cloudflare account for analysis. All recorded samples, timestamps and sources are retained for 90 days, summaries for 180. Select older originals in the trip viewer. Stopping cancels pending uploads and requires a new code to re-pair. Uploaded data expires separately.")
    })
    val code=EditText(this).apply {
        hint=t("كود الربط لمرة واحدة","One-time pairing code")
        inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        importantForAutofill=View.IMPORTANT_FOR_AUTOFILL_NO
        isSaveEnabled=false
        layoutDirection=View.LAYOUT_DIRECTION_LTR
        setSingleLine()
    }
    if (!linked) {
        if (com.obdreader.app.session.PersonalTrips.build(this)) box.addView(TextView(this).apply {
            text=t("النسخة الشخصية: الربط لأول مرة يفعّل التسجيل والمسار والقراءات والموقع والملخصات تلقائيًا. يمكنك تغييرها لاحقًا.",
                "Personal build: first pairing enables recording, routes, location uploads and summaries. You can change these later.")
        })
        box.addView(code)
    }
    val location=CheckBox(this).apply {
        text=t("إرسال إحداثيات المسار ودقة الموقع عند توفرهما (اختياري)","Include recorded GPS coordinates and accuracy (optional)")
        isChecked=ArchiveSync.gps(this@archiveSettings) ||
            (!linked && com.obdreader.app.session.PersonalTrips.build(this@archiveSettings))
        if (!linked && com.obdreader.app.session.PersonalTrips.build(this@archiveSettings)) visibility=View.GONE
    }
    box.addView(location)
    val dialog=MaterialAlertDialogBuilder(this)
        .setTitle(archiveState())
        .setView(ScrollView(this).apply {addView(box)})
        .setNegativeButton(android.R.string.cancel,null)
        .setPositiveButton(if(linked)t("حفظ وإعادة المحاولة","Save and retry") else t("ربط وتفعيل","Pair and enable"),null)
    if(ArchiveSync.enabled(this)) dialog.setNeutralButton(t("إيقاف الأرشيف","Stop archive")) { _,_ ->
        ArchiveSync.revoke(this)
        refresh()
    }
    if (!linked && com.obdreader.app.session.PersonalTrips.build(this) && !ArchiveSync.enabled(this)) {
        dialog.setNeutralButton(t("اختيار ملف الربط","Choose pairing file")) { _,_ ->
            pairingFile.launch(arrayOf("text/plain","application/octet-stream"))
        }
    }
    val shown=dialog.show()
    shown.getButton(-1).setOnClickListener {
        if(ArchiveSync.configure(this,code.text.toString().trim().lowercase(),location.isChecked)) {
            refresh()
            shown.dismiss()
            toast(t("راجع حالة الأرشيف بعد الاتصال","Check archive status once connected"))
        } else code.error=t("أدخل كود الربط المكوّن من 24 خانة","Enter the 24-character code")
    }
}

internal fun MainActivity.fuelSyncState():String {
    fun t(ar:String,en:String)=AppLanguage.t(ar,en)
    val (pending,sent,held)=ArchiveSync.fuelCounts(this)
    val state=if(!ArchiveSync.fuelEnabled(this)) t("متوقفة","Off")
    else t("مفعلة","On")+" · "+t("سبق رفعه ","Previously uploaded ")+sent+" · "+t("معلق ","Pending ")+pending+" · "+t("محلي فقط ","Held locally ")+held
    return t("مزامنة سجل التفويل","Fuel journal sync")+" · "+state
}

internal fun MainActivity.fuelSyncSettings(refresh:()->Unit) {
    fun t(ar:String,en:String)=AppLanguage.t(ar,en)
    if(!ArchiveSync.paired(this)) {
        MaterialAlertDialogBuilder(this).setTitle(t("مزامنة سجل التفويل","Fuel journal sync"))
            .setMessage(t("اربط أرشيف القراءات بحساب المالك أولًا. لا تُرسل سجلات التفويل بدون ربط آمن وموافقة مستقلة.",
                "Pair the readings archive to the owner first. Fuel records require secure pairing and independent consent."))
            .setPositiveButton(android.R.string.ok,null).show()
        return
    }
    val active=ArchiveSync.fuelEnabled(this)
    val last=ArchiveSync.fuelLast(this).takeIf { it>0 }?.let {
        "\n"+t("آخر رفع مؤكد: ","Last confirmed upload: ")+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))
    }.orEmpty()
    val dialog=MaterialAlertDialogBuilder(this).setTitle(fuelSyncState())
        .setMessage(t("بموافقتك، يرفع التطبيق التفويلات المحفوظة السابقة والجديدة وتصحيحاتها لحساب المالك على Cloudflare: الوقت، اللترات، حالة امتلاء التانك، عداد السيارة، السعر والمبلغ إن أدخلتهما، وتقديرات/تغطية الوقود للمعايرة. لا صور فواتير أو أرقام بطاقات أو إحداثيات أو VIN. تُحذف نسخ السحابة بعد 180 يومًا؛ الإيقاف يمنع الرفع التالي ولا يحذف ما سبق رفعه فورًا. عند إعادة التفعيل بنفس الربط لا تُعاد التفويلات المؤكدة غير المعدلة، حتى بعد انتهاء مدة حفظها. السجل الأصلي يظل على الهاتف. هذه مزامنة رفع فقط، وليست استعادة.",
            "With consent, upload existing and future saved fills and corrections to the paired owner's Cloudflare account: time, litres, full/partial, odometer, optional fuel unit price/payment amount and estimate/coverage for calibration. No receipt images, card numbers, coordinates or VIN. Cloud records expire after 180 days; disabling stops future upload, not immediate deletion of already uploaded records. Re-enabling with the same pairing does not resend unchanged acknowledged fills, even after retention expires. The local journal stays. One-way upload, not restore.")+last)
        .setNegativeButton(android.R.string.cancel,null)
    if(active) dialog.setNeutralButton(t("إيقاف المزامنة","Disable sync")) { _,_ ->
        if(!ArchiveSync.setFuelEnabled(this,false)) toast(t("تعذر حفظ الاختيار","Could not save choice"))
        refresh()
    }
    dialog.setPositiveButton(if(active)t("إعادة المحاولة","Retry") else t("موافق، تفعيل ورفع السجل","Agree and upload journal")) { _,_ ->
        if(active) ArchiveSync.retryFuel(this)
        else if(!ArchiveSync.setFuelEnabled(this,true)) toast(t("تعذر حفظ الاختيار","Could not save choice"))
        refresh()
    }.show()
}
