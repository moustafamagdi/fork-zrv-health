package com.obdreader.app

import com.obdreader.app.obd.*
import com.obdreader.app.session.*
import java.io.File
import java.io.RandomAccessFile

/** Private, non-destructive edits. Never add derived files to the drive history. */
internal class TripLibrary(private val a: MainActivity) {
    val prefs = a.getSharedPreferences("trip_edits", 0)
    val minutes get() = prefs.getInt("minutes", 30)
    val metres get() = prefs.getInt("metres", 500)
    private val saved get() = prefs.getString("plans", "").orEmpty()
    private val history get() = TripHistory.parse(a.prefs.getString(DriveScorer.PREF_TRIP_HISTORY, null))
    fun files() = LogRecorder.saved(a).associateBy { it.name }
    fun start(file: File) = a.fileStart(file) ?: file.lastModified()
    fun plans(files: Map<String,File>) = TripPlan.library(files.keys, saved)
        .sortedWith(compareByDescending<TripPlan> { start(files.getValue(it.pieces.first().name)) }
            .thenByDescending { it.pieces.first().first })

    fun change(before: List<TripPlan>, after: List<TripPlan>): Boolean {
        val files = files()
        val current = plans(files)
        if (!current.containsAll(before) || before.any { LogRecorder.active.value?.file?.name in it.names }) return false
        val next = (current - before.toSet() + after).filterNot { it.original }.joinToString("\n") { it.encode() }
        prefs.edit().putString("undo", saved).putString("plans", next).apply()
        return true
    }

    fun undo() {
        prefs.edit().putString("plans", prefs.getString("undo", "")).remove("undo").apply()
    }

    fun read(plan: TripPlan): TripReplay {
        val sources = files().filterKeys { it in plan.names }
        require(LogRecorder.active.value?.file?.name !in plan.names)
        return TripReplay.compose(plan, sources.mapValues { start(it.value) }) { name ->
            sources.getValue(name).useLines { requireNotNull(TripReplay.read(it)) }
        }
    }

    // Only sample the two ends of each file when checking nearby drives.
    fun edge(file: File): TripPlan.Edge? {
        if (file == LogRecorder.active.value?.file) return null
        val time = a.fileStart(file) ?: return null
        val rows = RandomAccessFile(file, "r").use { input ->
            val header = input.readLine() ?: return null
            val first = input.readLine() ?: return null
            if (input.length() > 16384) {
                input.seek(input.length()-16384)
                input.readLine()
            }
            TripReplay.read(sequenceOf(header, first) + generateSequence { input.readLine() })
        } ?: return null
        val first = time + (rows.start * 1000).toLong()
        val last = time + (rows.frames.last().time * 1000).toLong()
        val owner = prefs.getString("car:" + file.name, null) ?: history.filter {
            it.startedAt <= last && it.endedAt >= first
        }.map { it.carId }.distinct().singleOrNull()
        return TripPlan.Edge(owner,first,last,rows.frames.firstOrNull { it.fix!=null }?.fix,rows.frames.lastOrNull { it.fix!=null }?.fix)
    }
}
