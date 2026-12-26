package com.obdreader.app.obd

/** Strict ISO-TP response assembly for an ATH1 CAN retry. Never splice frames across ECU IDs. */
object CanLiveReply {
    data class Reading(val ecu: String, val payload: IntArray)
    private data class Pending(val expected: Int, val bytes: MutableList<Int>, var next: Int)
    fun parse(lines: List<String>, addressLength: Int): List<Reading> {
        require(addressLength == 3 || addressLength == 8)
        val output = mutableListOf<Reading>()
        val pending = mutableMapOf<String, Pending>()
        // An address with malformed or reordered frames cannot contribute to this retry.
        val invalid = mutableSetOf<String>()
        for (line in lines) {
            val hex = line.uppercase(java.util.Locale.US).filterNot { it.isWhitespace() }
            if (hex.length < addressLength + 4 || (hex.length-addressLength) % 2 != 0 ||
                hex.any { it !in '0'..'9' && it !in 'A'..'F' }) continue
            val ecu = hex.substring(0,addressLength)
            if (ecu.toLong(16) > (if (addressLength == 3) 0x7FF else 0x1FFFFFFF)) continue
            if (ecu in invalid) continue
            val b = ElmParser.toBytes(hex.substring(addressLength))
            when (b[0] shr 4) {
                0 -> {
                    val n = b[0] and 15
                    if (pending.containsKey(ecu) || n !in 1..7 || b.size-1 < n) { invalid += ecu; continue }
                    output += Reading(ecu, b.copyOfRange(1, 1+n))
                }
                1 -> {
                    val n = (b[0] and 15) * 256 + b[1]
                    if (pending.containsKey(ecu) || n <= 7 || b.size < 3 || b.size-2 >= n) { invalid += ecu; continue }
                    pending[ecu] = Pending(n,b.drop(2).toMutableList(),1)
                }
                2 -> {
                    val message = pending[ecu]
                    if (message == null || b[0] and 15 != message.next) { invalid += ecu; continue }
                    message.bytes.addAll(b.drop(1)); message.next = (message.next+1) % 16
                    if (message.bytes.size >= message.expected) {
                        output += Reading(ecu, message.bytes.take(message.expected).toIntArray())
                        pending.remove(ecu)
                    }
                }
                else -> Unit // flow-control frames are not measurements.
            }
        }
        return output.filter { it.ecu !in invalid && it.ecu !in pending }
    }

    /** Only a verified standard engine response can resolve contradictory module values. */
    fun enginePid(lines: List<String>, addressLength: Int, pid: Int, bytes: Int): Reading? {
        val engine = if (addressLength == 3) "7E8" else "18DAF110"
        val matches = parse(lines,addressLength).filter {
            it.ecu == engine && it.payload.size == bytes + 2 &&
                it.payload[0] == 0x41 && it.payload[1] == pid
        }.map { Reading(it.ecu, it.payload.copyOfRange(2,it.payload.size)) }
            .distinctBy { it.payload.toList() }
        return matches.singleOrNull()
    }
}
