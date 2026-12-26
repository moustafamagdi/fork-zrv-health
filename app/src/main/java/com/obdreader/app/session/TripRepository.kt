package com.obdreader.app.session

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import com.obdreader.app.obd.HistoryMirror
import com.obdreader.app.obd.TripHistory
import com.obdreader.app.obd.TripSummary
import java.io.File

/**
 * Local, transactional trip-history storage. Legacy preferences remain an exact compatibility
 * mirror for old exports and for the existing fuel/maintenance calculations. A pending mirror is
 * journaled in SQLite before writing preferences; process death can resume it idempotently.
 * Unknown/undecodable legacy lines are retained verbatim in the SQLite snapshot. Raw CSV files
 * and existing ownership, consent and fuel records are untouched.
 */
object TripRepository {
    private const val FILE = "zrv-trip-history-v3.sqlite"
    private const val DEMO = "demo_trip_history_saved"
    private const val KEY = DriveScorer.PREF_TRIP_HISTORY
    private var cachedText: String? = null
    private var cached: List<TripSummary>? = null

    private data class Snapshot(val text: String, val pendingFrom: String?)

    private fun <T> use(context: Context, block: (SQLiteDatabase) -> T): T {
        val path = File(context.noBackupFilesDir, FILE)
        return SQLiteDatabase.openOrCreateDatabase(path, null).use { db ->
            db.execSQL("CREATE TABLE IF NOT EXISTS history_state (id INTEGER PRIMARY KEY CHECK(id=1), text TEXT NOT NULL, pending_from TEXT)")
            db.execSQL("CREATE TABLE IF NOT EXISTS trip_records (ordinal INTEGER PRIMARY KEY, started_at INTEGER, vehicle_id TEXT, payload TEXT NOT NULL)")
            block(db)
        }
    }

    private fun state(db: SQLiteDatabase): Snapshot? =
        db.rawQuery("SELECT text,pending_from FROM history_state WHERE id=1", null).use { c ->
            if (c.moveToFirst()) Snapshot(c.getString(0), if (c.isNull(1)) null else c.getString(1)) else null
        }

    private fun snapshot(db: SQLiteDatabase, text: String, pendingFrom: String?) {
        db.beginTransaction()
        try {
            db.delete("trip_records", null, null)
            text.lines().filter { it.isNotEmpty() }.forEachIndexed { n, raw ->
                val parsed = TripSummary.decode(raw)
                db.insertOrThrow("trip_records", null, ContentValues().apply {
                    put("ordinal", n)
                    put("payload", raw)
                    parsed?.let { put("started_at", it.startedAt); put("vehicle_id", it.carId) }
                })
            }
            db.insertWithOnConflict("history_state", null, ContentValues().apply {
                put("id", 1)
                put("text", text)
                put("pending_from", pendingFrom)
            }, SQLiteDatabase.CONFLICT_REPLACE).also { check(it >= 0) }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    private fun finishMirror(db: SQLiteDatabase, prefs: SharedPreferences, text: String) {
        if (!prefs.edit().putString(KEY, text).commit()) throw java.io.IOException("Trip history mirror failed")
        db.execSQL("UPDATE history_state SET pending_from=NULL WHERE id=1")
    }

    private fun synchronizedText(db: SQLiteDatabase, prefs: SharedPreferences): String {
        if (state(db) == null && !prefs.contains(KEY)) {
            TripSummary.decode(prefs.getString(DriveScorer.PREF_LAST_TRIP, null))?.let { last ->
                snapshot(db, last.encode(), "")
                finishMirror(db, prefs, last.encode())
            }
        }
        val legacy = prefs.getString(KEY, null).orEmpty()
        val saved = state(db)
        return when (HistoryMirror.action(legacy, saved?.text, saved?.pendingFrom)) {
            HistoryMirror.Action.IMPORT_LEGACY -> { snapshot(db, legacy, null); legacy }
            HistoryMirror.Action.CURRENT -> requireNotNull(saved).text
            HistoryMirror.Action.FINISH_MIRROR -> requireNotNull(saved).text.also { finishMirror(db, prefs, it) }
            HistoryMirror.Action.CONFLICT -> throw java.io.IOException("Both trip-history copies changed; refusing overwrite")
        }
    }

    @Synchronized fun read(context: Context): List<TripSummary> {
        val p = AppPrefs.of(context)
        if (p.contains(DEMO)) return TripHistory.parse(p.getString(KEY, null))
        val legacy = p.getString(KEY, null)
        if (cachedText == legacy) cached?.let { return it }
        return try {
            use(context) { db ->
                val text = synchronizedText(db, p)
                TripHistory.parse(text).also { cachedText = text; cached = it }
            }
        } catch (e: Exception) {
            android.util.Log.w("ZrvTripStore", "History unavailable; retaining legacy history", e)
            TripHistory.parse(p.getString(KEY, null))
        }
    }

    private fun change(context: Context, transform: (String) -> String): Boolean {
        val prefs = AppPrefs.of(context)
        cached = null
        return try {
            if (prefs.contains(DEMO)) return prefs.edit().putString(KEY, transform(prefs.getString(KEY, null).orEmpty())).commit()
            use(context) { db ->
                val before = synchronizedText(db, prefs)
                val after = transform(before)
                if (after != before) {
                    snapshot(db, after, before)
                    finishMirror(db, prefs, after)
                }
            }
            true
        } catch (e: Exception) {
            android.util.Log.w("ZrvTripStore", "History write stopped; previous data retained", e)
            false
        }
    }

    // Preserve unknown lines and distinguish two actual records with identical wall-clock starts.
    @Synchronized fun add(context: Context, trip: TripSummary): Boolean = change(context) { before ->
        if (before.lines().contains(trip.encode())) before else listOf(trip.encode(), before)
            .filter { it.isNotEmpty() }.joinToString("\n")
    }

    @Synchronized fun remove(context: Context, trip: TripSummary): Boolean = change(context) { before ->
        before.lines().filter { TripSummary.decode(it) != trip }.joinToString("\n")
    }

    /** Restore updates the old format by design; its complete snapshot is imported on next access. */
    @Synchronized fun synchronize(context: Context): Boolean = try {
        cached = null
        use(context) { db -> synchronizedText(db, AppPrefs.of(context)) }
        true
    } catch (_: Exception) { false }
}
