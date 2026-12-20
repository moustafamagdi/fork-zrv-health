package com.obdreader.app

import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.io.File

private fun lt2(ar: String, en: String) = com.obdreader.app.session.AppLanguage.t(ar, en)

const val KING_INSTALLER_PACKAGE = "com.example.kinginstaller"
private const val KING_INSTALLER_URL = "https://github.com/fcaronte/KingInstaller/releases"

/** Android Auto fix: hand an APK to King Installer so it installs as if from Play Store. */
internal fun MainActivity.sendApkToKingInstaller(apk: File) {
    val uri = try {
        FileProvider.getUriForFile(this, "$packageName.files", apk)
    } catch (e: Exception) {
        toast(lt2("معرفتش أجهز ملف البرنامج.", "Couldn't prepare the app file.")); return
    }
    val installed = try { packageManager.getPackageInfo(KING_INSTALLER_PACKAGE, 0); true }
        catch (e: Exception) { false }
    if (!installed) {
        MaterialAlertDialogBuilder(this)
            .setTitle(lt2("إصلاح Android Auto", "Fix Android Auto"))
            .setMessage(lt2(
                "King Installer مش مثبّت. ثبّته الأول، وبعدين ارجع دوس «إصلاح Android Auto» والبرنامج هيبعتله النسخة الحالية يثبتها عشان تظهر في شاشة العربية.",
                "King Installer isn't installed. Install it first, then tap \"Fix Android Auto\" again and the app will send it the current version to install so it appears on the car screen."))
            .setPositiveButton(lt2("افتح صفحة King Installer", "Open King Installer page")) { _, _ ->
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(KING_INSTALLER_URL))) } catch (e: Exception) { }
            }
            .setNeutralButton(lt2("مشاركة الملف", "Share the file")) { _, _ -> shareApk(uri) }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        return
    }
    val intent = Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "application/vnd.android.package-archive")
        setPackage(KING_INSTALLER_PACKAGE)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        grantUriPermission(KING_INSTALLER_PACKAGE, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        startActivity(intent)
        toast(lt2("اتفتح King Installer — دوس Install as king عشان البرنامج يظهر في العربية.",
            "King Installer opened — tap Install as king so the app appears in the car."))
    } catch (e: Exception) {
        shareApk(uri)
    }
}

private fun MainActivity.shareApk(uri: Uri) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/vnd.android.package-archive"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try { startActivity(Intent.createChooser(send, lt2("ابعت البرنامج لـKing Installer", "Send the app to King Installer"))) }
    catch (e: Exception) { toast(lt2("معرفتش أفتح المشاركة.", "Couldn't open sharing.")) }
}

/** Copy the currently installed APK out and send it to King Installer. */
internal fun MainActivity.fixAndroidAuto() {
    val src = File(applicationInfo.sourceDir)
    val dir = File(cacheDir, "exports").apply { mkdirs() }
    val dest = File(dir, "ZR-V-Health-${appVersion()}.apk")
    try {
        if (!dest.exists() || dest.length() != src.length()) src.copyTo(dest, overwrite = true)
    } catch (e: Exception) {
        toast(lt2("معرفتش أنسخ نسخة البرنامج الحالية.", "Couldn't copy the current app version.")); return
    }
    sendApkToKingInstaller(dest)
}
