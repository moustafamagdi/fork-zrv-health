package com.obdreader.app.obd

/** Per-connection wall-clock deadlines on the monotonic clock. A slow round counts as time,
 * not as one fifth of a fixed number of cycles. Core driving PIDs are never displaced.
 * Reserve at most two due safety/temperature requests per round and remove them from all
 * other selection paths. No catch-up bursts; silent readings get bounded, spaced probes. */
class LivePollPlan(
    private val base: List<Pid>,
    extras: List<Pid>,
    standIns: Map<String, String>,
) {
    private val core = setOf("0D","0C","10","66")
    private val periods = linkedMapOf("42" to 5000L, "05" to 5000L, "0F" to 6000L, "5C" to 10000L, "2F" to 15000L)
    private val all = (base + extras).distinctBy { it.hex }
    private val reserved = periods.mapNotNull { (slot, period) ->
        val pid = all.firstOrNull { it.hex == slot } ?: all.firstOrNull { standIns[it.hex] == slot }
        pid?.let { it.hex to period }
    }.toMap()
    private val ordinaryBase = base.filter { it.hex !in reserved }
    private val ordinaryExtras = extras.filter { it.hex !in reserved && ordinaryBase.none { b -> b.hex == it.hex } }
    private val dueAt = mutableMapOf<String,Long>()
    private val misses = mutableMapOf<String,Int>()
    private var nextExtra = 0

    fun wanted(now: Long, cycle: Int, focused: Set<String>, multi: Boolean): List<Pid> {
        val due = all.filter { it.hex in reserved && now >= (dueAt[it.hex] ?: Long.MIN_VALUE) }
            .sortedWith(compareBy<Pid> { dueAt[it.hex] ?: Long.MIN_VALUE }.thenBy { reserved.keys.indexOf(it.hex) })
            .take(2)
        val extraTurn = if (focused.isNotEmpty()) cycle % 10 == 0 else cycle % 5 == 0
        val candidates = ordinaryExtras.filter { it.hex !in focused }
        // Use multi-PID rotating slots first while retaining one slow-turn extra to avoid starvation.
        val n = if (extraTurn) minOf((if (multi) ElmClient.MAX_MULTI_PIDS else 1).minus(due.size).coerceAtLeast(1), candidates.size) else 0
        val rotating = (0 until n).map { candidates[(nextExtra + it) % candidates.size] }
        if (candidates.isNotEmpty()) nextExtra = (nextExtra + n) % candidates.size
        val ordinary = ordinaryBase.filter {
            it.hex !in core && if (focused.isNotEmpty()) it.hex in focused || cycle % 10 == 0 else it.fast || cycle % 5 == 0
        }
        return (base.filter { it.hex in core }.sortedBy { if(it.hex=="0C" || it.hex=="0D") 0 else 1 } + due + ordinary +
            ordinaryExtras.filter { it.hex in focused } + rotating).distinctBy { it.hex }
    }

    fun completed(wanted: List<Pid>, received: Map<String,Long>, finished: Long) {
        for (p in wanted) {
            val period = reserved[p.hex] ?: continue
            val sample = received[p.hex]
            if (sample != null) {
                misses.remove(p.hex)
                dueAt[p.hex] = sample + period
            } else {
                val n = (misses[p.hex] ?: 0) + 1
                misses[p.hex] = n
                dueAt[p.hex] = finished + if (n >= 2) 30_000L else period
            }
        }
    }
}

/** One policy for value, source and age. Temperature and voltage have deliberately slower
 * cadence than motion, and all use the same timestamp for every displayed/logged field. */
object SampleFreshness {
    fun maxAge(key: String): Long = when (key) {
        "05","67","0F","68","5C","2F","42","VOLT","CVT" -> 15_000L
        else -> DriveClock.MAX_MS
    }

    data class Reading(val value: Double, val sampledAt: Long, val source: String) {
        fun age(now:Long) = now-sampledAt
    }
    fun reading(key:String,value:Double?,sampledAt:Long?,source:String?,now:Long): Reading? =
        if (value != null && value.isFinite() && sampledAt != null && !source.isNullOrBlank()
            && now-sampledAt in 0L..maxAge(key)) Reading(value,sampledAt,source) else null

    fun running(rpm:Double?):Boolean = rpm != null && rpm.isFinite() && rpm > 400.0

    /** When ECU module voltage is supported, a missing/stale ECU reply is unknown, not ATRV. */
    fun voltage(module:Reading?,adapter:Reading?,moduleSupported:Boolean):Reading? =
        module?.takeIf { it.value in 8.0..16.0 } ?: adapter?.takeIf {
            !moduleSupported && it.source == "ADAPTER:ATRV" && it.value in 8.0..15.5
        }
}
