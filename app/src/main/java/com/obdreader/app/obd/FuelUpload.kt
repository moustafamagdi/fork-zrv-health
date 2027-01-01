package com.obdreader.app.obd

import java.security.MessageDigest

/** Explicit owner-paired upload. Only typed receipt/coverage data; never a raw preference or receipt image. */
object FuelUpload {
    data class Record(val id: String, val revision: Int, val body: String, val digest: String)
    /** An ACK refers to exact content, not current cloud availability; it survives a pause. */
    fun status(record: Record, marker: String?): String? {
        val saved = marker ?: return null
        val state = saved.substringBefore('|')
        return state.takeIf { it in setOf("sent","held") && saved.substringAfter('|')==record.digest }
    }
    private fun sha(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    fun record(fill: FillUp, revision: Int, now: Long): Record? {
        if (fill.atMs !in 1382400000000L..(now + 86400000L) ||
            !fill.litres.isFinite() || fill.litres <= 0.0 || fill.litres >= 200.0 ||
            revision !in 0..1000) return null
        val id = sha("fuel-receipt-v1/" + fill.atMs)
        val fields = linkedMapOf<String, String>()
        fields["id"] = "\"$id\""
        fields["revision"] = revision.toString()
        fields["at_ms"] = fill.atMs.toString()
        fields["litres"] = fill.litres.toString()
        fields["full"] = fill.fullTank.toString()
        fun number(key: String, value: Double?, min: Double, max: Double) {
            value?.takeIf { it.isFinite() && it in min..max }?.let { fields[key] = it.toString() }
        }
        number("odometer_km",fill.odometerKm,0.0,9999999.0)
        number("price_sar_l",fill.pricePerLitre,0.01,9999.0)
        number("paid_sar",fill.paidSar,0.01,99999.0)
        number("estimated_total_l",fill.estTotalRaw,0.0,1e8)
        number("predicted_l",fill.predictedLitres,0.0,200.0)
        number("paired_km",fill.pairedKm,0.0,1e8)
        fill.coverageEpoch?.takeIf { it.matches(Regex("[a-f0-9-]{36}")) }?.let {
            fields["coverage"] = "\""+sha("fuel-coverage-v1/$it")+"\""
        }
        fill.litresSource?.takeIf { it in setOf("pump","amount") }?.let { fields["source"] = "\"$it\"" }
        val body = fields.entries.joinToString(",", "{", "}") { (k,v) -> "\"$k\":$v" }
        return Record(id,revision,body,sha(body))
    }
    fun records(fills: List<FillUp>, revisions: List<FillUp>, now: Long): List<Record> {
        val counts = revisions.groupingBy { it.atMs }.eachCount()
        // Ambiguous duplicated timestamps are not silently merged or uploaded.
        return fills.groupBy { it.atMs }.values.mapNotNull { group ->
            group.singleOrNull()?.let { record(it,counts[it.atMs] ?: 0,now) }
        }
    }
}
