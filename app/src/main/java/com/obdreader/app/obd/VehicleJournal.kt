package com.obdreader.app.obd

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlin.math.abs

object VehicleJournal {
    data class Stats(val samples: Int, val medianError: Double?, val cost100: Double?)
    fun stats(rows: List<FillUp>): Stats {
        val sorted = rows.sortedBy { it.atMs }
        val errors = FuelPrediction.history(sorted).map { abs(it.actual - it.predicted) }.sorted()
        val mid = errors.size / 2
        val median = if (errors.isEmpty()) null else (errors[mid] + errors[(errors.size - 1) / 2]) / 2
        val full = sorted.indices.filter { sorted[it].fullTank }.takeLast(2)
        var cost: Double? = null
        if (full.size == 2) {
            val start = sorted[full.first()].odometerKm
            val end = sorted[full.last()].odometerKm
            val charges = sorted.subList(full.first() + 1, full.last() + 1)
            if (start != null && end != null && end > start && charges.all { it.pricePerLitre != null })
                cost = charges.sumOf { it.litres * requireNotNull(it.pricePerLitre) } * 100 / (end - start)
        }
        return Stats(errors.size, median, cost)
    }

    data class Recording(val seconds: Double, val gaps: Int)
    fun recording(lines: Sequence<String>): Recording {
        var last = 0.0
        var seconds = 0.0
        var gaps = 0
        for (line in lines) {
            val elapsed = line.substringAfter(',', "").substringBefore(',').toDoubleOrNull() ?: continue
            if (!elapsed.isFinite() || elapsed <= last) continue
            if (elapsed - last > 2.0) gaps++ else seconds += elapsed - last
            last = elapsed
        }
        return Recording(seconds, gaps)
    }

    fun removeRoute(file: File) {
        val modified = file.lastModified()
        val tmp = File.createTempFile("private", ".tmp", file.parentFile)
        try {
            file.inputStream().use { src -> tmp.outputStream().use { BackupFile.copyDrive(src, it, false) } }
            check(tmp.length() > 0 && tmp.setLastModified(modified))
            val outline = File(file.parentFile, RouteOutline.nameFor(file.name))
            check(!outline.exists() || outline.delete())
            Files.move(tmp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    fun coverage(stored: List<String>, pending: List<String>, permanent: List<String>?): String = when {
        stored.isNotEmpty() || pending.isNotEmpty() || !permanent.isNullOrEmpty() -> "reported"
        permanent == null -> "partial"
        else -> "none"
    }
}
