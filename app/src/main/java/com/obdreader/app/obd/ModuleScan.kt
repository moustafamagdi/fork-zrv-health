package com.obdreader.app.obd

import java.util.Locale

/**
 * Trouble codes from the car's other computers (ABS, transmission, body and so on),
 * read with the standard "read trouble codes" services: UDS ReadDTCInformation (service 19) or,
 * on older modules, KWP2000 readDTCByStatus (service 18). Both only read; clearing (service 14)
 * is never sent. Each module is reached by its own CAN address, so this works on CAN cars, and
 * only for modules on the same bus as the OBD2 port's CAN pins. Some modules sit on another bus
 * an ELM327 adapter can't reach, and those simply don't answer. Airbag modules are never asked,
 * by any scan or search (see [airbagAddresses]).
 */
object ModuleScan {

    /**
     * One module: its name, the CAN address to ask, and the address it answers from. 11-bit
     * addresses are 3 hex digits ("7B0"); 29-bit ones are 8 ("18DA28F1").
     */
    data class Module(val name: String, val request: String, val reply: String) {
        val is29Bit: Boolean get() = request.length == 8
    }

    data class Code(val code: String, val confirmed: Boolean, val pending: Boolean, val subtype: Int?, val text: String? = null) {
        /** "C1145", or "C1145-1C" with Ford's failure type when there is one. */
        val label: String get() = if (subtype == null || subtype == 0) code else String.format(Locale.US, "%s-%02X", code, subtype)
    }

    sealed class Answer {
        data class Codes(val codes: List<Code>, val raw: String? = null) : Answer()
        /** The module answered but said no to the request (it doesn't support that service). */
        object Refused : Answer()
        /** Nothing came back: not fitted, or on a bus the adapter can't reach. */
        object Silent : Answer()
    }

    /**
     * Groups of makes that share their module addresses, and how their modules answer: most add 8
     * to the address they're asked on (7B0 answers from 7B8), Nissan adds 0x20, the Volkswagen
     * group 0x6A, GM 0x400, and Chrysler's group answers 0x280 lower. Honda's modules use 29-bit
     * addresses. The addresses are the ones these makers' modules are known to use; a car may have
     * only some of them, and "Search every address" finds any others.
     */
    enum class Family(val makes: Set<String>, val offset: Int) {
        FORD(setOf("ford", "lincoln", "mercury", "mazda"), 8),
        TOYOTA(setOf("toyota", "lexus", "scion"), 8),
        HYUNDAI(setOf("hyundai", "kia", "genesis"), 8),
        NISSAN(setOf("nissan", "infiniti"), 0x20),
        SUBARU(setOf("subaru"), 8),
        VW(setOf("volkswagen", "audi", "skoda", "seat / cupra", "seat", "cupra"), 0x6A),
        CHRYSLER(setOf("chrysler", "dodge", "jeep", "ram"), -0x280),
        GM(setOf("chevrolet", "gmc", "buick", "cadillac", "holden", "pontiac", "saturn", "hummer", "oldsmobile"), 0x400),
        HONDA(setOf("honda", "acura"), 0),
        MG(setOf("mg"), 8),
        OTHER(emptySet(), 8);

        companion object {
            fun of(make: String?): Family {
                val mk = make?.substringBefore(" (")?.trim()?.lowercase(Locale.US) ?: return OTHER
                return values().firstOrNull { mk in it.makes } ?: OTHER
            }
        }
    }

    private fun hex3(v: Int) = String.format(Locale.US, "%03X", v)
    private fun m(name: String, req: Int, offset: Int = 8) = Module(name, hex3(req), hex3(req + offset))
    /** A module on a 29-bit address: asked on 18DA<target>F1, answers from 18DAF1<target>. */
    private fun h(name: String, target: Int) =
        Module(name, String.format(Locale.US, "18DA%02XF1", target), String.format(Locale.US, "18DAF1%02X", target))

