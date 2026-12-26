package com.obdreader.app.obd

import java.util.Locale

/**
 * Pure parsing helpers for ELM327 responses. Assumes the adapter has been
 * configured with ATE0 (no echo), ATS0 (no spaces) and ATH0 (no headers),
 * but tolerates spaces and echo in case a clone ignores those settings.
 */
object ElmParser {

    private val ERRORS = listOf(
        "NO DATA", "UNABLE TO CONNECT", "CAN ERROR", "BUS ERROR", "BUS BUSY",
        "DATA ERROR", "STOPPED", "BUFFER FULL", "FB ERROR", "LV RESET", "ACT ALERT", "ERROR",
    )

    /** "0:" .. "F:" prefixes on ISO-TP multi-frame lines. */
    private val FRAME = Regex("^[0-9A-Fa-f]:")

    fun cleanLines(raw: String, command: String): List<String> {
        val cmd = command.replace(" ", "").uppercase(Locale.US)
        return raw.replace(">", "")
            .split('\r', '\n')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.replace(" ", "").uppercase(Locale.US) == cmd }
            .filterNot {
                val u = it.uppercase(Locale.US)
                u.startsWith("SEARCHING") || u.startsWith("BUS INIT")
            }
    }

    fun errorIn(lines: List<String>): String? = lines.firstOrNull { line ->
        val u = line.trim().uppercase(Locale.US)
        u == "?" || ERRORS.any { u.contains(it) }
    }

    private fun hexOnly(line: String): String? {
        var s = line.replace(" ", "").uppercase(Locale.US)
        if (FRAME.containsMatchIn(s)) s = s.substring(2)
        return if (s.isNotEmpty() && s.all { it in '0'..'9' || it in 'A'..'F' }) s else null
    }

    /**
     * Groups response lines into payloads. A CAN multi-frame reply becomes one
     * joined payload; otherwise each line (e.g. one per ECU) is its own payload.
     */
    private fun payloads(lines: List<String>, hondaCvt: Boolean = false): List<String> {
        // ATH0 reports numbered CAN frames without ECU IDs. Never concatenate two modules,
        // or accept a missing/reordered continuation as if it belonged to a valid answer.
        val out = mutableListOf<String>()
        var declared: Int? = null
        var frames: StringBuilder? = null
        var next = 0
        var valid = false
        fun finish() {
            val payload = frames?.toString()
            val expected = declared?.times(2)
            if (valid && payload != null && payload.length % 2 == 0 &&
                (expected == null || expected <= payload.length)) {
                // Honda ZR-V 222301 is a documented adapter quirk: its captured 01B
                // length is followed by exactly 34 bytes across five ordered frames.
                // Existing temperature offset r29 can only be decoded from that mode-22
                // response. Never apply this exception to ordinary mode-01 live PIDs.
                val knownCvt = hondaCvt && declared == 0x1B && next == 5 &&
                    payload.length == 68 && payload.startsWith("622301")
                out += if (expected == null || knownCvt) payload else payload.take(expected)
            }
            frames = null; next = 0; valid = false; declared = null
        }
        for (line in lines) {
            val compact = line.replace(" ", "").uppercase(Locale.US)
            if (FRAME.containsMatchIn(compact)) {
                val index = compact[0].digitToInt(16)
                val hex = hexOnly(compact)
                if (index == 0) {
                    if (frames != null) finish()
                    frames = StringBuilder()
                    valid = true
                    next = 0
                }
                if (frames == null || index != next || hex == null || hex.length % 2 != 0) {
                    valid = false
                    continue
                }
                frames?.append(hex)
                next = (next + 1) % 16
            } else {
                if (frames != null) finish()
                val hex = hexOnly(compact) ?: continue
                // ELM's three-digit declared byte count precedes a numbered multi-frame answer.
                if (hex.length == 3) { declared = hex.toInt(16); continue }
                declared = null
                if (hex.length % 2 == 0 && hex.length >= 2) out += hex
            }
        }
        if (frames != null) finish()
        return out
    }

    /**
     * A live request with "how many answers to expect" added (Faster live data: "010C1",
     * "010C0DA62"), without that last digit; any other command as it is. Live requests are "01"
     * and whole bytes, so only the count makes one an odd length. Takes a compact, upper-case command.
     */
    fun withoutAnswerCount(cmd: String): String =
        if (cmd.startsWith("01") && cmd.length >= 5 && cmd.length % 2 == 1 && cmd.all { it in '0'..'9' || it in 'A'..'F' }) cmd.dropLast(1) else cmd

    /**
     * How many CAN frames a reply came in (headers off): each "N:" line of a multi-frame answer is
     * one, and so is each single-frame answer line. The length line before a multi-frame answer
     * ("00E") and messages such as NO DATA aren't frames.
     */
    fun frameCount(lines: List<String>): Int = lines.count { line ->
        val compact = line.replace(" ", "")
        FRAME.containsMatchIn(compact) || (hexOnly(compact)?.let { it.length % 2 == 0 } ?: false)
    }

    private fun dataAfter(payload: String, header: String): String? =
        if (payload.startsWith(header) && payload.length % 2 == 0) payload.substring(header.length) else null

    fun toBytes(hex: String): IntArray =
        hex.chunked(2).filter { it.length == 2 }.map { it.toInt(16) }.toIntArray()

    /** Returns the data bytes following [header] (e.g. "410C"), or null if absent. */
    /** Like [extractData], but every module's answer, for requests several modules reply to (such as 0100). */
    fun extractAll(lines: List<String>, header: String): List<IntArray> =
        payloads(lines).mapNotNull { p -> dataAfter(p, header)?.let { toBytes(it) } }

    fun extractData(lines: List<String>, header: String): IntArray? {
        for (p in payloads(lines, hondaCvt = header == "622301")) {
            dataAfter(p, header)?.let { return toBytes(it) }
        }
        return null
    }

    /** A headerless live reply has no reliable ECU identity. Conflicting answers are unavailable,
     * not whichever ECU happened to reply first. Identical replies may be used. */
    fun extractLive(lines: List<String>, header: String, length: Int): IntArray? {
        if (errorIn(lines) != null) return null
        return liveCandidates(lines, header, length).singleOrNull()
    }

    fun liveCandidates(lines: List<String>, header: String, length: Int): List<IntArray> =
        if (errorIn(lines) != null) emptyList() else extractAll(lines, header).filter { it.size == length }
            .distinctBy { it.toList() }

    /**
     * Parses a reply to a multi-PID request such as "010C0D11" (CAN cars answer up to six PIDs
     * in one message). [lengths] gives each PID's data length in bytes, so the reply can be split
     * into "PID, data" pairs. Returns the data bytes for every PID found.
     */
    fun parseMultiPid(lines: List<String>, lengths: Map<Int, Int>): Map<Int, IntArray> {
        if (errorIn(lines) != null) return emptyMap()
        val candidates = mutableMapOf<Int, MutableList<IntArray>>()
        for (p in payloads(lines)) {
            val bytes = toBytes(dataAfter(p, "41") ?: continue)
            var i = 0
            val decoded = mutableMapOf<Int, IntArray>()
            var valid = true
            while (i < bytes.size) {
                val pid = bytes[i]
                val len = lengths[pid]
                if (len == null || i + 1 + len > bytes.size || pid in decoded) {
                    valid = false; break
                }
                decoded[pid] = bytes.copyOfRange(i + 1, i + 1 + len)
                i += 1 + len
            }
            if (valid) decoded.forEach { (pid, value) ->
                candidates.getOrPut(pid) { mutableListOf() }.add(value)
            }
        }
        val result = candidates.mapNotNull { (pid, replies) ->
            replies.distinctBy { it.toList() }.singleOrNull()?.let { pid to it }
        }.toMap()
        return result
    }

    /** Decodes a PID-support bitmask (reply to 0100 / 0120 / 0140...). */
    fun supportedFromBitmask(bytes: IntArray, base: Int): Set<Int> {
        val result = mutableSetOf<Int>()
        for (i in 0 until 32) {
            if (i / 8 >= bytes.size) break
            val bit = (bytes[i / 8] shr (7 - i % 8)) and 1
            if (bit == 1) result += base + i + 1
        }
        return result
    }

    /**
     * Parses a mode 03 / 07 / 0A reply. [header] is "43", "47" or "4A".
     * On CAN the first data byte is the number of codes.
     */
    fun parseDtcs(lines: List<String>, header: String, isCan: Boolean): List<String> {
        val codes = LinkedHashSet<String>()
        for (p in payloads(lines)) {
            // The service echo must start the payload; a 43/47/4A buried in other data is not codes.
            if (!p.startsWith(header)) continue
            var data = p.substring(header.length)
            var limit = Int.MAX_VALUE
            if (isCan && data.length >= 2) {
                limit = data.substring(0, 2).toInt(16)
                if (limit > 40) continue // implausible count: a misread reply, not codes
                data = data.substring(2)
            }
            data.chunked(4)
                .filter { it.length == 4 }
                .take(limit)
                .filter { it != "0000" }
                .forEach { codes += decodeDtc(it) }
        }
        return codes.toList()
    }

    fun decodeDtc(hex: String): String {
        val v = hex.toInt(16)
        val letter = "PCBU"[(v shr 14) and 0x3]
        val digit = (v shr 12) and 0x3
        val rest = String.format(Locale.US, "%03X", v and 0xFFF)
        return "$letter$digit$rest"
    }

    /** Parses a mode 09 PID 02 reply into a 17-character VIN. */
    fun parseVin(lines: List<String>): String? {
        val candidates = vinMessages(lines).map { vinChars(it) }.filter { it.isNotEmpty() }
        // Prefer a full VIN that passes its check digit, then any full VIN, then whatever came back.
        return candidates.firstOrNull { it.length == 17 && VinDecoder.isValid(it) }
            ?: candidates.firstOrNull { it.length == 17 }
            ?: candidates.maxByOrNull { it.length }
    }

    /**
     * Calibration IDs (service 09 PID 04): the engine computer's software versions, up to 16
     * characters each, one or more per module. Empty when the car doesn't report them.
     */
    fun parseCalibrationIds(lines: List<String>): List<String> =
        vinMessages(lines, "4904").flatMap { bytes ->
            bytes.toList().chunked(16).map { chunk -> chunk.map { Char(it) }.filter { it.code in 0x21..0x7E }.joinToString("") }
        }.filter { it.isNotEmpty() }.distinct()

    /** ECU names (service 09 PID 0A), such as "ECM-EngineControl": one per module that answers. */
    fun parseEcuNames(lines: List<String>): List<String> =
        vinMessages(lines, "490A").map { bytes -> bytes.map { Char(it) }.filter { it.code in 0x20..0x7E }.joinToString("").trim() }
            .filter { it.isNotEmpty() }.distinct()

    /** VIN characters only. I, O and Q are never used in a VIN, so they mark padding or noise. */
    private fun vinChars(bytes: IntArray): String {
        val s = bytes.map { Char(it) }.filter { (it in 'A'..'Z' || it in '0'..'9') && it !in "IOQ" }.joinToString("")
        return if (s.length > 17) s.takeLast(17) else s
    }

    /**
     * The VIN bytes from each module that answered 0902. CAN replies come as numbered frames
     * ("0:", "1:", …); a new "0:" means a second module is answering, so it starts a new message.
     * Older protocols send one line per part with a part number; the parts are put back in order
     * and a repeated part number means a second module.
     */
    private fun vinMessages(lines: List<String>, header: String = "4902"): List<IntArray> {
        val compact = lines.map { it.replace(" ", "").uppercase(Locale.US) }
        if (compact.any { FRAME.containsMatchIn(it) }) {
            val messages = mutableListOf<StringBuilder>()
            for (line in compact) {
                if (!FRAME.containsMatchIn(line)) continue
                val hex = hexOnly(line) ?: continue
                if (line[0] == '0' || messages.isEmpty()) messages.add(StringBuilder())
                messages.last().append(hex)
            }
            return messages.mapNotNull { m -> dataAfter(m.toString(), header)?.let { toBytes(it).drop(1).toIntArray() } }
        }
        val parts = compact.mapNotNull { hexOnly(it) }.mapNotNull { p ->
            val data = dataAfter(p, header) ?: return@mapNotNull null
            val b = toBytes(data)
            if (b.isEmpty()) null else b[0] to b.drop(1)
        }
        if (parts.isEmpty()) return emptyList()
        // Single-line replies (one line holding the whole VIN) have no part numbers to sort by.
        if (parts.size == 1) return listOf(parts[0].second.toIntArray())
        val modules = mutableListOf<MutableMap<Int, List<Int>>>()
        for ((seq, bytes) in parts) {
            val m = modules.firstOrNull { seq !in it } ?: mutableMapOf<Int, List<Int>>().also { modules.add(it) }
            m[seq] = bytes
        }
        return modules.map { m -> m.toSortedMap().values.flatten().toIntArray() }
    }

    /** ATDPN returns e.g. "A6" or "6"; protocols 6-9 and A-C are CAN. */
    fun isCanProtocol(dpn: String): Boolean {
        val code = dpn.trim().uppercase(Locale.US).removePrefix("A")
        return code in setOf("6", "7", "8", "9", "A", "B", "C")
    }
}
