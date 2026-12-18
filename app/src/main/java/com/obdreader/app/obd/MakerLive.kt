package com.obdreader.app.obd

/**
 * Maker readings that can also be graphed or put in a Dashboard readout, not just seen under
 * Diagnostics → Enhanced diagnostics. They're offered only when the chosen car is one their
 * [EnhancedReadings] are tied to, and read only while they're on screen (graphed, or in a
 * readout), every [EVERY_MS]: each one means pointing the adapter at another module and back,
 * which would slow every other reading down if it were asked every turn.
 */
object MakerLive {

    /**
     * One live maker reading: [key] is how the app keeps it (graphs, readouts), [enhancedId] the
     * [EnhancedReadings] id whose numbers are tried, best known first; the first the car answers is kept.
     */
    data class Live(
        val key: String,
        val enhancedId: String,
        val label: String,
        val unit: String,
        val decimals: Int,
        val min: Double,
        val max: Double,
    )

    /**
     * Subaru's transmission fluid temperature (the CVT's on most), from the transmission computer.
     * Called Gearbox temp, not CVT, since it's offered on every Subaru, manuals included (they say
     * N/A), and "Transmission temp" didn't fit a readout on a 360dp-wide phone.
     */
    const val SUBARU_TRANS_TEMP = "SCVT"

    val ALL: List<Live> = listOf(
        Live(SUBARU_TRANS_TEMP, "subaru.trans_temp", "Gearbox temp", "°C", 0, 0.0, 140.0),
    )

    val KEYS: Set<String> = ALL.map { it.key }.toSet()

    /** How often a live maker reading on screen is asked for. Fluid temperature changes slowly. */
    const val EVERY_MS = 2_000L

    /** A probe that finds none of a reading's numbers answering is tried this many times before it says N/A. */
    const val PROBES = 2

    fun byKey(key: String): Live? = ALL.firstOrNull { it.key == key }

    /**
     * The live maker readings this car can be offered, each with the [EnhancedReadings] to try for
     * it (every number it's been found under, in order): none unless the car is one they're tied to.
     */
    fun forCar(make: String?, model: String?, year: Int?): List<Pair<Live, List<EnhancedReadings.Reading>>> {
        val enhanced = EnhancedReadings.forCar(make, model, year)
        return ALL.mapNotNull { l -> enhanced.filter { it.id == l.enhancedId }.takeIf { it.isNotEmpty() }?.let { l to it } }
    }
}
