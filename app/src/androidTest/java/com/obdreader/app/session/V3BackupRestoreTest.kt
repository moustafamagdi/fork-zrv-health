package com.obdreader.app.session

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.Maintenance
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/** Separate app package is deliberately empty; it must recover from the old application's actual export. */
@RunWith(AndroidJUnit4::class)
class V3BackupRestoreTest {
    private val ctx get()=InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs get()=AppPrefs.of(ctx)
    private val db get()=File(ctx.noBackupFilesDir,"zrv-trip-history-v3.sqlite")
    private val archive get()=File(ctx.filesDir,"v3-legacy.zip")
    private val v3Csv get()=File(LogRecorder.folder(ctx),"OBD2Reader_2026-12-26_080000.csv")
    private val v3Text = "Time,Seconds,RPM,Age ms 0C,Source 0C,Source VOLT,Source FLOW\n2026-12-26 08:00:00.000,0,800,200,ECU:18DAF110:0C,ECU_UNIDENTIFIED:42,ESTIMATED:MAF\n"
    private val csv get()=File(LogRecorder.folder(ctx),"OBD2Reader_2026-12-26_070000.csv")

    private fun verifyIsolation() {
        assertEquals("com.moustafamagdi.zrvhealth.v3beta2",ctx.packageName)
        assertNotNull(ctx.packageManager.resolveContentProvider(ctx.packageName+".files",0))
        assertTrue(Updater.isPrivateBeta(ctx))
        assertFalse(ZrvTelemetry.networkAvailable)
        assertFalse(ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
    }
    private fun verifyData() {
        assertEquals(25.0,TripRepository.read(ctx).single().distanceKm,0.001)
        assertEquals(32.3,ZrvStore.fillUps(prefs).single().litres,0.0001)
        val item=ZrvStore.maintItems(prefs).first{it.id==Maintenance.ItemId.OIL}
        assertEquals(12345,item.intervalKm);assertEquals(7,item.intervalMonths)
        assertEquals(500L,item.lastDoneMs!!);assertEquals(32000.0,item.lastDoneOdoKm!!,0.001)
        val service=ZrvStore.maintHistory(prefs).single()
        assertEquals(500L,service.atMs);assertEquals(32000.0,service.odometerKm!!,0.001)
        assertEquals(90.0,service.costSar!!,0.001);assertEquals("baseline",service.note)
        assertEquals("Time,Seconds,RPM\n2026-12-26 07:00:00.000,0,800\n",csv.readText())
        assertEquals(1,LogRecorder.saved(ctx).count{it.name.startsWith("OBD2Reader_2026-12-26_070000")})
        assertTrue(db.isFile)
    }
    @Test fun importOldBackupAndRepeat() {
        verifyIsolation()
        assertFalse("No original SQLite may exist in the beta sandbox",db.exists())
        assertNull(prefs.getString(DriveScorer.PREF_TRIP_HISTORY,null))
        assertTrue(archive.isFile)
        val uri=Uri.fromFile(archive)
        val first=Backups.restore(ctx,Backups.read(ctx,uri))
        assertEquals(1,first.drivesAdded);assertEquals(0,first.drivesAlreadyThere)
        verifyData()
        val again=Backups.restore(ctx,Backups.read(ctx,uri))
        assertEquals(0,again.drivesAdded);assertEquals(1,again.drivesAlreadyThere)
        verifyData()
        // A representative V3 recorder row (synthetic, no user CSV), including provenance cells.
        v3Csv.writeText(v3Text)
        val mirror=File(ctx.filesDir,"v3-mirror.zip")
        Backups.write(ctx,Uri.fromFile(mirror),false,false)
        ZipFile(mirror).use { z ->
            assertNotNull(z.getEntry("settings.txt"))
            assertNotNull(z.getEntry("drives/"+csv.name))
            assertNotNull(z.getEntry("drives/"+v3Csv.name))
            assertFalse(z.entries().asSequence().any { it.name.contains(".sqlite") || it.name.contains("no_backup") })
        }
        assertTrue(v3Csv.delete())
        val third=Backups.restore(ctx,Backups.read(ctx,Uri.fromFile(mirror)))
        assertEquals(1,third.drivesAdded);assertEquals(1,third.drivesAlreadyThere)
        assertEquals(v3Text,v3Csv.readText())
        val fourth=Backups.restore(ctx,Backups.read(ctx,Uri.fromFile(mirror)))
        assertEquals(0,fourth.drivesAdded);assertEquals(2,fourth.drivesAlreadyThere)
        assertEquals(1,LogRecorder.saved(ctx).count{it.name.startsWith("OBD2Reader_2026-12-26_080000")})
        verifyData()
    }
    @Test fun verifyAfterRelaunch() {
        verifyIsolation()
        verifyData()
        assertEquals(v3Text,v3Csv.readText())
        assertEquals(1,LogRecorder.saved(ctx).count{it.name.startsWith("OBD2Reader_2026-12-26_080000")})
    }
}
