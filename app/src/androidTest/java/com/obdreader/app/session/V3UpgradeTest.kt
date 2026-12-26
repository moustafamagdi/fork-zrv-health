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
    }
}
