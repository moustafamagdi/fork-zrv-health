package com.obdreader.app.obd

/** Aggregate once per round. A round can include several ELM commands. */
class ReplyWindow {
    private data class Round(val ms: Long,val asked: Int,val answered: Int)
    private val rounds = ArrayDeque<Round>()
    @Synchronized fun reset() = rounds.clear()
    @Synchronized fun add(ms: Long, asked: Int, answered: Int) {
        if (asked<=0 || ms<0) return
        if (rounds.size==60) rounds.removeFirst()
        rounds.addLast(Round(ms,asked,answered.coerceIn(0,asked)))
    }
    data class Stats(val count:Int,val average:Double,val slow:Int,val percent:Double)
    @Synchronized fun stats(): Stats? {
        if (rounds.isEmpty()) return null
        return Stats(rounds.size, rounds.map { it.ms }.average(), rounds.count { it.ms>2000 },
            100.0*rounds.sumOf { it.answered }/rounds.sumOf { it.asked })
    }
}
