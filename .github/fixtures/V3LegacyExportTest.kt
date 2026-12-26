package com.obdreader.app.session

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.FillUp
import com.obdreader.app.obd.Maintenance
import com.obdreader.app.obd.TripSummary
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/** Compiled ONLY against pinned pre-V3 source in CI; never part of a distributed APK. */
@RunWith(AndroidJUnit4::class)
class V3LegacyExportTest {
    @Test fun createOldAppBackup() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("com.moustafamagdi.zrvhealth", ctx.packageName)
        val prefs = AppPrefs.of(ctx)
        assertTrue(prefs.edit().clear().putString(AppPrefs.CAR_MAKE, "Honda")
            .putString(AppPrefs.CAR_MODEL,"ZR-V").putInt(AppPrefs.CAR_YEAR,2025)
            .putString(AppPrefs.CAR_ENGINE,"1.5 turbo").commit())
        val carId=requireNotNull(CarGarage.load(prefs).active)
        val trip=requireNotNull(TripSummary.decode("start=1000;end=2000;km=25.0;drive=900;conn=1000;idle=60")).copy(carId=carId)
        val fill=FillUp(1000L,32.3,32473.0,true,2.33,15.0,15.0)
        val item=Maintenance.parseItems(null).map {
            if (it.id == Maintenance.ItemId.OIL) it.copy(intervalKm=12345,intervalMonths=7,lastDoneMs=500L,lastDoneOdoKm=32000.0) else it
        }
        val service=Maintenance.HistoryEntry(Maintenance.ItemId.OIL,500L,32000.0,90.0,"baseline")
        assertTrue(prefs.edit().putString(DriveScorer.PREF_TRIP_HISTORY,trip.encode())
            .putString(AppPrefs.ZRV_FILLUPS,FillUp.encodeAll(listOf(fill)))
            .putString(AppPrefs.ZRV_MAINT_ITEMS,Maintenance.encodeItems(item))
            .putString(AppPrefs.ZRV_MAINT_HISTORY,Maintenance.encodeHistory(listOf(service))).commit())
        CarGarage.load(prefs)
        val csv=File(LogRecorder.folder(ctx),"OBD2Reader_2026-12-26_070000.csv")
        csv.writeText("Time,Seconds,RPM\n2026-12-26 07:00:00.000,0,800\n")
        val zip=File(ctx.filesDir,"v3-legacy.zip")
        Backups.write(ctx,Uri.fromFile(zip),false,false)
        assertTrue(zip.isFile)
        ZipFile(zip).use { z ->
            assertNotNull(z.getEntry("settings.txt"))
            assertNotNull(z.getEntry("drives/"+csv.name))
            assertFalse(z.entries().asSequence().any{it.name.contains(".sqlite")})
        }
    }
}