    /**
     * The engine and transmission computers on the standard OBD2 addresses every CAN car uses
     * (29-bit cars use the 29-bit ones). GM's transmission computer is the second address, 7E2.
     */
    private fun standard(family: Family, carIs29Bit: Boolean): List<Module> = when {
        carIs29Bit -> listOf(h("Engine computer (PCM)", 0x10), h("Transmission (TCM)", 0x18))
        family == Family.GM -> listOf(m("Engine computer (PCM)", 0x7E0), m("Transmission (TCM)", 0x7E2))
        else -> listOf(m("Engine computer (PCM)", 0x7E0), m("Transmission (TCM)", 0x7E1))
    }

    /**
     * The modules to ask for [make]: the engine and transmission computers, plus the other modules
     * that make's cars are known to have. [carIs29Bit] when the car talks OBD2 on 29-bit addresses.
     * Airbag modules are never in the list.
     */
    fun modulesFor(make: String?, model: String?, carIs29Bit: Boolean = false): List<Module> {
        val f = Family.of(make)
        val o = f.offset
        val extra = when (f) {
            Family.FORD -> listOf(
                m("ABS and stability control", 0x760),
                m("Body / general electronics", 0x726),
                m("Instrument cluster", 0x720),
                m("Power steering", 0x730),
                m("Parking sensors", 0x736),
                m("All-wheel drive", 0x703),
                m("Climate control", 0x733),
                m("Adaptive cruise radar", 0x764),
                m("Front camera (lane keeping)", 0x706),
            )
            Family.TOYOTA -> listOf(
                m("Hybrid system", 0x7E2),
                m("ABS and stability control", 0x7B0),
                m("Power steering", 0x7A1),
                m("Climate control", 0x7C4),
                m("Radar cruise control", 0x791),
            )
            Family.HYUNDAI -> listOf(
                m("ABS and stability control", 0x7D1),
                m("Power steering (MDPS)", 0x7D4),
                m("Smart cruise radar", 0x7D0),
                m("Front camera (lane keeping)", 0x7C4),
                m("Climate control", 0x7B3),
                m("Instrument cluster", 0x7C6),
                m("Parking assist", 0x7B1),
            )
            Family.NISSAN -> listOf(
                m("ABS and stability control", 0x740, o),
                m("Power steering", 0x742, o),
                m("Instrument cluster", 0x743, o),
                m("Front camera (lane keeping)", 0x707, o),
            )
            Family.SUBARU -> listOf(
                m("ABS and stability control", 0x7B0),
                m("Power steering", 0x746),
                m("EyeSight camera", 0x787),
            )
            Family.VW -> listOf(
                m("ABS and stability control", 0x713, o),
                m("Power steering", 0x712, o),
                m("Adaptive cruise radar", 0x757, o),
                m("Front camera (lane assist)", 0x74F, o),
            )
            Family.CHRYSLER -> listOf(
                m("Hybrid system", 0x7E2),
                m("ABS and stability control", 0x747, o),
                m("Instrument cluster", 0x742, o),
                m("Power steering", 0x75A, o),
                m("Adaptive cruise radar", 0x753, o),
            )
            Family.GM -> listOf(m("Front camera (lane keeping)", 0x24B, o))
            Family.HONDA -> listOf(
                h("Stability control (VSA)", 0x28),
                h("Power steering (EPS)", 0x30),
                h("Instrument cluster", 0x60),
                h("Gateway", 0xEF),
                h("Adaptive cruise radar", 0xB0),
                h("Front camera (lane keeping)", 0xB5),
                h("Electric gear selector", 0x0B),
                h("Electric brake booster", 0x2B),
            ) + if (carIs29Bit) emptyList() else listOf(h("Engine computer (PGM-FI)", 0x10), h("Transmission", 0x1E))
            Family.MG -> listOf(
                m("Power steering", 0x721),
                m("Front camera (lane keeping)", 0x733),
                m("Adaptive cruise radar", 0x734),
            )
            Family.OTHER -> emptyList()
        }
        return (standard(f, carIs29Bit) + extra).distinctBy { it.request }.filter { !isAirbag(make, it) }
    }

