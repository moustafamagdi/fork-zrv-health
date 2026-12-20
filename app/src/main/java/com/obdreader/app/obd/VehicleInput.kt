package com.obdreader.app.obd

object VehicleInput {
    fun parse(raw: String): Double? {
        val value = raw.trim().map { c ->
            when (c) {
                '.', ',', '٫' -> '.'
                else -> c.digitToIntOrNull()?.digitToChar() ?: return null
            }
        }.joinToString("")
        if (!Regex("[0-9]{1,9}([.][0-9]{1,6})?").matches(value)) return null
        // A comma before three digits could be a thousands separator.
        if (',' in raw && value.substringAfter('.').length == 3) return null
        return value.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    fun needsReview(litres: Double?, km: Double?, previous: Double?) =
        (litres != null && litres > FuelLevel.TANK_LITRES) ||
            (km != null && previous != null && km < previous)
}
