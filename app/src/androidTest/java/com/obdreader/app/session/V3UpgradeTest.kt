package com.obdreader.app.session

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.obdreader.app.obd.FillUp
import com.obdreader.app.obd.TripHistory
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** CI installs the exact pre-V3 debug APK and seeds old-format synthetic records before upgrading. */
@RunWith(AndroidJUnit4::class)
class V3UpgradeTest {
    @Test fun appUpgradePreservesAndRecoversActualTripHistory() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val prefs = AppPrefs.of(ctx)
        assertEquals("baseline", prefs.getString("v3_upgrade_fixture", null))
        val oldText = requireNotNull(prefs.getString(DriveScorer.PREF_TRIP_HISTORY, null))
        val fills = requireNotNull(prefs.getString(AppPrefs.ZRV_FILLUPS, null))
        assertEquals(32.3, FillUp.parse(fills).single().litres, 0.0001)
        val oldItem=ZrvStore.maintItems(prefs).first { it.id == com.obdreader.app.obd.Maintenance.ItemId.OIL }
        assertEquals(12345,oldItem.intervalKm)
        assertEquals(7,oldItem.intervalMonths)
        assertEquals(500L,oldItem.lastDoneMs!!)
        assertEquals(32000.0,oldItem.lastDoneOdoKm!!,0.001)
        val oldService=ZrvStore.maintHistory(prefs).single()
        assertEquals(oldItem.id,oldService.id)
        assertEquals(500L,oldService.atMs)
        assertEquals(32000.0,oldService.odometerKm!!,0.001)
        assertEquals(90.0,oldService.costSar!!,0.001)
        assertEquals("baseline",oldService.note)
        val original = TripRepository.read(ctx).single()
        assertEquals(25.0, original.distanceKm, 0.001)
        assertEquals(listOf(original), TripRepository.read(ctx))
        assertEquals(fills, prefs.getString(AppPrefs.ZRV_FILLUPS, null))

        val next = original.copy(distanceKm=30.0)
        assertTrue(TripRepository.add(ctx, next))
        assertTrue(TripRepository.add(ctx, next))
        assertEquals(2, TripRepository.read(ctx).size)
        val newText = requireNotNull(prefs.getString(DriveScorer.PREF_TRIP_HISTORY, null))

        // Simulate a process stopped after the SQLite transaction but before the mirror commit.
        val dbFile = File(ctx.noBackupFilesDir, "zrv-trip-history-v3.sqlite")
        assertTrue(dbFile.isFile)
        SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            db.execSQL("UPDATE history_state SET pending_from=? WHERE id=1", arrayOf(oldText))
        }
        assertTrue(prefs.edit().putString(DriveScorer.PREF_TRIP_HISTORY, oldText).commit())
        assertEquals(2, TripRepository.read(ctx).size)
        assertEquals(newText, prefs.getString(DriveScorer.PREF_TRIP_HISTORY, null))

        assertTrue(TripRepository.remove(ctx, next))
        assertEquals(listOf(original), TripRepository.read(ctx))
        assertEquals(fills, prefs.getString(AppPrefs.ZRV_FILLUPS, null))
        assertEquals(1, TripHistory.parse(prefs.getString(DriveScorer.PREF_TRIP_HISTORY,null)).size)
        // Actual user-input entry points: grouped receipt, price and odometer change,
        // then a maintenance record and its interval update in one preference transaction.
        val receipt=FillUp(3000L,32.82,32873.0,true,2.33,45.0,pairedKm=400.0,
            paidSar=76.47,litresSource="pump")
        assertTrue(ZrvStore.addFillUp(prefs,receipt))
        assertTrue(ZrvStore.addFillUp(prefs,receipt))
        assertEquals(2,ZrvStore.fillUps(prefs).size)
        assertEquals(32.3,ZrvStore.fillUps(prefs).first().litres,0.0001)
        assertEquals(76.47,ZrvStore.fillUps(prefs).last().paidSar!!,0.0001)
        assertEquals(32873.0,ZrvStore.odometer(prefs)!!.currentKm,0.0001)
        val item=oldItem.copy(lastDoneMs=4000L,lastDoneOdoKm=32873.0)
        val service=com.obdreader.app.obd.Maintenance.HistoryEntry(item.id,4000L,32873.0,120.0,"fixture")
        assertTrue(ZrvStore.saveMaintenance(prefs,item,service,false,null))
        assertTrue(ZrvStore.saveMaintenance(prefs,item,service,false,null))
        assertEquals(2,ZrvStore.maintHistory(prefs).size)
        assertTrue(ZrvStore.maintHistory(prefs).contains(oldService))
        assertEquals(item,ZrvStore.maintItems(prefs).first { it.id == item.id })
        assertTrue(prefs.edit().putString(AppPrefs.ZRV_MAINT_ITEMS,"id=OIL;km=12345;mo=7;at=500;odo=32000.0").commit())
        val archive = android.net.Uri.fromFile(File(ctx.cacheDir,"roundtrip.zip"))
        Backups.write(ctx,archive,false,false)
        repeat(2) {
            Backups.restore(ctx,Backups.read(ctx,archive))
            assertEquals(12345,ZrvStore.maintItems(prefs).first { it.id==com.obdreader.app.obd.Maintenance.ItemId.OIL }.intervalKm)
            assertEquals(1,TripRepository.read(ctx).size)
            assertEquals(2,ZrvStore.fillUps(prefs).size)
        }
        val owner = prefs.getString(com.obdreader.app.obd.CarProfiles.ACTIVE,null).orEmpty()
        val close=org.json.JSONObject().put("trip",next.encode()).put("owner",owner)
            .put("total","52.0").put("paired","450.0").put("good",false)
            .put("odo","base=32873.0;at=3000;added=30.0").toString()
        repeat(2) {
            assertTrue(prefs.edit().putString("v3_pending_close",close).commit())
            assertTrue(ZrvStore.recover(ctx))
            assertTrue(ZrvStore.recover(ctx))
            assertEquals(2,TripRepository.read(ctx).size)
            assertEquals(32903.0,ZrvStore.odometer(prefs)!!.currentKm,0.001)
            assertNull(ZrvStore.dashEstimate(prefs))
        }

    }
}