    /**
     * "Search every address": a block of module addresses to ask in turn, and the receive filter
     * (ATCF/ATCM) that lets through every answer from that block, whatever address it comes from.
     */
    data class Sweep(val requests: List<String>, val filter: String, val mask: String) {
        val is29Bit: Boolean get() = filter.length == 8
    }

    /**
     * The addresses to search for [make]. Most makers' modules sit at 700–7F7 and answer at
     * 708–7FF; GM's at 240–25F (answering at 640–65F); Chrysler's at 740–77F (answering at
     * 4C0–4FF). Honda's, and every module on a car that talks OBD2 on 29-bit addresses, are
     * 18DA00F1–18DAFFF1, answering from 18DAF1xx. The OBD2 broadcast address 7DF, the engine
     * computers' answer addresses and the make's airbag modules ([airbagAddresses]) are never asked.
     */
    fun sweepsFor(make: String?, carIs29Bit: Boolean): List<Sweep> {
        val f = Family.of(make)
        val bit29 = Sweep((0x00..0xFF).filter { it != 0xF1 }.map { String.format(Locale.US, "18DA%02XF1", it) }, "18DAF100", "1FFFFF00")
        if (carIs29Bit) return listOf(withoutAirbags(bit29, make))
        val sweeps = mutableListOf<Sweep>()
        when (f) {
            Family.GM -> sweeps += Sweep((0x240..0x25F).map(::hex3), "640", "7E0")
            Family.CHRYSLER -> sweeps += Sweep((0x740..0x77F).map(::hex3), "4C0", "7C0")
            Family.VW -> sweeps += Sweep((0x700..0x77D).map(::hex3), "700", "700")
            Family.NISSAN -> sweeps += Sweep((0x700..0x7C7).filter { it !in 0x7C8..0x7CF }.map(::hex3), "700", "700")
            else -> {}
        }
        if (f != Family.VW && f != Family.NISSAN) {
            sweeps += Sweep((0x700..0x7F7).filter { it != 0x7DF && it !in 0x7E8..0x7EF }.map(::hex3), "700", "700")
        }
        if (f == Family.HONDA) sweeps += bit29
        return sweeps.map { withoutAirbags(it, make) }
    }

    private fun withoutAirbags(sweep: Sweep, make: String?): Sweep {
        val skip = airbagAddresses(make)
        return sweep.copy(requests = sweep.requests.filter { it !in skip })
    }

    /** Commands that set the adapter up for [sweep] (headers on so each answer's address shows) and back. */
    fun sweepSetup(sweep: Sweep): List<String> =
        // ATST 0D = ~52 ms wait per silent address (was ATST 19 = ~100 ms): CAN modules
        // answer well inside the UDS P2 window, so halving the wait roughly halves the
        // silent-address cost that made a 255-address sweep take about a minute.
        listOf("ATH1", "ATCF ${sweep.filter}", "ATCM ${sweep.mask}", "ATST 0D") + if (sweep.is29Bit) listOf("ATCP 18") else emptyList()

    /** [preferred] addresses (known/cached ECUs) first, then the rest in sweep order. */
    fun prioritize(requests: List<String>, preferred: Collection<String>): List<String> {
        val pref = preferred.filter { it in requests }.distinct()
        return pref + requests.filter { it !in pref }
    }

    /** Cache of answering addresses per car: "request=reply;request=reply". */
    fun encodeCache(found: Map<String, String>): String =
        found.entries.joinToString(";") { "${it.key}=${it.value}" }
    fun decodeCache(text: String?): Map<String, String> =
        text.orEmpty().split(";").mapNotNull { part ->
            val kv = part.split("=", limit = 2)
            if (kv.size == 2 && kv[0].isNotBlank() && kv[1].isNotBlank()) kv[0] to kv[1] else null
        }.toMap()
    fun sweepProbe(request: String): String = "ATSH " + if (request.length == 8) request.substring(2) else request
    fun sweepTeardown(defaultHeader: String?): List<String> =
        listOfNotNull("ATH0", "ATCRA", "ATAR", "ATST 32", defaultHeader?.let { "ATSH $it" })

