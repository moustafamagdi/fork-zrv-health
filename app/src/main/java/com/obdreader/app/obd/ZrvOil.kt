package com.obdreader.app.obd

import com.obdreader.app.session.AppLanguage
import java.util.Locale

/** OBDb Honda-ZR-V, service 22 DID 2666. Bit offsets count from the first
 * data byte after 62 26 66. Neither variant is verified for the petrol ZR-V.
 * Keep the two values diagnostic-only, even if one looks reasonable. */
object ZrvOil {
    const val REQUEST = "222666"
    const val REQUIRED = 15
    private fun t(ar: String, en: String) = AppLanguage.t(ar,en)

    data class Candidates(val d11: Int, val d14: Int)
    fun decode(data: IntArray): Candidates? {
        if (data.size < REQUIRED) return null
        return Candidates(data[11]-40, data[14]-40)
    }

    fun probe(target: Int): ZrvProbe.Probe {
        val address = String.format(Locale.US,"DA%02X",target)
        return ZrvProbe.Probe(if (target == 0x10) "oil_temp_absent" else "oil_temp_$address",
            "حرارة زيت المحرك · $address", "Engine oil temperature · $address",target, REQUEST,
            "قراءتان محتملتان، غير مؤكدتين على ZR-V", "Two unverified ZR-V variants",
            minDataBytes = REQUIRED, knownNoResponse = true) { data ->
            decode(data)?.let {
                t("قيم غير مؤكدة","Unverified candidates") +
                    "  \u2066d11 = ${it.d11} °C   ·   d14 = ${it.d14} °C\u2069"
            }
        }
    }

    val checks by lazy {
        listOf(ZrvProbe.Probe("oil_standard","حرارة زيت المحرك","Engine oil temperature",null,"015C",
            "قراءة قياسية","Standard reading",minDataBytes = 1) { data ->
                data.singleOrNull()?.let { "${it-40} °C" }
            },probe(0x10),probe(0x0E),probe(0x11))
    }

    /** A single pass. No UI guesses or conversion of an ambiguous DID into PID 5C. */
    suspend fun scan(protocol: String?, ready: () -> Boolean, progress: (String) -> Unit,
                     send: suspend (List<Pair<String,Long>>, List<String>) -> List<List<String>>): String {
        val code = protocol?.trim()?.uppercase(Locale.US)?.removePrefix("A")
        val switch = ModuleScan.protocolSwitch(code)
        val report = mutableListOf<String>()
        for (p in checks) {
            check(ready())
            val target = p.target
            if (target != null && code !in setOf("7","9") && switch == null) {
                report.add(t("بروتوكول CAN غير متاح لفحص هوندا","Honda CAN protocol unavailable"))
                break
            }
            val name = if (target == null) "015C" else p.requestAddress + " · " + REQUEST
            progress((report + ("\u2066$name\u2069 …")).joinToString("\n\n"))
            val setup = if (target == null) emptyList() else listOfNotNull(switch?.first) + ZrvProbe.setupCommands(target)
            val restore = if (target == null) emptyList() else
                ZrvProbe.restoreCommands(CarCoverage.defaultHeader(code)) + listOfNotNull(switch?.second)
            val lines = send(setup.map { it to 1500L } + (p.request to 6000L),restore).lastOrNull().orEmpty()
            check(ready())
            val result = ZrvProbe.classify(p,lines)
            val label = when {
                result.status != ZrvProbe.Status.OK -> listOfNotNull(result.status.label, result.detail).joinToString(" · ")
                result.detail != null -> result.detail
                target == null && ElmParser.extractData(lines,p.replyHeader)?.size != 1 ->
                    t("رد غير صالح", "Invalid reply")
                else -> result.decoded ?: result.status.label
            }
            report.add("\u2066$name\u2069\n$label")
            if (ZrvProbe.isSecurityRefusal(result)) break
        }
        return report.joinToString("\n\n")
    }
}
