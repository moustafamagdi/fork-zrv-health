package com.obdreader.app.obd

import java.util.Base64

/** A saved view contains only recording names and inclusive sample bounds.
 * Sharing a boundary sample assigns each measured interval to exactly one side. */
data class TripPlan(val pieces: List<Piece>) {
    data class Piece(val name: String, val first: Int = 0, val last: Int = Int.MAX_VALUE, val offset: Double = 0.0) {
        init {
            require(name.endsWith(".csv") && '/' !in name && '\\' !in name)
            require(first >= 0 && last > first && offset.isFinite() && offset >= 0)
        }
        val whole get() = first == 0 && last == Int.MAX_VALUE
    }
    init { require(pieces.isNotEmpty()) }
    val original get() = pieces.size == 1 && pieces.first().whole
    val names get() = pieces.map { it.name }.toSet()

    fun split(trip: TripReplay, at: Int): List<TripPlan> {
        val point = trip.frames[at]
        require(trip.frames.getOrNull(at-1)?.part == point.part && trip.frames.getOrNull(at+1)?.part == point.part)
        val index = point.part
        val part = pieces[index]
        val cut = point.sample
        require(cut > part.first && cut < part.last)
        return listOf(TripPlan(pieces.take(index) + part.copy(last = cut)),
            TripPlan(listOf(part.copy(first = cut, offset = point.localTime)) + pieces.drop(index+1)))
    }

    /** Serialize no GPS data, fuel totals, or copies of recordings. */
    fun encode() = pieces.joinToString(";") {
        Base64.getUrlEncoder().encodeToString(it.name.toByteArray()) + ":" + it.first + ":" + it.last + ":" + it.offset
    }

    data class Edge(val owner: String?, val firstMs: Long, val lastMs: Long,
                    val start: Pair<Double,Double>?, val end: Pair<Double,Double>?) {
        fun suggests(next: Edge, minutes: Int, metres: Int): Boolean {
            if (owner.isNullOrBlank() || owner != next.owner || end == null || next.start == null) return false
            val wait = next.firstMs - lastMs
            return wait >= 0 && wait < minutes * 60000L && Route.metres(end, next.start) < metres
        }
    }

    companion object {
        fun original(name: String) = TripPlan(listOf(Piece(name)))
        fun decode(value: String) = TripPlan(value.split(';').map {
            val fields = it.split(':')
            require(fields.size == 4)
            Piece(String(Base64.getUrlDecoder().decode(fields[0])), fields[1].toInt(), fields[2].toInt(), fields[3].toDouble())
        })

        /** Only one view of each interval may appear in the library. Missing files
         * invalidate their groups. Other recordings remain individually available. */
        fun library(files: Set<String>, saved: String): List<TripPlan> {
            val edited = saved.lineSequence().filter { it.isNotBlank() }.mapNotNull { line ->
                runCatching { decode(line) }.getOrNull()
            }.filter { files.containsAll(it.names) }.toMutableList()
            while (true) {
                val bad = edited.flatMap { it.pieces }.groupBy { it.name }.filterValues { parts ->
                    val ranges = parts.sortedBy { it.first }
                    ranges.first().first != 0 || ranges.last().last != Int.MAX_VALUE ||
                        ranges.zipWithNext().any { (a,b) -> a.last != b.first }
                }.keys
                if (bad.isEmpty()) break
                edited.removeAll { it.names.any(bad::contains) }
            }
            val used = edited.flatMap { it.names }.toSet()
            return edited + (files - used).map(::original)
        }

        fun merge(selected: List<TripPlan>, times: Map<String,Long>): TripPlan {
            require(selected.size >= 2 && selected.distinct().size == selected.size)
            val parts = selected.flatMap { it.pieces }.sortedWith(compareBy({ times.getValue(it.name) }, { it.first }))
            val out = mutableListOf<Piece>()
            for (p in parts) {
                val prev = out.lastOrNull()
                if (prev?.name == p.name) {
                    require(prev.last <= p.first)
                    if (prev.last == p.first) {
                        out[out.lastIndex] = prev.copy(last = p.last)
                        continue
                    }
                }
                out.add(p)
            }
            return TripPlan(out)
        }
    }
}