    /**
     * The addresses that answered a sweep probe, read from header-on lines ("7B8065902..." or
     * "18DAF128065902..."). Only answers to the request count: a positive answer (59), a "no" to
     * it (7F 19), or the first frame of a longer positive answer, so the car's ordinary traffic
     * on those addresses is never mistaken for a module. Error lines and "NO DATA" give nothing.
     */
    fun answeringAddresses(lines: List<String>, is29Bit: Boolean): Set<String> {
        val len = if (is29Bit) 8 else 3
        return lines.map { it.replace(" ", "").uppercase(Locale.US) }
            .filter { it.length >= len + 4 && it.length % 2 == len % 2 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
            .filter { line ->
                val b = ElmParser.toBytes(line.substring(len))
                when (b[0] shr 4) {
                    0 -> b.size >= 2 && (b[1] == 0x59 || (b[1] == 0x7F && b.size >= 3 && b[2] == 0x19))
                    1 -> b.size >= 3 && b[2] == 0x59
                    else -> false
                }
            }
            .map { it.substring(0, len) }
            .toSet()
    }

    /** A name for a module the search found: the maker's name for that address if known, else its address. */
    fun nameFor(make: String?, request: String, carIs29Bit: Boolean): String =
        modulesFor(make, null, carIs29Bit).firstOrNull { it.request == request }?.name ?: "Module at $request"

    // ---- Airbags: never asked by any scan or search ----

    /**
     * Ford's airbag (restraint) module addresses: the restraints computer and the occupant
     * classification module. The second-network search skips them too.
     */
    private val AIRBAG_CAN = setOf("737", "765")

    /**
     * Honda's airbag module on its 29-bit address. Every 29-bit search skips it, whatever the
     * make, since no other maker's address there is known for sure.
     */
    private const val AIRBAG_29BIT = "18DA53F1"

    /** Every family's known airbag addresses, for makes whose own aren't known. */
    private val AIRBAG_ANY: Set<String> = AIRBAG_CAN + setOf("780", "7D2", "752", "715", "744", "247") + AIRBAG_29BIT

    /** True for any make's known airbag address (11-bit, or 29-bit written in full or without its "18"). */
    fun isAirbagAddress(header: String): Boolean {
        val h = header.uppercase(Locale.US)
        return h in AIRBAG_ANY || (h.length == 6 && "18$h" == AIRBAG_29BIT)
    }

    /**
     * The airbag module addresses never asked for [make]: the ones that make's family uses (Ford
     * 737 and 765, Toyota 780, Hyundai and Kia 7D2, Nissan 752, the Volkswagen group 715, Chrysler's
     * group 744, GM 247, Honda 18DA53F1), always Honda's 29-bit one, and for makes whose addresses
     * aren't known (Subaru, MG and the rest) every one of those. Reading codes can't set an airbag
     * off, but the app leaves these modules alone all the same: it's a promise the app makes.
     */
    fun airbagAddresses(make: String?): Set<String> = when (Family.of(make)) {
        Family.FORD -> AIRBAG_CAN
        Family.TOYOTA -> setOf("780")
        Family.HYUNDAI -> setOf("7D2")
        Family.NISSAN -> setOf("752")
        Family.VW -> setOf("715")
        Family.CHRYSLER -> setOf("744")
        Family.GM -> setOf("247")
        Family.HONDA -> emptySet()
        Family.SUBARU, Family.MG, Family.OTHER -> AIRBAG_ANY
    } + AIRBAG_29BIT

    /** True for a module whose name says it's an airbag module, or one at Ford's airbag addresses. */
    fun isAirbag(m: Module): Boolean =
        m.request in AIRBAG_CAN || m.name.contains("airbag", ignoreCase = true) || m.name.contains("restraint", ignoreCase = true) || m.name.contains("SRS")

    /** True for an airbag module of [make]'s: by its name, or at one of [airbagAddresses]. */
    fun isAirbag(make: String?, m: Module): Boolean =
        m.request in airbagAddresses(make) || m.name.contains("airbag", ignoreCase = true) || m.name.contains("restraint", ignoreCase = true) || m.name.contains("SRS")

    // ---- Older Fords and Mazdas: J1850 PWM (protocol 1) ----

    /**
     * Fords and Mazdas from 1996 to about 2007 talk OBD2 on J1850 PWM, and their other modules
     * sit on the same wires. Each has a one-byte physical address, assigned by range in SAE
     * J2178: brakes 28–2F, body 40–57, restraints 58–5F, driver information 60–6F, and so on.
     * A module is asked with header C4 <address> F1 (physical addressing, from the tester at F1).
     * The restraints range (airbags) is never asked.
     */
    object Pwm {
        val AIRBAGS = 0x58..0x5F
        /** Every address the search asks: modules start at 10; F0 and up are testers. */
        val SEARCH: List<Int> = (0x10..0xEF).filter { it !in AIRBAGS }

        fun header(address: Int) = String.format(Locale.US, "C4%02XF1", address)
        fun module(address: Int) = Module(nameFor(address), header(address), String.format(Locale.US, "%02X", address))

        /** The ones worth asking straight away: the ABS and the instrument cluster. */
        val KNOWN: List<Module> = listOf(module(0x28), module(0x60), module(0x40))

        /** What a module at [address] is, from the SAE J2178 address ranges. */
        fun nameFor(address: Int): String = when (address) {
            in 0x10..0x17 -> "Engine computer (PCM)"
            in 0x18..0x1F -> "Transmission"
            in 0x20..0x27 -> "Drivetrain (4WD/AWD)"
            in 0x28..0x2F -> "ABS and traction control"
            in 0x30..0x37 -> "Power steering"
            in 0x38..0x3F -> "Suspension"
            in 0x40..0x57 -> "Body / general electronics"
            in 0x60..0x6F -> "Instrument cluster"
            in 0x70..0x7F -> "Lighting"
            in 0x80..0x8F -> "Audio"
            in 0x90..0x97 -> "Phone"
            in 0x98..0x9F -> "Climate control"
            in 0xA0..0xBF -> "Doors, seats and mirrors"
            in 0xC0..0xC7 -> "Security (anti-theft)"
            else -> String.format(Locale.US, "Module at %02X", address)
        }

        /** Ford's "read trouble codes" requests on J1850: all groups (FF), then by status. */
        const val REQUEST = "13FF00"
        const val STATUS_REQUEST = "1800FF00"

        /** Whether [lines] answered a request at all (positive, or a "no"), so the search knows a module is there. */
        fun answered(lines: List<String>): Boolean = rows(lines).any { it[0] == 0x53 || it[0] == 0x58 || (it[0] == 0x7F && it.size >= 2 && (it[1] == 0x13 || it[1] == 0x18)) }

        /**
         * A module's answer to [REQUEST]: each frame is 53 then two-byte codes (00 00 is padding),
         * or to [STATUS_REQUEST]: 58, then three bytes per code (code, status), with a count first.
         * KWP-style status bytes vary by maker, so every listed code is shown as stored.
         */
        fun parse(lines: List<String>): Answer {
            val rows = rows(lines)
            if (rows.isEmpty()) return Answer.Silent
            val codes = mutableListOf<Code>()
            var positive = false
            for (r in rows) when (r[0]) {
                0x53 -> { positive = true; r.drop(1).chunked(2).filter { it.size == 2 && !(it[0] == 0 && it[1] == 0) }.forEach { codes += Code(decode(it[0], it[1]), true, false, null) } }
                0x58 -> {
                    positive = true
                    val rest = r.drop(1).let { if (it.size % 3 == 1) it.drop(1) else it }
                    rest.chunked(3).filter { it.size == 3 && !(it[0] == 0 && it[1] == 0) }.forEach { codes += Code(decode(it[0], it[1]), true, false, null) }
                }
            }
            if (!positive) return if (rows.any { it[0] == 0x7F }) Answer.Refused else Answer.Silent
            return Answer.Codes(codes.distinctBy { it.label })
        }

        /** Data lines as bytes (headers off), leaving out the adapter's own messages. */
        private fun rows(lines: List<String>): List<List<Int>> = lines.map { it.replace(" ", "").uppercase(Locale.US) }
            .filter { it.length >= 2 && it.length % 2 == 0 && it.all { c -> c in '0'..'9' || c in 'A'..'F' } }
            .map { ElmParser.toBytes(it).toList() }
    }

    /** True for a car on J1850 PWM ([protocolCode] 1) whose make is a Ford or Mazda. */
    fun isFordPwm(make: String?, protocolCode: String?): Boolean =
        Family.of(make) == Family.FORD && protocolCode?.trim()?.uppercase(Locale.US)?.removePrefix("A") == "1"

    // ---- The second network (medium-speed CAN on pins 3 and 11) ----

    /**
     * Fords and Mazdas put the cluster, body, climate, audio and door modules on a slower second
     * network (MS-CAN, 125 kbit/s) wired to pins 3 and 11 of the OBD2 port. A plain ELM327 can't
     * reach it; adapters built on STN chips (OBDLink MX+, EX and others) can, with STP 53. The car
     * is switched back to its own protocol (read with STPR) after every block of requests.
     */
    object SecondNetwork {
        const val IDENTIFY = "STI"
        const val READ_PROTOCOL = "STPR"
        const val SWITCH = "STP 53"
        fun switchBack(protocol: String) = "STP $protocol"

        /** Offered for Fords and Mazdas, on CAN or J1850 PWM cars. */
        fun offeredFor(make: String?, protocolCode: String?): Boolean {
            val p = protocolCode?.trim()?.uppercase(Locale.US)?.removePrefix("A")
            return Family.of(make) == Family.FORD && p in setOf("1", "6", "7", "8", "9")
        }

        /** True when the adapter said it's an STN chip (answer to STI, e.g. "STN2120 v5.6.19"). */
        fun isStn(lines: List<String>): Boolean = lines.any { it.uppercase(Locale.US).contains("STN") }

        /** The STN protocol number from STPR ("31"), or null if the adapter didn't give one. */
        fun protocolFrom(lines: List<String>): String? = lines.firstNotNullOfOrNull { l -> l.trim().takeIf { it.length in 1..2 && it.all(Char::isDigit) } }

        /** The adapter refused a command ("?") or doesn't know it. */
        fun refused(lines: List<String>): Boolean = lines.isEmpty() || lines.any { it.trim() == "?" || it.contains("ERROR", ignoreCase = true) }

        /** Every 11-bit module address, without the OBD2 ones and the airbag modules. */
        val SWEEP = Sweep((0x700..0x7F7).filter { it != 0x7DF && it !in 0x7E0..0x7EF && hex3(it) !in AIRBAG_CAN }.map(::hex3), "700", "700")

        /** Ford's names for the modules on its second network. */
        fun nameFor(request: String): String = when (request) {
            "720" -> "Instrument cluster"
            "726" -> "Body / general electronics"
            "727" -> "Audio"
            "733" -> "Climate control"
            "736" -> "Parking sensors"
            "740" -> "Driver's door"
            "741" -> "Passenger door"
            "744" -> "Driver's seat"
            "7A5" -> "Front controls (FCIM)"
            "7D0" -> "Infotainment (SYNC)"
            else -> "Module at $request"
        }
    }

    /** Requests, in the order to try them: UDS first, then KWP2000. */
    const val UDS_REQUEST = "1902FF"
    const val KWP_REQUEST = "1800FF00"

    /** A code from the two bytes every OBD-style code is packed into: "P0133", "C1145", "B1342", "U0100". */
    fun decode(hi: Int, lo: Int): String = ElmParser.decodeDtc(String.format(Locale.US, "%02X%02X", hi, lo))

    /** Most codes one module plausibly reports; more means the reply was misread, not a sick car. */
    const val MAX_CODES_PER_MODULE = 40

    /**
     * Reassembled reply payloads from [lines]. When [expectedReply] is given and the adapter
     * showed CAN headers (ATH1), only frames from that exact source address count — a broadcast
     * answer, or another module's answer the receive filter let through, is never attributed to
     * this module. ISO-TP single/first/consecutive frames are joined by their PCI bytes, and
     * ELM "N:" framed lines by their numbering. Returns payload byte lists.
     */
    fun payloadsFrom(lines: List<String>, expectedReply: String?): List<List<Int>> {
        val compact = lines.map { it.replace(" ", "").uppercase(Locale.US) }
            .filter { it.isNotEmpty() && it.all { c -> c in '0'..'9' || c in 'A'..'F' || c == ':' } }
        if (expectedReply != null) {
            val addrs = listOf(expectedReply.uppercase(Locale.US)) +
                if (expectedReply.length == 8) listOf(expectedReply.substring(2).uppercase(Locale.US)) else emptyList()
            val framed = compact.mapNotNull { line ->
                val addr = addrs.firstOrNull { line.startsWith(it) && line.length > it.length } ?: return@mapNotNull null
                ElmParser.toBytes(line.substring(addr.length)).toList()
            }
            if (framed.isNotEmpty()) {
                val out = mutableListOf<MutableList<Int>>()
                var expectedLen = -1
                for (frame in framed) {
                    if (frame.isEmpty()) continue
                    when (frame[0] shr 4) {
                        0 -> { val n = frame[0] and 0x0F; out += frame.drop(1).take(n).toMutableList(); expectedLen = -1 }
                        1 -> { expectedLen = ((frame[0] and 0x0F) shl 8) or frame.getOrElse(1) { 0 }
                               out += frame.drop(2).toMutableList() }
                        2 -> if (out.isNotEmpty() && expectedLen > 0) out.last() += frame.drop(1)
                        else -> {}
                    }
                    if (expectedLen > 0 && out.isNotEmpty() && out.last().size >= expectedLen) {
                        out[out.lastIndex] = out.last().take(expectedLen).toMutableList(); expectedLen = -1
                    }
                }
                return out.filter { it.isNotEmpty() }
            }
            // Headers were requested but none shown (a clone ignoring ATH1): fall through to the
            // strict headerless parse; identical lists across modules are deduplicated later.
        }
        val messages = mutableListOf<StringBuilder>()
        for (line in compact) {
            if (line.length >= 2 && line[1] == ':') {
                if (line[0] == '0' || messages.isEmpty()) messages.add(StringBuilder())
                messages.last().append(line.substring(2))
            } else if (line.length % 2 == 0) messages.add(StringBuilder(line))
        }
        return messages.map { ElmParser.toBytes(it.toString()).toList() }.filter { it.isNotEmpty() }
    }

    /**
     * Reads a module's reply to [UDS_REQUEST]. The payload must start exactly 59 02 (the service
     * echo), then the supported-status mask, then whole four-byte records (two-byte code, failure
     * type, status) — a 59 02 buried inside other data, a ragged length, mostly-invalid records,
     * or an implausible code count is a misread reply, reported as silence, never as codes.
     * Status bit 3: confirmed (stored); bit 2: pending; bit 0: test failed now.
     */
    fun parseUds(lines: List<String>, expectedReply: String? = null): Answer {
        if (lines.isEmpty() || ElmParser.errorIn(lines) != null) return Answer.Silent
        val payloads = payloadsFrom(lines, expectedReply)
        if (payloads.any { it.size >= 2 && it[0] == 0x7F && it[1] == 0x19 }) return Answer.Refused
        val data = payloads.firstOrNull { it.size >= 2 && it[0] == 0x59 && it[1] == 0x02 } ?: return Answer.Silent
        if (data.size < 3 || (data.size - 3) % 4 != 0) return Answer.Silent
        val mask = data[2]
        val records = data.drop(3).chunked(4)
        if (records.size > MAX_CODES_PER_MODULE) return Answer.Silent
        val valid = records.filter { !(it[0] == 0 && it[1] == 0) && it[3] != 0 && it[3] and mask.inv() == 0 }
        if (records.isNotEmpty() && valid.size * 2 < records.size) return Answer.Silent
        val codes = valid.filter { it[3] and 0x0D != 0 }.map {
            Code(decode(it[0], it[1]), confirmed = it[3] and 0x08 != 0, pending = it[3] and 0x04 != 0, subtype = it[2])
        }
        return Answer.Codes(codes.distinctBy { it.label }, raw = lines.joinToString(" | "))
    }

    /** Reads a module's reply to [KWP_REQUEST]: payload starts 58, a count, then three bytes per code. */
    fun parseKwp(lines: List<String>, expectedReply: String? = null): Answer {
        if (lines.isEmpty() || ElmParser.errorIn(lines) != null) return Answer.Silent
        val payloads = payloadsFrom(lines, expectedReply)
        if (payloads.any { it.size >= 2 && it[0] == 0x7F && it[1] == 0x18 }) return Answer.Refused
        val data = payloads.firstOrNull { it.isNotEmpty() && it[0] == 0x58 } ?: return Answer.Silent
        if (data.size < 2 || (data.size - 2) % 3 != 0) return Answer.Silent
        val count = data[1]
        val records = data.drop(2).chunked(3)
        if (count != records.size || count > MAX_CODES_PER_MODULE) return Answer.Silent
        val valid = records.filter { !(it[0] == 0 && it[1] == 0) }
        if (records.isNotEmpty() && valid.size * 2 < records.size) return Answer.Silent
        // KWP2000 status bytes vary by maker, so every code it lists is shown as stored.
        return Answer.Codes(valid.map { Code(decode(it[0], it[1]), confirmed = true, pending = false, subtype = null) }
            .distinctBy { it.label }, raw = lines.joinToString(" | "))
    }

    /**
     * The same non-empty code list (and raw reply) from two modules is one broadcast answer
     * attributed twice, not two sick modules: keep it on the first, silence the rest.
     */
    fun dedupeBroadcast(results: List<Pair<Module, Answer>>): List<Pair<Module, Answer>> {
        val seen = mutableSetOf<Pair<List<String>, String?>>()
        return results.map { (m, a) ->
            if (a is Answer.Codes && a.codes.isNotEmpty() && !seen.add(a.codes.map { it.label } to a.raw)) m to Answer.Silent
            else m to a
        }
    }

    /**
     * The adapter commands that point it at [m] and back again afterwards. Flow control (the
     * adapter's "go ahead" when a module's answer is longer than one CAN frame) is sent to the
     * module's own address, since not every maker's modules answer at the usual address + 8.
     */
    fun pointAt(m: Module): List<String> =
        if (m.is29Bit) listOf("ATCP ${m.request.substring(0, 2)}", "ATSH ${m.request.substring(2)}", "ATCRA ${m.reply}", "ATFCSH ${m.request}", "ATFCSD 300000", "ATFCSM 1")
        else listOf("ATSH ${m.request}", "ATCRA ${m.reply}", "ATFCSH ${m.request}", "ATFCSD 300000", "ATFCSM 1")
    fun pointBack(defaultHeader: String?): List<String> = listOfNotNull("ATFCSM 0", "ATCRA", defaultHeader?.let { "ATSH $it" })

    /**
     * When a 29-bit module is asked on a car that talks OBD2 on 11-bit addresses (Honda's do), the
     * adapter switches to the 29-bit form of the same CAN speed for it, then back. [protocolCode]
     * is the car's protocol (6: 11-bit 500k, 8: 11-bit 250k). Null when no switch is needed.
     */
    fun protocolSwitch(protocolCode: String?): Pair<String, String>? = when (protocolCode?.trim()?.uppercase(Locale.US)?.removePrefix("A")) {
        "6" -> "ATSP7" to "ATSP6"
        "8" -> "ATSP9" to "ATSP8"
        else -> null
    }
}
