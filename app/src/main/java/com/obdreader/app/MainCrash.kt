package com.obdreader.app

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.obdreader.app.session.CrashCatcher
import com.obdreader.app.session.Exports

private fun lt(ar: String, en: String) = com.obdreader.app.session.AppLanguage.t(ar, en)

// The report from the last time the app closed unexpectedly (see session/CrashCatcher.kt).

/**
 * If the app closed unexpectedly last time, says so once and offers the report: saved to the
 * phone or shared, it can show the developer what went wrong. Either way, or "No thanks", it's
 * then deleted from the app's storage, so it's only ever offered once.
 */
internal fun MainActivity.offerCrashReport() {
    val report = CrashCatcher.pending(this) ?: return
    val copy = try {
        Exports.exportFile(this, "OBD2Reader_crash_report.txt").also { report.copyTo(it, overwrite = true) }
    } catch (e: Exception) {
        CrashCatcher.clear(this); return
    }
    CrashCatcher.clear(this)
    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.crash_title)
        .setMessage(R.string.crash_text)
        .setPositiveButton(R.string.crash_send) { _, _ -> offerFile(copy, lt("تقرير انهيار OBD2 Reader", "OBD2 Reader crash report")) }
        .setNegativeButton(R.string.crash_no_thanks) { _, _ -> copy.delete() }
        .show()
}

/** Debug builds: the test tour asks for a sample report (made-up error, no car), so the window can be checked. */
internal fun MainActivity.crashReportDemoIfAsked(intent: android.content.Intent?) {
    if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0 || intent?.getBooleanExtra("crash_report_demo", false) != true) return
    intent.removeExtra("crash_report_demo")
    CrashCatcher.saveSample(this)
}

